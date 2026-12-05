@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.laoke.weshirt.ui.social

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.laoke.weshirt.AppViewModel
import com.laoke.weshirt.data.*
import com.laoke.weshirt.ui.onWarningContainerColor
import com.laoke.weshirt.ui.rememberUiHaptics
import com.laoke.weshirt.ui.warningAccentColor
import com.laoke.weshirt.ui.warningContainerColor
import com.laoke.weshirt.ui.user.*
import org.json.JSONObject

@Composable fun QueueNoticeDialog(state: AppState, vm: AppViewModel, close: () -> Unit) {
    val session = rememberUserFeatureSession(state, vm)
    val haptics = rememberUiHaptics()
    var notices by remember(session) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loaded by remember(session) { mutableStateOf(false) }
    fun load() { session.run { notices = request("/api/queue/notices").optJSONArray("notices")?.objects().orEmpty().take(30); loaded = true } }
    LaunchedEffect(session) { load() }
    val unread = notices.count { it.optBoolean("active") && it.str("readAt").isBlank() }
    UserFeatureDialog("预约提醒 · $unread 条未读", close) { padding ->
        PullToRefreshBox(isRefreshing = session.busy, onRefresh = ::load, modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("只提醒当前队首。到场后请确认机器与上一位的衣物。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); FeatureError(session) }
                if (loaded && notices.isEmpty()) item { Text("暂时没有预约提醒。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(notices, key = { it.str("id") }) { notice ->
                    val active = notice.optBoolean("active")
                    val read = notice.str("readAt").isNotBlank()
                    val highlight = active && !read
                    Card(
                        modifier = Modifier.fillMaxWidth().animateItem(),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, if (highlight) warningAccentColor().copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                        colors = CardDefaults.cardColors(containerColor = if (highlight) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(notice.str("title", "预约提醒"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (highlight) {
                                    Surface(shape = RoundedCornerShape(50), color = warningContainerColor(), contentColor = onWarningContainerColor()) {
                                        Text("未读", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            epoch(notice.str("at"))?.let { time -> Text(java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            Text(notice.str("text"))
                            if (!active) Text("预约已结束或已取消", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilledTonalButton(enabled = !session.busy, onClick = {
                                    haptics.tick()
                                    session.run {
                                        if (!read) request("/api/queue/notices/${vm.api.encoded(notice.str("id"))}/read", "POST")
                                        vm.tab(1)
                                        close()
                                    }
                                }, shape = RoundedCornerShape(12.dp)) { Text("查看我的预约") }
                                if (!read) TextButton(enabled = !session.busy, onClick = {
                                    haptics.tick()
                                    session.run {
                                        request("/api/queue/notices/${vm.api.encoded(notice.str("id"))}/read", "POST")
                                        notices = notices.map { if (it.str("id") == notice.str("id")) JSONObject(it.toString()).put("readAt", java.time.Instant.now().toString()) else it }
                                    }
                                }) { Text("标为已读") }
                            }
                        }
                    }
                }
            }
        }
    }
}
