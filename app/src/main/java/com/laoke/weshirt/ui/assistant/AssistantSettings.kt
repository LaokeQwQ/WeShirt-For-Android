package com.laoke.weshirt.ui.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.laoke.weshirt.AppViewModel
import com.laoke.weshirt.data.AppState
import com.laoke.weshirt.data.AssistantPanel
import com.laoke.weshirt.data.str
import com.laoke.weshirt.ui.AnimatedSectionVisibility
import com.laoke.weshirt.ui.ToggleableSwitchRow
import com.laoke.weshirt.ui.rememberUiHaptics
import com.laoke.weshirt.ui.user.FeatureError
import com.laoke.weshirt.ui.user.copyFeatureText
import com.laoke.weshirt.ui.user.rememberUserFeatureSession
import org.json.JSONObject
import java.util.Locale

private const val MEMORY_PATH = "/api/assistant/memory"
private const val MCP_TOKEN_PATH = "/api/assistant/mcp-token"
private val mcpTokenFormat = Regex("""ws_mcp\.[A-Za-z0-9_-]{1,80}\.[A-Za-z0-9_-]{24}""")

@Composable
internal fun AssistantMemorySettings(state: AppState, vm: AppViewModel) {
    val session = rememberUserFeatureSession(state, vm)
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    val panel = state.assistant.takeIf {
        it.scope?.userId == state.profile?.id && it.scope?.origin == state.endpoint
    }?.panels?.get("memory")
    val memory = panel?.data
    val serverNote = memory?.str("note").orEmpty()
    var noteDraft by remember(session) { mutableStateOf<String?>(null) }
    var confirmClear by remember(session) { mutableStateOf(false) }
    val note = noteDraft ?: serverNote

    fun load() { vm.preloadAssistant(force = true, names = setOf("memory")) }
    fun save(body: JSONObject) {
        session.run {
            val result = request(MEMORY_PATH, "PATCH", body)
            vm.acceptAssistantPanel("memory", result)
            if (body.has("note")) noteDraft = null
        }
    }
    LaunchedEffect(session) { vm.preloadAssistant(names = setOf("memory")) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("开启后，助手可参考你的备注和近 14 天的洗衣时段。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        AssistantPanelFeedback("memory", panel ?: AssistantPanel(loading = true), "个人记忆", ::load)
        FeatureError(session)
        if (memory != null) {
            val enabled = memory.optBoolean("enabled")
            ToggleableSwitchRow(
                checked = enabled,
                onCheckedChange = { save(JSONObject().put("enabled", it)) },
                label = "使用个人记忆",
                enabled = !session.busy,
            )
            AnimatedSectionVisibility(enabled) {
                val habits = memory.optJSONObject("habits")
                val hours = habits?.optJSONArray("commonHours")
                val schedule = (0 until (hours?.length() ?: 0)).mapNotNull { index ->
                    hours?.optInt(index, -1)?.takeIf { it in 0..23 }?.let { String.format(Locale.ROOT, "%02d:00", it) }
                }.joinToString("、")
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (schedule.isNotEmpty()) "常用时段（北京时间） $schedule，来自近 14 天的 ${habits?.optInt("count")} 次登记。"
                        else "积累登记记录后会显示常用洗衣时段。",
                        Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedTextField(note, { noteDraft = it.take(500) }, label = { Text("希望助手记住（选填）") },
                supportingText = { Text("${note.length}/500") }, minLines = 2, maxLines = 5,
                modifier = Modifier.fillMaxWidth().testTag("assistant-memory-note"), enabled = !session.busy)
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { haptics.confirm(); save(JSONObject().put("note", note)) },
                    enabled = !session.busy && note.trim() != serverNote,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("保存备注") }
                TextButton(
                    onClick = { haptics.reject(); confirmClear = true },
                    enabled = !session.busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                ) { Text("清空并关闭记忆") }
            }
        }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("清空个人记忆？") },
        text = { Text("将删除备注并关闭记忆。再次开启后，只会根据新的登记生成常用时段。") },
        confirmButton = {
            TextButton(
                onClick = {
                    haptics.confirm()
                    confirmClear = false
                    session.run {
                        vm.acceptAssistantPanel("memory", request(MEMORY_PATH, "DELETE"))
                        noteDraft = null
                    }
                },
                enabled = !session.busy,
                colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
            ) { Text("清空记忆") }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } })
}

private data class McpTokenStatus(val issued: Boolean, val resetsRemaining: Int)

private fun parseMcpStatus(value: JSONObject): McpTokenStatus {
    val issued = value.opt("issued") as? Boolean ?: error("未能读取令牌状态，请重试")
    val remaining = (value.opt("resetsRemaining") as? Number)?.toInt()?.takeIf { it in 0..5 }
        ?: error("未能读取重置次数，请重试")
    return McpTokenStatus(issued, remaining)
}

@Composable
internal fun AssistantMcpSettings(state: AppState, vm: AppViewModel) {
    val session = rememberUserFeatureSession(state, vm)
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    val endpoint = state.endpoint.trimEnd('/') + "/api/mcp"
    var status by remember(session) { mutableStateOf<McpTokenStatus?>(null) }
    var newToken by remember(session) { mutableStateOf<String?>(null) }
    var confirmReset by remember(session) { mutableStateOf(false) }
    var copied by remember(session) { mutableStateOf(false) }

    fun load() {
        session.run { status = parseMcpStatus(request(MCP_TOKEN_PATH)) }
    }
    fun issue() {
        session.run {
            // No request body. A new credential is displayed once and kept only in this panel.
            val result = request(MCP_TOKEN_PATH, "POST")
            status = parseMcpStatus(result)
            newToken = (result.opt("token") as? String)?.takeIf(mcpTokenFormat::matches)
                ?: error("未收到新令牌，请重新读取令牌状态")
            copied = false
        }
    }
    fun closeToken() { newToken = null; copied = false }
    LaunchedEffect(session) { load() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("assistant-mcp-settings")) {
        Text("在 MCP 客户端选择 Streamable HTTP，填入下方地址和专用 Bearer Token。",
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = scheme.surfaceContainerLow,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(endpoint, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                IconButton(
                    onClick = { haptics.confirm(); copyFeatureText(context, endpoint); vm.message("已复制 MCP 地址") },
                    modifier = Modifier.size(48.dp),
                ) { Icon(Icons.Outlined.ContentCopy, "复制地址", Modifier.size(18.dp)) }
            }
        }
        if (session.busy && status == null) Text("正在读取令牌状态…", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        FeatureError(session)
        if (session.error != null) TextButton(onClick = { haptics.tick(); load() }, enabled = !session.busy) { Text("重新读取令牌状态") }
        status?.let { credential ->
            Text(
                if (credential.issued) "已生成令牌 · 本月还可重置 ${credential.resetsRemaining} 次" else "尚未生成令牌",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            FilledTonalButton(
                onClick = {
                    if (credential.issued) { haptics.reject(); confirmReset = true }
                    else { haptics.confirm(); issue() }
                },
                enabled = !session.busy && newToken == null && session.error == null &&
                    (!credential.issued || credential.resetsRemaining > 0),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(if (session.busy) "处理中…" else if (credential.issued) "重置令牌" else "生成令牌")
            }
        }
    }
    if (confirmReset) AlertDialog(onDismissRequest = { confirmReset = false }, title = { Text("重置 MCP 令牌？") },
        text = { Text("旧令牌会立即失效。请将新令牌填入 MCP 客户端。") },
        confirmButton = {
            TextButton(
                onClick = { haptics.confirm(); confirmReset = false; issue() },
                enabled = !session.busy,
                colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
            ) { Text("重置令牌") }
        },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("取消") } })
    newToken?.let { token ->
        AlertDialog(onDismissRequest = ::closeToken, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text("令牌仅显示这一次") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("请保存到可信位置。关闭后若遗失令牌，需要重新生成。")
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            token,
                            Modifier.padding(12.dp).testTag("assistant-mcp-new-token"),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (copied) Text("已复制，请妥善保存", style = MaterialTheme.typography.bodySmall, color = scheme.primary)
                }
            },
            confirmButton = { TextButton(onClick = {
                haptics.confirm()
                val clip = ClipData.newPlainText("WeShirt MCP 令牌", token)
                clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                context.getSystemService(ClipboardManager::class.java)?.let { clipboard ->
                    clipboard.setPrimaryClip(clip)
                    copied = true
                }
            }) { Text("复制令牌") } },
            dismissButton = { TextButton(onClick = ::closeToken) { Text("已保存，关闭") } })
    }
}
