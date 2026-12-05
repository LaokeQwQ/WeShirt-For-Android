@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.laoke.weshirt.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.laoke.weshirt.AppViewModel
import com.laoke.weshirt.data.*
import com.laoke.weshirt.ui.social.SocialDialog
import com.laoke.weshirt.ui.social.QueueNoticeDialog
import com.laoke.weshirt.ui.user.*
import kotlinx.coroutines.delay

private data class TaskConfirmation(val task: LaundryTask, val delete: Boolean)

@Composable fun LaundryScreen(state: AppState, vm: AppViewModel, login: () -> Unit) {
    if (state.profile == null) {
        EmptyPanel("你的洗衣，一目了然", "登录后查看登记、排队和好友代取。", Icons.Outlined.LocalLaundryService, "钉钉登录", login)
        return
    }
    key(state.endpoint, state.profile.id) { SignedInLaundryScreen(state, vm) }
}

@Composable private fun SignedInLaundryScreen(state: AppState, vm: AppViewModel) {
    val session = rememberUserFeatureSession(state, vm)
    val haptics = rememberUiHaptics()
    var social by remember { mutableStateOf(false) }
    var inspections by remember { mutableStateOf(false) }
    var queueNotices by remember { mutableStateOf(false) }
    var pickupTaskId by remember { mutableStateOf<String?>(null) }
    var picker by remember { mutableStateOf(false) }
    var registration by remember(state.profile?.id, state.building) { mutableStateOf<Machine?>(null) }
    var registrationError by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<TaskConfirmation?>(null) }
    var deleteError by remember(confirm?.task?.id) { mutableStateOf<String?>(null) }
    var history by rememberSaveable { mutableStateOf(false) }
    var historyQuery by rememberSaveable { mutableStateOf("") }
    var now by remember(state.updatedAt, state.tasksUpdatedAt) { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    val busy = session.busy || state.busy
    val savedSnapshot = state.savedLaundrySyncedAt.takeIf { state.tasksUpdatedAt == null }
    val tasksReady = state.authReady && savedSnapshot == null
    val permissions = state.access.optJSONObject("permissions")
    val tasksView = permissions?.optJSONObject("tasks")?.optBoolean("view", true) != false
    val tasksOperate = tasksReady && permissions?.optJSONObject("tasks")?.optBoolean("operate", true) != false
    val socialView = state.authReady && permissions?.optJSONObject("social")?.optBoolean("view", true) != false
    val role = state.access.optJSONObject("identity")?.str("role", state.profile?.role ?: "user") ?: state.profile?.role.orEmpty()
    val inspectionView = permissions?.optJSONObject("inspections")?.optBoolean("view", role in setOf("super", "admin", "volunteer")) ?: (role in setOf("super", "admin", "volunteer"))
    val hasNearFinish = remember(state.tasks) {
        val current = System.currentTimeMillis()
        state.tasks.any { t -> !t.done && t.endAt != null && (t.endAt - (current + t.clockOffsetMs)) in -60_000L..240_000L }
    }
    LaunchedEffect(owner, state.updatedAt, state.tasksUpdatedAt, hasNearFinish) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val current = System.currentTimeMillis()
                now = current
                val step = if (hasNearFinish) 5_000L else 15_000L
                delay((step - (current % step)).coerceAtLeast(1_000L))
            }
        }
    }
    val records = remember(state.tasks, state.savedLaundryTasks, savedSnapshot, now / 15_000) {
        laundryRecords(if (savedSnapshot != null) state.savedLaundryTasks else state.tasks, now)
    }
    val active = records.current
    val done = records.history
    val filteredHistory = remember(done, historyQuery) {
        done.filter { historyQuery.isBlank() || it.name.contains(historyQuery, true) || it.note.contains(historyQuery, true) }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("laundry-page"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (savedSnapshot != null) item {
            val syncedAt = java.time.Instant.ofEpochMilli(savedSnapshot).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("M 月 d 日 HH:mm"))
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("上次同步 · $syncedAt", style = MaterialTheme.typography.titleSmall)
                    Text(when {
                        state.sessionRestoring -> "账号正在后台恢复，恢复后可操作。"
                        state.authError != null || state.tasksRefreshFailed -> "暂未同步，当前记录仅供查看。"
                        else -> "正在同步最新记录，同步后可操作。"
                    }, style = MaterialTheme.typography.bodySmall)
                    if (state.authError != null || state.tasksRefreshFailed) TextButton(onClick = { vm.refresh() }) { Text("重试同步") }
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.LocalLaundryService, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        Column { Text("洗衣安排", style = MaterialTheme.typography.headlineSmall); Text("登记、等候与代取，都在这里", style = MaterialTheme.typography.bodyMedium) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LaundryStat("当前登记", if (tasksView) active.size else 0, Modifier.weight(1f))
                        if (state.authReady) LaundryStat("我的排队", state.queues.count { it.optBoolean("mine") }, Modifier.weight(1f))
                    }
                    if (tasksView) Button(onClick = { haptics.tick(); picker = true }, enabled = !busy && state.authReady && tasksOperate && state.machines.isNotEmpty(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("laundry-register"), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("登记一次洗衣")
                    }
                }
            }
        }
        item { FeatureError(session) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (socialView) LaundryShortcut("朋友与代取", "查看朋友请求，或请朋友帮忙", Icons.Outlined.PeopleOutline) { haptics.tick(); social = true }
                if (state.authReady && permissions?.optJSONObject("queue")?.optBoolean("view", true) != false) LaundryShortcut("预约提醒", "查看机器结束与排队通知", Icons.Outlined.NotificationsNone) { haptics.tick(); queueNotices = true }
            }
        }
        if (tasksView) {
            item { Text("当前洗衣", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp)) }
            if (active.isEmpty()) item {
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))) {
                    Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (savedSnapshot == null) "今天还没有洗衣安排" else "上次同步时没有进行中的洗衣", style = MaterialTheme.typography.titleMedium)
                        if (savedSnapshot == null) Text("选一台空闲机器登记，结束前会按你的设置提醒。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            items(active, key = { it.id }) { task ->
                val displayTask = if (savedSnapshot == null) state.laundryDisplayTask(task, now) else task
                LaundryTaskCard(displayTask, now, displayTask.canShowTake(now), busy, tasksOperate, socialView && tasksReady,
                    take = { haptics.tick(); confirm = TaskConfirmation(task, false) }, pickup = { haptics.tick(); pickupTaskId = task.id },
                    delete = { haptics.tick(); confirm = TaskConfirmation(task, true) }, cached = savedSnapshot != null,
                    modifier = Modifier.animateItem())
            }
        }
        if (state.queues.isNotEmpty()) item { Text("洗衣排队", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        items(state.queues, key = { "queue." + it.str("id", it.str("machineId")) }) { queue ->
            Card(Modifier.fillMaxWidth().animateItem(), shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(state.machines.find { it.id == queue.str("machineId") }?.name ?: "机器 ${queue.str("machineId")}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("${if (queue.optBoolean("mine")) "我的" else queue.str("nick", "同学") + "的"}排位 · 第 ${queue.optInt("position")} 位 · 预计使用 ${queue.optInt("durationMin")} 分钟", style = MaterialTheme.typography.bodySmall)
                val start = epoch(queue.str("startAt"))
                Text(if (start == null) "预计开始时间以机器剩余时间为准" else if (start > now) "预计 ${((start - now + 59_999) / 60_000)} 分钟后可用" else "预计等待时间已到，请核对机器现场状态")
                if (queue.optBoolean("uncertain")) Text("设备结束时间暂不明确，已按完整周期保守估算。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("排到队首后，机器结束前 3 分钟及结束时会提醒；到场后请核对设备和衣物。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (queue.optBoolean("mine")) TextButton(onClick = {
                    haptics.tick()
                    session.run(refresh = true) { request("/api/queue?machineId=${vm.api.encoded(queue.str("machineId"))}", "DELETE"); vm.message("已取消排队") }
                }, enabled = !busy && permissions?.optJSONObject("queue")?.optBoolean("operate", true) != false) { Text("取消排队") }
            } }
        }
        val received = state.social.optJSONArray("receivedPickups")?.objects().orEmpty().filter { it.str("state") in setOf("pending", "accepted") }
        if (socialView && received.isNotEmpty()) item {
            Card(onClick = { haptics.tick(); social = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, warningAccentColor().copy(alpha = 0.45f)), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("朋友请我代取 · ${received.size} 条", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                received.forEach { request -> Text(request.optJSONObject("task")?.str("machineName", "朋友的洗衣任务").orEmpty() + " · " + if (request.str("state") == "pending") "待确认" else "已接受") }
                Text("查看剩余时间并处理请求", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            } }
        }
        if (state.authReady && inspectionView) item {
            Card(onClick = { haptics.tick(); inspections = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) { Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Icon(Icons.AutoMirrored.Outlined.FactCheck, null, Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { Text("楼栋巡检", style = MaterialTheme.typography.titleMedium); Text("整轮检查，仅记录异常；全景照片选填", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            } }
        }
        if (tasksView) {
            item { Text("登记满 72 小时自动归档，满 336 小时自动清除。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item {
                LaundryShortcut(
                    title = "历史洗衣记录 · ${done.size}",
                    subtitle = if (history) "点击收起" else "查看已取衣和归档记录",
                    icon = Icons.Outlined.History,
                    trailing = { ExpandChevron(expanded = history, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                ) { haptics.tick(); history = !history }
            }
            if (history) {
                item(key = "history-search") { OutlinedTextField(historyQuery, { historyQuery = it.take(100) }, label = { Text("按机器名称或备注搜索") }, modifier = Modifier.fillMaxWidth().animateItem(), singleLine = true) }
                if (filteredHistory.isEmpty()) item(key = "history-empty") { Text(if (done.isEmpty()) "暂时没有归档的洗衣记录。" else "没有匹配的洗衣记录。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(filteredHistory, key = { "done.${it.id}" }) { task -> Card(Modifier.fillMaxWidth().animateItem(), shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(task.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(if (task.done) "已取衣 · 已归档" else "已归档 · 未确认取衣", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    task.startAt?.let { Text(java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (savedSnapshot == null) {
                        TaskDetailText(task)
                        TextButton(onClick = { haptics.tick(); confirm = TaskConfirmation(task, true) }, enabled = !busy && tasksOperate) { Text("删除记录", color = MaterialTheme.colorScheme.error) }
                    }
                } } }
            }
        }
    }
    if (picker) AlertDialog(onDismissRequest = { picker = false }, title = { Text("选择机器") }, text = {
        LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.machines.sortedBy { it.availability(now) }, key = { it.id }) { machine ->
                val pillColors = machineStatusColors(
                    when {
                        machine.state == "faulty" -> MachineBoardState.FAULT
                        machine.state == "abnormal" -> MachineBoardState.REVIEW
                        machine.state == "idle" && machine.suspectedUncollected -> MachineBoardState.PICKUP
                        machine.state == "idle" -> MachineBoardState.AVAILABLE
                        machine.state == "occupied" -> MachineBoardState.RUNNING
                        else -> MachineBoardState.UNKNOWN
                    }
                )
                Surface(
                    onClick = { haptics.tick(); registration = machine; picker = false; registrationError = null },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(machine.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Surface(shape = RoundedCornerShape(50), color = pillColors.first, contentColor = pillColors.second) {
                            Text(machine.stateLabel, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { picker = false }) { Text("返回") } })
    registration?.takeIf { state.authReady }?.let { machine ->
        RegisterDialog(machine, busy, registrationError, { registration = null }) { minutes, note, disinfectant, cleaned, useMachine, selfClean ->
            registrationError = null
            vm.register(machine, minutes, note, disinfectant, cleaned, useMachine, selfClean,
                onSuccess = { registration = null }, onFailure = { registrationError = it })
        }
    }
    confirm?.let { ask ->
        if (ask.delete) {
            AlertDialog(onDismissRequest = { if (!busy) confirm = null }, title = { Text("删除登记？") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${ask.task.name}\n删除这条记录并释放登记占用，机器远端状态不会随登记删除改变。")
                    deleteError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }, dismissButton = { TextButton(enabled = !busy, onClick = { confirm = null }) { Text("取消") } }, confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    haptics.confirm()
                    deleteError = null
                    vm.deleteLaundryTask(ask.task.id, onSuccess = { confirm = null }, onFailure = { deleteError = it })
                }) { Text(if (busy) "正在删除…" else "确认删除") }
            })
        } else key(ask.task.id) {
            TaskTakeDialog(
                title = "确认已取衣？",
                detail = "${ask.task.name}\n请确认已经取走自己的衣物。确认后会结束这条登记并释放登记占用。",
                cancelLabel = "取消",
                confirmLabel = "已取走衣物",
                busy = busy,
                close = { confirm = null },
                onBackgroundFailure = vm::message,
            ) { succeeded, failed -> vm.take(ask.task.id, onSuccess = succeeded, onFailure = failed) }
        }
    }
    if (social || pickupTaskId != null) SocialDialog(state, vm, { social = false; pickupTaskId = null }, pickupTaskId)
    if (inspections) InspectionScreen(state, vm) { inspections = false }
    if (queueNotices) QueueNoticeDialog(state, vm) { queueNotices = false }
}

@Composable private fun LaundryStat(label: String, count: Int, modifier: Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surface.copy(alpha = .6f), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(count.toString(), style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable private fun LaundryShortcut(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    trailing: (@Composable () -> Unit)? = null,
    click: () -> Unit,
) {
    Card(
        onClick = click,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) { Icon(icon, null, Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (trailing != null) trailing() else Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun laundryTaskProgress(task: LaundryTask, now: Long): Float? {
    if (task.done || task.completionConfirmed) return 1f
    val end = task.endAt ?: return null
    val platformNow = now + task.clockOffsetMs
    val start = task.startAt?.takeIf { end > it }
        ?: task.minutes?.takeIf { it > 0 }?.let { end - it * 60_000L }
        ?: return null
    val total = (end - start).coerceAtLeast(1L)
    return ((platformNow - start).toFloat() / total.toFloat()).coerceIn(0.02f, 1f)
}

@Composable internal fun LaundryTaskCard(task: LaundryTask, now: Long, finished: Boolean, busy: Boolean,
                                       tasksOperate: Boolean, socialView: Boolean, take: () -> Unit, pickup: () -> Unit, delete: () -> Unit,
                                       modifier: Modifier = Modifier, cached: Boolean = false) {
    var menu by remember(task.id) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val bannerBg = if (finished) warningContainerColor() else scheme.primaryContainer
    val bannerFg = if (finished) onWarningContainerColor() else scheme.onPrimaryContainer
    val rawProgress = if (cached) null else laundryTaskProgress(task, now)
    Card(
        modifier = modifier.fillMaxWidth().smoothContentSize().testTag("laundry-task:${task.id}"),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, if (finished) warningAccentColor().copy(alpha = 0.45f) else scheme.outlineVariant.copy(alpha = 0.5f)),
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = RoundedCornerShape(16.dp), color = if (finished) warningContainerColor() else scheme.secondaryContainer) {
                    Icon(if (task.kind == "dryer") Icons.Outlined.Air else Icons.Outlined.LocalLaundryService, null, Modifier.padding(11.dp).size(26.dp), tint = if (finished) onWarningContainerColor() else scheme.onSecondaryContainer)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(task.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (task.kind == "dryer") "烘干登记" else "洗衣登记", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                }
                if (!cached) Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.testTag("laundry-task-more:${task.id}")) { Icon(Icons.Outlined.MoreHoriz, "登记操作") }
                    DropdownMenu(menu, { menu = false }) { DropdownMenuItem(text = { Text("删除登记", color = scheme.error) }, onClick = { menu = false; delete() }, enabled = !busy && tasksOperate, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) }) }
                }
            }
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = bannerBg) {
                val timing = if (cached && !task.done && !task.completionConfirmed) {
                    task.endAt?.let {
                        val time = java.time.Instant.ofEpochMilli(it - task.clockOffsetMs).atZone(java.time.ZoneId.systemDefault())
                            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                        "上次预计 $time 完成"
                    } ?: "结束时间待同步"
                } else laundryTimeLabel(task, now)
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(timing, Modifier.testTag("laundry-task-time:${task.id}"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = bannerFg)
                    if (rawProgress != null) {
                        val animatedProgress by animateFloatAsState(
                            targetValue = rawProgress,
                            animationSpec = tween(UiMotion.TransitionMs, easing = UiMotion.StandardEasing),
                            label = "laundryTaskProgress",
                        )
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                            color = if (finished) warningAccentColor() else scheme.primary,
                            trackColor = bannerFg.copy(alpha = 0.16f),
                        )
                    }
                }
            }
            if (!cached) TaskDetailText(task)
            if (!cached && !task.done && (finished || socialView)) {
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.6f))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (finished) Button(onClick = take, enabled = !busy && tasksOperate, modifier = Modifier.heightIn(min = 48.dp).testTag("laundry-take:${task.id}"), shape = RoundedCornerShape(14.dp)) { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("我已取衣") }
                    if (socialView) OutlinedButton(onClick = pickup, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp).testTag("laundry-pickup:${task.id}"), shape = RoundedCornerShape(14.dp)) { Text("请 TA 代取") }
                }
            }
        }
    }
}

@Composable private fun TaskDetailText(task: LaundryTask) {
    val timing = when {
        task.timingSource == "upstream" -> "按最新平台时间同步" + if (task.timeOffsetMinutes != 0) " · 校准 ${if(task.timeOffsetMinutes > 0) "+" else ""}${task.timeOffsetMinutes} 分钟" else ""
        task.mode == "machine" -> if (task.estimated) "按估算时间提醒，请核对现场状态" else "按机器时间提醒 · 程序未提供"
        task.program == "self_clean" -> "桶自洁 · 6 分钟提醒"
        task.minutes != null -> "自行设置 ${task.minutes} 分钟提醒，不代表机器远端状态"
        else -> null
    }
    if (timing != null) Text(timing, style = MaterialTheme.typography.bodySmall)
    if (task.note.isNotBlank()) Text("公开备注：${task.note}")
    if (task.kind != "dryer") Text("消毒液：${if (task.disinfectant) "使用" else "未使用"} · 自清洁：${if (task.selfCleaned) "已记录" else "未记录"}", style = MaterialTheme.typography.bodySmall)
}

internal fun laundryTimeLabel(task: LaundryTask, now: Long): String {
    if (task.done) return "已确认取衣"
    if (task.completionConfirmed) return "平台已确认完成 · 等待取衣"
    val platformNow = now + task.clockOffsetMs
    val end = task.endAt
    if (task.deviceStillRunning(now) && (end == null || end <= platformNow || task.timingSource == "none"))
        return "机器仍在运行 · 剩余时间待更新"
    if (end == null) return "结束时间待确认"
    if (end > platformNow) return "${if(task.timingSource == "upstream") "平台" else "预计"}剩余 ${((end - platformNow + 59_999) / 60_000).coerceAtLeast(1)} 分钟"
    if (task.timingSource == "upstream") return "即将完成"
    val overdue = ((platformNow - end) / 60_000).coerceAtLeast(0)
    return if (overdue == 0L) "登记计时已到 · 请现场确认" else "登记计时结束${when { overdue < 60 -> "$overdue 分钟"; overdue < 1440 -> "${overdue / 60} 小时"; else -> "${overdue / 1440} 天" }} · 请确认机器和衣物"
}
