package com.laoke.weshirt.ui.assistant

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.laoke.weshirt.AppViewModel
import com.laoke.weshirt.data.*
import com.laoke.weshirt.ui.EmptyPanel
import com.laoke.weshirt.ui.SessionRestoringPanel
import com.laoke.weshirt.ui.UiMotion
import com.laoke.weshirt.ui.rememberUiHaptics
import com.laoke.weshirt.ui.user.*
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

private data class AssistantConfirmation(val title: String, val message: String, val execute: () -> Unit)

@Composable fun AssistantScreen(state: AppState, vm: AppViewModel, login: () -> Unit) {
    if (!state.authReady) { SessionRestoringPanel(state) { vm.refresh() }; return }
    if (state.profile == null) {
        EmptyPanel("洗衣助手", "登录后可询问空闲机器、洗衣建议，或查看自己的洗衣记录。", Icons.Outlined.AutoAwesome, "钉钉登录", login)
        return
    }
    if (state.access.optJSONObject("permissions")?.optJSONObject("assistant")?.optBoolean("view", true) == false) {
        EmptyPanel("助手暂不可用", "当前账号没有助手查看权限，请联系管理员。", Icons.Outlined.AutoAwesome)
        return
    }
    key(state.endpoint, state.profile.id, state.building) { AssistantConversation(state, vm) }
}

@Composable private fun AssistantConversation(state: AppState, vm: AppViewModel) {
    val session = rememberUserFeatureSession(state, vm)
    val focus = LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    val snapshot = state.assistant.takeIf { it.scope?.origin == state.endpoint && it.scope?.userId == state.profile?.id } ?: AssistantSnapshot()
    val panels = snapshot.panels
    var status by remember(session) { mutableStateOf(panels["status"]?.data) }
    var conversationId by remember(session) { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var messages by remember(session) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var historyOpen by remember(session) { mutableStateOf(false) }
    var contextInfo by remember(session) { mutableStateOf<JSONObject?>(null) }
    var input by rememberSaveable(state.endpoint, state.profile?.id) { mutableStateOf("") }
    var photo by remember(session) { mutableStateOf<AssistantPhoto?>(null) }
    var confirmation by remember(session) { mutableStateOf<AssistantConfirmation?>(null) }
    var streaming by remember(session) { mutableStateOf(false) }
    var draftQuestion by remember(session) { mutableStateOf<String?>(null) }
    var draftReply by remember(session) { mutableStateOf("") }
    var deepThink by remember(session) { mutableStateOf(false) }
    var safetyNotice by remember(session) { mutableStateOf<String?>(null) }
    var streamInterrupted by remember(session) { mutableStateOf(false) }
    val streamBuffer = remember(session) { StringBuilder() }
    val blockedUntil = status?.str("blockedUntil").orEmpty()
    val suspended = runCatching { java.time.Instant.parse(blockedUntil).toEpochMilli() > System.currentTimeMillis() }.getOrDefault(false)
    val canChat = status?.optBoolean("ready") == true && status?.str("dormBuilding").orEmpty().isNotBlank() && !suspended
    val canSend = canChat && (input.isNotBlank() || photo != null) && input.length <= 1000 && !session.busy
    val conversationScroll = rememberLazyListState()
    val historyPanelNames = setOf("history")
    val nearBottom by remember {
        derivedStateOf {
            val info = conversationScroll.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount == 0 || lastVisible >= info.totalItemsCount - 2
        }
    }

    fun load() { vm.preloadAssistant(force = true, names = AssistantPreloader.OPEN_PANELS) }
    fun refreshOpenHistory() {
        vm.invalidateAssistant(historyPanelNames)
        if (historyOpen) vm.preloadAssistant(force = true, names = historyPanelNames)
    }
    fun refreshStatus() {
        vm.invalidateAssistant(AssistantPreloader.OPEN_PANELS)
        load()
    }
    LaunchedEffect(session, panels["status"]) {
        panels["status"]?.takeIf { !it.loading && it.error == null }?.data?.let { status = it }
    }
    LaunchedEffect(session) { vm.preloadAssistant() }
    fun send() {
        if (!canSend || session.busy) return
        focus.clearFocus()
        val submitted = input.trim()
        val attached = photo
        val displayQuestion = if (attached == null) submitted else
            listOf("[照片]", submitted).filter(String::isNotBlank).joinToString(" ")
        val body = JSONObject().put("input", submitted).put("conversationId", conversationId)
        if (deepThink && status?.optBoolean("deepThinkingAvailable") == true) body.put("deepThink", true)
        attached?.let { body.put("photoData", it.dataUrl) }
        val partial = streamBuffer.apply { clear() }
        var renderedAt = 0L
        draftQuestion = displayQuestion; draftReply = ""; streamInterrupted = false; streaming = true; safetyNotice = null
        session.run {
            try {
                val data = streamAssistant(body, onReset = { partial.clear(); draftReply = ""; renderedAt = 0L }) { delta ->
                    partial.append(delta)
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (renderedAt == 0L || now - renderedAt >= 120) { draftReply = partial.toString(); renderedAt = now }
                }
                val reply = data.str("reply").ifBlank { partial.toString() }
                messages = messages + listOf(JSONObject().put("role", "user").put("content", displayQuestion),
                    JSONObject().put("role", "assistant").put("content", reply))
                contextInfo = data.optJSONObject("context")
                draftQuestion = null; draftReply = ""; streamInterrupted = false
                refreshOpenHistory()
                if (input.trim() == submitted) input = ""
                if (photo === attached) photo = null
            } catch (cancel: CancellationException) { throw cancel } catch (failure: Exception) {
                val apiFailure = failure as? ApiException
                if (apiFailure?.code in setOf("assistant_refusal", "assistant_suspended")) {
                    partial.clear()
                    draftQuestion = null
                    draftReply = ""
                    safetyNotice = failure.message
                    refreshStatus()
                    return@run
                }
                draftReply = partial.toString()
                streamInterrupted = draftReply.isNotBlank() || apiFailure?.status !in 400..499
                if (!streamInterrupted) draftQuestion = null
                // An interrupted provider response may have saved history; refresh only when the user has it open.
                refreshOpenHistory()
                if (apiFailure?.code != "rate_limit") refreshStatus()
                throw failure
            } finally { streaming = false }
        }
    }

    LaunchedEffect(draftQuestion, messages.size) {
        if (draftQuestion != null || messages.isNotEmpty()) {
            withFrameNanos { }
            val last = conversationScroll.layoutInfo.totalItemsCount - 1
            if (last >= 0) conversationScroll.scrollToItem(last)
        }
    }
    LaunchedEffect(draftReply.length) {
        if (streaming && draftReply.isNotEmpty() && nearBottom) {
            val last = conversationScroll.layoutInfo.totalItemsCount - 1
            if (last >= 0) conversationScroll.scrollToItem(last)
        }
    }

    Column(Modifier.fillMaxSize().imePadding().testTag("assistant-page")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = (messages.isNotEmpty() || draftQuestion != null) && !streaming,
                    enter = fadeIn(tween(UiMotion.FastMs)),
                    exit = fadeOut(tween(UiMotion.FastMs)),
                ) {
                    TextButton(
                        onClick = {
                            haptics.tick()
                            messages = emptyList()
                            contextInfo = null
                            draftQuestion = null
                            draftReply = ""
                            streamBuffer.clear()
                            streamInterrupted = false
                            safetyNotice = null
                            conversationId = java.util.UUID.randomUUID().toString()
                        },
                        enabled = !session.busy,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.AddComment, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("新对话")
                    }
                }
            }
            IconButton(
                onClick = {
                    haptics.tick()
                    historyOpen = true
                    vm.preloadAssistant(force = true, names = historyPanelNames)
                },
                modifier = Modifier.size(48.dp).testTag("assistant-open-history"),
            ) { Icon(Icons.Outlined.History, "查看聊天记录") }
            IconButton(
                onClick = { haptics.tick(); load() },
                enabled = !session.busy,
                modifier = Modifier.size(48.dp),
            ) { Icon(Icons.Outlined.Refresh, "刷新助手状态") }
        }
        val welcome = messages.isEmpty() && draftQuestion == null
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("assistant-conversation"),
            state = conversationScroll,
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val statusPanel = panels["status"]
            if (statusPanel?.loading == true || statusPanel?.error != null) item(key = "assistant-status-panel") {
                AssistantPanelFeedback("status", statusPanel, "助手状态") { vm.preloadAssistant(force = true, names = setOf("status")) }
            }
            status?.let { info ->
                val statusMessage = when {
                    !info.optBoolean("ready") -> "AI 助手尚未开放，管理员完成模型配置后即可提问。"
                    info.str("dormBuilding").isBlank() -> "请先在设置中绑定住宿楼，助手会查询你所在楼栋的机器。"
                    else -> null
                }
                if (statusMessage != null) item(key = "assistant-status-notice") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth().testTag("assistant-status-card"),
                    ) {
                        Row(
                            Modifier.padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Outlined.Info, null, Modifier.size(18.dp), tint = scheme.primary)
                            Text(statusMessage, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (contextInfo?.optBoolean("compressed") == true) item(key = "assistant-compressed") {
                Surface(shape = RoundedCornerShape(12.dp), color = scheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "较早的对话已自动压缩，近期问题保留原文；需要时请补充细节。",
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            if (welcome) item("assistant-welcome") {
                AssistantWelcome(state.profile?.nick, Modifier.fillParentMaxHeight(.78f))
            }
            itemsIndexed(messages) { index, message ->
                val mine = message.str("role") == "user"
                AssistantMessage(mine, message.str("content"), Modifier.testTag("assistant-message:$index"))
            }
            draftQuestion?.let { question ->
                item("stream-question") { AssistantMessage(true, question) }
                item("stream-answer") {
                    AssistantMessage(false, draftReply.ifBlank { if (streaming) "正在思考…" else "本次回答未完成" },
                        Modifier.testTag("assistant-stream-answer"), streaming = streaming) {
                        if (streamInterrupted) Text(
                            "回答已中断，可打开聊天记录查看是否保存。",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                        if (streaming) FilledTonalButton(
                            onClick = {
                                haptics.tick()
                                session.cancel(); draftReply = streamBuffer.toString(); streaming = false; streamInterrupted = true
                                refreshOpenHistory()
                                refreshStatus()
                            },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("assistant-stop-stream"),
                        ) {
                            Icon(Icons.Outlined.StopCircle, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("停止生成")
                        }
                    }
                }
            }
        }
        AssistantComposer(
            input = input, onInput = { input = it }, photo = photo, onPhoto = { photo = it },
            deepThinkingAvailable = status?.optBoolean("deepThinkingAvailable") == true,
            deepThink = deepThink, onDeepThink = { deepThink = !deepThink },
            canSend = canSend, streaming = streaming, onSend = ::send,
            safetyNotice = safetyNotice ?: "助手暂时停用，请在审核限制到期后刷新。".takeIf { suspended },
            session = session, conversationId = conversationId,
        )
    }
    if (historyOpen) {
        val history = panels["history"]
        val messagesByTime = history?.data?.optJSONArray("messages")?.objects().orEmpty()
        UserFeatureDialog(
            title = "聊天记录",
            close = { historyOpen = false },
            actions = {
                if (messagesByTime.isNotEmpty()) {
                    TextButton(
                        enabled = !session.busy,
                        onClick = {
                            haptics.reject()
                            confirmation = AssistantConfirmation("清空聊天记录？", "删除当前账号保存的聊天记录。个人记忆单独管理。") {
                                session.run {
                                    request("/api/assistant/history", "DELETE")
                                    messages = emptyList()
                                    contextInfo = null
                                    draftQuestion = null
                                    draftReply = ""
                                    streamBuffer.clear()
                                    streamInterrupted = false
                                    conversationId = java.util.UUID.randomUUID().toString()
                                    vm.acceptAssistantPanel("history", JSONObject().put("messages", org.json.JSONArray()))
                                }
                            }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                    ) { Text("清空聊天记录") }
                }
            },
        ) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).testTag("assistant-history-page"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "history-feedback") {
                    AssistantPanelFeedback("history", history ?: AssistantPanel(loading = true), "聊天记录") {
                        vm.preloadAssistant(force = true, names = historyPanelNames)
                    }
                }
                if (history?.data != null && !history.loading && history.error == null && messagesByTime.isEmpty()) {
                    item(key = "history-empty") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = scheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Outlined.History, null, Modifier.size(30.dp), tint = scheme.onSurfaceVariant)
                                Text("暂无聊天记录", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                items(messagesByTime) { message ->
                    AssistantMessage(message.str("role") == "user", message.str("content"))
                }
            }
        }
    }
    confirmation?.let { ask ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(ask.title) },
            text = { Text(ask.message) },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } },
            confirmButton = {
                TextButton(
                    enabled = !session.busy,
                    onClick = { haptics.confirm(); confirmation = null; ask.execute() },
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                ) { Text("确认") }
            },
        )
    }
}

@Composable
internal fun AssistantPanelFeedback(name: String, panel: AssistantPanel?, title: String, retry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    if (panel?.loading == true) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = scheme.surfaceContainerLow,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().testTag("assistant-loading:$name"),
        ) {
            Text(
                if (panel.data == null) "正在读取$title…" else "正在更新$title…",
                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
    panel?.error?.let { failure ->
        Surface(
            Modifier.fillMaxWidth().testTag("assistant-error:$name"),
            shape = RoundedCornerShape(16.dp),
            color = scheme.errorContainer,
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp), tint = scheme.onErrorContainer)
                    Text("${title}暂未更新", style = MaterialTheme.typography.labelLarge, color = scheme.onErrorContainer)
                }
                Text(failure, style = MaterialTheme.typography.bodySmall, color = scheme.onErrorContainer)
                TextButton(
                    onClick = { haptics.tick(); retry() },
                    enabled = !panel.loading,
                    modifier = Modifier.testTag("assistant-retry:$name"),
                ) { Text("重试$title") }
            }
        }
    }
}
