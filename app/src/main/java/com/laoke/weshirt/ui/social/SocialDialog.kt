@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.laoke.weshirt.ui.social

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.laoke.weshirt.AppViewModel
import com.laoke.weshirt.data.*
import com.laoke.weshirt.ui.onWarningContainerColor
import com.laoke.weshirt.ui.rememberUiHaptics
import com.laoke.weshirt.ui.warningAccentColor
import com.laoke.weshirt.ui.warningContainerColor
import com.laoke.weshirt.ui.user.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import org.json.JSONObject

private data class PickupConfirmation(val title: String, val message: String, val action: () -> Unit)

@Composable fun SocialDialog(state: AppState, vm: AppViewModel, close: () -> Unit, initialPickupTaskId: String? = null, initialInvite: String? = null) {
    val session = rememberUserFeatureSession(state, vm)
    val haptics = rememberUiHaptics()
    var friends by remember(session) { mutableStateOf(state.social.optJSONArray("friends")?.objects().orEmpty()) }
    var threads by remember(session) { mutableStateOf(state.social.optJSONArray("threads")?.objects().orEmpty()) }
    var received by remember(session) { mutableStateOf(state.social.optJSONArray("receivedPickups")?.objects().orEmpty()) }
    var sent by remember(session) { mutableStateOf(state.social.optJSONArray("sentPickups")?.objects().orEmpty()) }
    var invite by remember(session) { mutableStateOf<Pair<String, String>?>(null) }
    var inviteInput by rememberSaveable(state.endpoint, state.profile?.id) { mutableStateOf("") }
    var previewTicket by remember(session) { mutableStateOf<String?>(null) }
    var preview by remember(session) { mutableStateOf<JSONObject?>(null) }
    var contact by remember(session) { mutableStateOf<String?>(null) }
    var activeThread by remember(session) { mutableStateOf<JSONObject?>(null) }
    var confirmation by remember(session) { mutableStateOf<PickupConfirmation?>(null) }
    var scannerSession by remember { mutableStateOf<UserFeatureSession?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var pickupClockOffsetMs by remember(session) {
        mutableLongStateOf(state.tasks.firstOrNull()?.clockOffsetMs ?: state.machines.firstOrNull()?.clockOffsetMs ?: 0L)
    }
    val owner = LocalLifecycleOwner.current

    suspend fun UserFeatureSession.readSocial() {
        val data = coroutineScope {
            val dashboard = async { request("/api/social") }
            val requests = async { request("/api/social/pickups") }
            dashboard.await() to requests.await()
        }
        current()
        val receivedAt = System.currentTimeMillis()
        epoch(data.second.str("serverNow"))?.let { pickupClockOffsetMs = it - receivedAt }
        friends = data.first.optJSONArray("friends")?.objects().orEmpty()
        threads = data.first.optJSONArray("threads")?.objects().orEmpty()
        received = data.second.optJSONArray("received")?.objects().orEmpty()
        sent = data.second.optJSONArray("sent")?.objects().orEmpty()
    }
    fun load(silent: Boolean = false) { session.run(silent = silent) { readSocial() } }
    fun previewInvite(raw: String) {
        val ticket = ShareLinks.ticket(raw, "ticket")
        if (ticket == null) { session.error = "邀请链接格式不正确，请扫描或粘贴完整的 WeShirt 邀请"; return }
        session.run {
            val data = request("/api/social/invite?ticket=${vm.api.encoded(ticket)}", auth = false)
            preview = data; previewTicket = ticket
        }
    }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val launched = scannerSession
        scannerSession = null
        if (result.contents != null) {
            if (launched === session) previewInvite(result.contents) else vm.message("账号已切换，请重新扫描朋友二维码")
        }
    }
    fun makeInvite(kind: String) { session.run {
        val data = request("/api/social/invite", "POST", JSONObject().put("kind", kind))
        invite = (if (kind == "friend") "扫码添加好友" else "分享 WeShirt") to ShareLinks.social(state.endpoint, data.str("ticket"))
    } }
    fun respond(entry: JSONObject, action: String) {
        fun execute() { session.run(refresh = true) {
            request("/api/social/pickups/${vm.api.encoded(entry.str("id"))}/respond", "POST", JSONObject().put("action", action))
            readSocial()
            vm.message(when (action) { "complete" -> "已确认代取，请与好友交接"; "accept" -> "已接受代取"; else -> "已告知好友" })
        } }
        if (action == "complete") confirmation = PickupConfirmation("确认已取到衣物？", "确认已从「${entry.optJSONObject("task")?.str("machineName", "这台机器")}」取走衣物后继续，对应登记将标记为已取。", ::execute)
        else execute()
    }
    LaunchedEffect(session, initialInvite) {
        // Resolve the invitation first. No friendship is created until the user confirms.
        if (!initialInvite.isNullOrBlank()) previewInvite(initialInvite) else load()
    }
    LaunchedEffect(session, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { delay(30_000); now = System.currentTimeMillis(); if (contact == null && activeThread == null && invite == null && preview == null) load(true) }
        }
    }
    UserFeatureDialog("朋友与代取", close) { padding ->
        PullToRefreshBox(isRefreshing = session.busy, onRefresh = { load() }, modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { FeatureError(session) }
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(enabled = !session.busy, onClick = { haptics.tick(); makeInvite("friend") }, shape = RoundedCornerShape(12.dp)) {
                                    Icon(Icons.Outlined.QrCode2, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("我的二维码")
                                }
                                OutlinedButton(enabled = !session.busy, onClick = { haptics.tick(); makeInvite("share") }, shape = RoundedCornerShape(12.dp)) {
                                    Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("分享看板")
                                }
                                OutlinedButton(enabled = !session.busy && scannerSession == null, onClick = { haptics.tick(); scannerSession = session; scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("扫描 WeShirt 个人二维码").setBeepEnabled(false).setOrientationLocked(false)) }, shape = RoundedCornerShape(12.dp)) {
                                    Icon(Icons.Outlined.QrCodeScanner, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("扫码添加")
                                }
                            }
                            OutlinedTextField(inviteInput, { inviteInput = it.take(12_000) }, label = { Text("邀请链接或扫码内容") }, maxLines = 3, enabled = !session.busy, modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                FilledTonalButton(enabled = !session.busy && inviteInput.isNotBlank(), onClick = { haptics.tick(); previewInvite(inviteInput) }, shape = RoundedCornerShape(12.dp)) { Text("打开邀请") }
                            }
                            Text("扫码后需确认添加好友；分享看板不会自动添加好友。邀请链接 24 小时有效。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (initialPickupTaskId != null) {
                    val task = state.tasks.find { it.id == initialPickupTaskId && !it.done && !it.isArchived(now + it.clockOffsetMs) && !it.isExpired(now + it.clockOffsetMs) }
                    item { Text("请好友代取 · ${task?.name ?: "登记已更新"}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                    if (task != null) {
                        item { Text("选择方便帮忙的好友，确认后会通知对方。请等机器结束后再取衣。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (friends.none { !it.optBoolean("blocked") }) item { Text("还没有可邀请的好友，先扫码添加朋友。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        items(friends.filterNot { it.optBoolean("blocked") }, key = { "pickup.friend.${it.str("id")}" }) { friend ->
                            OutlinedButton(enabled = !session.busy, onClick = {
                                haptics.tick()
                                confirmation = PickupConfirmation("请 ${friend.str("nick")} 代取？", "机器：${task.name}\n会发送通知，等待好友接受后再协作取衣。") {
                                    session.run(refresh = true) {
                                        val response = request("/api/social/pickup", "POST", JSONObject().put("friendId", friend.str("id")).put("taskId", task.id))
                                        readSocial()
                                        vm.message(if (response.optBoolean("notified")) "代取请求已发送" else "请求已保存，好友可在站内查看")
                                    }
                                }
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) { Text("请 ${friend.str("nick")} 帮忙") }
                        }
                    }
                }
                item { SocialSectionHeader("我的好友", friends.size) }
                if (friends.isEmpty()) item { Text("还没有好友，把你的个人二维码分享给室友吧。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(friends, key = { "friend.${it.str("id")}" }) { friend ->
                    Card(Modifier.fillMaxWidth().animateItem(), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) { Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FeatureAvatar(friend.str("nick", "朋友"), friend.str("avatarUrl"), state)
                        Column(Modifier.weight(1f)) { Text(friend.str("nick", "朋友"), style = MaterialTheme.typography.titleMedium); if (friend.optBoolean("blocked")) Text("已屏蔽", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (!friend.optBoolean("blocked")) FilledTonalButton(onClick = { haptics.tick(); contact = friend.str("id") }, enabled = !session.busy, shape = RoundedCornerShape(12.dp)) { Text("联系 TA") }
                    } }
                }
                item { SocialSectionHeader("衣物联系", threads.size) }
                if (threads.isEmpty()) item { Text("暂时没有会话。联系使用者时先发送固定说明，对方接受后开启双向聊天。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(threads, key = { "thread.${it.str("id")}" }) { thread ->
                    val incomingPending = thread.str("state") == "pending" && thread.optBoolean("incoming")
                    Card(onClick = { haptics.tick(); activeThread = thread }, modifier = Modifier.fillMaxWidth().animateItem(), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, if (incomingPending) warningAccentColor().copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                val peer = thread.optJSONObject("peer")
                                FeatureAvatar(peer?.str("nick", "同学").orEmpty(), peer?.str("avatarUrl").orEmpty(), state)
                                Text(peer?.str("nick", "同学").orEmpty(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            }
                            Text(when (thread.str("state")) { "pending" -> if (thread.optBoolean("incoming")) "等待你的确认" else "等待对方确认"; "accepted" -> "可聊天"; "rejected" -> "已拒绝"; "blocked" -> "已屏蔽"; else -> "状态待刷新" }, style = MaterialTheme.typography.labelMedium, color = if (incomingPending) warningAccentColor() else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(thread.str("lastMessage").ifBlank { thread.str("requestText") }, maxLines = 3)
                        }
                    }
                }
                item { SocialSectionHeader("收到的代取请求", received.size) }
                if (received.isEmpty()) item { Text("暂时没有收到的请求。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(received, key = { "received.${it.str("id")}" }) { request -> PickupCard(request, now + pickupClockOffsetMs, session.busy, true, Modifier.animateItem(), ::respond) }
                item { SocialSectionHeader("发出的代取请求", sent.size) }
                if (sent.isEmpty()) item { Text("暂时没有发出的请求。在「我的洗衣」选择未取任务，即可请好友帮忙。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(sent, key = { "sent.${it.str("id")}" }) { request -> PickupCard(request, now + pickupClockOffsetMs, session.busy, false, Modifier.animateItem(), ::respond) }
            }
        }
    }
    preview?.let { data -> AlertDialog(onDismissRequest = { if (!session.busy) { preview = null; previewTicket = null } }, title = { Text(if (data.str("kind") == "share") "一起使用 WeShirt" else "确认添加好友") }, text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("${data.str("nick", "同学")}${if (data.str("kind") == "share") " 向你分享了洗衣房看板。" else " 邀请你成为好友，方便互相代取衣物。"}"); FeatureError(session) } }, dismissButton = { TextButton(enabled = !session.busy, onClick = { preview = null; previewTicket = null }) { Text("取消") } }, confirmButton = {
        TextButton(enabled = !session.busy && previewTicket != null, onClick = {
            haptics.confirm()
            if (data.str("kind") == "share") { preview = null; previewTicket = null; vm.tab(0); close() }
            else { val ticket = previewTicket; session.run(refresh = true) {
                val accepted = request("/api/social/accept", "POST", JSONObject().put("ticket", ticket))
                preview = null; previewTicket = null; inviteInput = ""
                readSocial(); vm.message(if (accepted.optBoolean("added")) "已添加好友" else "你们已经是好友了")
            } }
        }) { Text(if (data.str("kind") == "share") "去看板" else "确认添加好友") }
    }) }
    invite?.let { (title, url) -> ShareCodeDialog(title, url, "邀请 24 小时有效；二维码只包含邀请凭证，不包含登录信息。") { invite = null } }
    contact?.let { toUserId -> key(state.endpoint, state.profile?.id, toUserId) {
        // Use freshly loaded threads even when the application dashboard has not refreshed yet.
        ContactUserDialog(toUserId, null, state.copy(social = JSONObject(state.social.toString()).put("threads", org.json.JSONArray(threads))), vm) { contact = null; load() }
    } }
    activeThread?.let { current -> key(state.endpoint, state.profile?.id, current.str("id")) { PrivateThreadDialog(current, state, vm) { activeThread = null; load() } } }
    confirmation?.let { ask -> AlertDialog(onDismissRequest = { confirmation = null }, title = { Text(ask.title) }, text = { Text(ask.message) }, dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } }, confirmButton = { TextButton(enabled = !session.busy, onClick = { haptics.confirm(); confirmation = null; ask.action() }) { Text("确认") } }) }
}

@Composable private fun SocialSectionHeader(title: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(count.toString(), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun PickupCard(request: JSONObject, now: Long, busy: Boolean, received: Boolean, modifier: Modifier = Modifier, respond: (JSONObject, String) -> Unit) {
    val haptics = rememberUiHaptics()
    val task = request.optJSONObject("task")
    val state = request.str("state")
    val unavailable = task == null || task.optBoolean("unavailable")
    val done = task?.optBoolean("done") == true
    val endAt = task?.str("endAt")?.let(::epoch)
    val left = endAt?.let { ((it - now + 59_999) / 60_000).coerceAtLeast(0) }
    val needsAction = received && (state == "pending" || (state == "accepted" && !unavailable && !done))
    val statusColors = when (state) {
        "pending" -> warningContainerColor() to onWarningContainerColor()
        "accepted" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "completed" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, if (needsAction) warningAccentColor().copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(containerColor = if (needsAction) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLow),
    ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (received) "${request.optJSONObject("peer")?.str("nick", "朋友")} 请你代取" else "请 ${request.optJSONObject("peer")?.str("nick", "朋友")} 代取", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Surface(shape = RoundedCornerShape(50), color = statusColors.first, contentColor = statusColors.second) {
                Text(when (state) { "pending" -> "等待接受"; "accepted" -> "已接受代取"; "completed" -> "已完成代取"; "rejected" -> "暂不方便"; else -> "状态已更新" }, Modifier.padding(horizontal = 9.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(task?.str("machineName", "任务暂不可用").orEmpty(), style = MaterialTheme.typography.bodyLarge)
        Text(when { unavailable -> "任务已删除或暂不可用"; done -> "已确认取衣"; task?.optBoolean("completionConfirmed") == true -> "平台已确认完成 · 等待取衣"; left == null -> "结束时间待确认，请以现场为准"; left > 0 -> "预计剩余 $left 分钟，请等机器结束后取衣"; else -> "即将完成，等待设备确认后再取衣" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (received && state == "pending") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && !unavailable && !done, onClick = { haptics.confirm(); respond(request, "accept") }, shape = RoundedCornerShape(12.dp)) { Text("接受") }
            OutlinedButton(enabled = !busy, onClick = { haptics.tick(); respond(request, "reject") }, shape = RoundedCornerShape(12.dp)) { Text("不方便") }
        }
        if (received && state == "accepted" && !unavailable && !done) Button(enabled = !busy, onClick = { haptics.tick(); respond(request, "complete") }, shape = RoundedCornerShape(12.dp)) { Text("已帮忙取到") }
    } }
}
