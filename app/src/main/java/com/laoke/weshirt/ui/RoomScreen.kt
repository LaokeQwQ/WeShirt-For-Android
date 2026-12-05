@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.laoke.weshirt.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.laoke.weshirt.AppViewModel
import com.laoke.weshirt.data.*
import com.laoke.weshirt.room.*
import kotlinx.coroutines.delay

@Composable fun RoomScreen(state: AppState, onMachine: (Machine) -> Unit, onQuality: (String) -> Unit, allow3D: Boolean = true, onViewChanged: () -> Unit = {}, occluded: Boolean = false) {
    val scene = RoomScene.forBuilding(state.building) ?: RoomScene.GUIYUAN
    val preview = scene == RoomScene.LIUYUAN
    var threeD by rememberSaveable(state.endpoint, state.building, allow3D) { mutableStateOf(allow3D) }
    var rendererUnavailable by rememberSaveable(state.endpoint, state.building) { mutableStateOf(false) }
    var onlyFavorites by rememberSaveable(state.endpoint, state.building) { mutableStateOf(false) }
    val viewState = key(state.endpoint, state.building) { rememberSaveableStateHolder() }
    var renderer by remember { mutableStateOf<LaundryRoomView?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var lastNotice by remember { mutableStateOf("") }
    var facility by remember { mutableStateOf<RoomFacility?>(null) }
    var selectedMachineId by remember(state.endpoint, state.building) { mutableStateOf<String?>(null) }
    val haptics = rememberUiHaptics()
    val owner = LocalLifecycleOwner.current
    val currentMachines by rememberUpdatedState(state.machines)
    val currentOnMachine by rememberUpdatedState(onMachine)
    val currentOnQuality by rememberUpdatedState(onQuality)
    val hasNearFinish = remember(state.machines) {
        val current = System.currentTimeMillis()
        state.machines.any { m -> m.state == "occupied" && m.finishAt != null && (m.finishAt - (current + m.clockOffsetMs)) in -60_000L..240_000L }
    }
    val now by produceState(System.currentTimeMillis(), owner, hasNearFinish) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val current = System.currentTimeMillis()
                value = current
                val step = if (hasNearFinish) 5_000L else 15_000L
                delay((step - (current % step)).coerceAtLeast(1_000L))
            }
        }
    }
    val machines = remember(state.machines, onlyFavorites, state.favorites, now) {
        state.machines.filter { !onlyFavorites || it.id in state.favorites }
            .sortedWith(compareBy<Machine> { it.availability(now) }.thenBy { it.slot.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.slot }.thenBy { it.id })
    }
    val projection = remember(preview, state.machines, state.queues, now / 15_000) {
        if (preview) WebRoomProjection(emptyList(), false) else {
            val counts = state.queues.groupingBy { it.str("machineId") }.eachCount()
            projectWebRoom(state.machines, now).let { room -> room.copy(machines = room.machines.map { it.copy(queueCount = counts[it.id] ?: 0) }) }
        }
    }
    val sceneAvailable = preview || projection.hasBoundMachines
    val showing3D = allow3D && threeD && !rendererUnavailable && sceneAvailable
    LaunchedEffect(showing3D, scene) {
        selectedMachineId = null
        facility = null
        onViewChanged()
    }
    val pausedByOverlay = occluded || facility != null
    DisposableEffect(owner, renderer, pausedByOverlay) {
        val room = renderer
        fun syncLifecycle() {
            if (!pausedByOverlay && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) room?.lifecycleResume()
            else room?.lifecyclePause()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> syncLifecycle()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_DESTROY -> room?.lifecyclePause()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        syncLifecycle()
        onDispose { owner.lifecycle.removeObserver(observer); room?.lifecyclePause() }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            lastNotice = notice!!
            delay(3000)
            notice = null
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val roomHeight = maxHeight
    val compact = roomHeight < 480.dp
    val compactScroll = rememberScrollState()
    Column(Modifier.fillMaxSize().let { if (showing3D && compact) it.verticalScroll(compactScroll) else it }, verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
        RoomDataNotice(state.boardFromCache, state.boardWarning)
        if(allow3D) RoomViewModeSwitch(showing3D, sceneAvailable,
            showRoom = { rendererUnavailable = false; threeD = true }, showList = { threeD = false })
        if(showing3D) {
            if (!preview) RoomToolsToolbar(onlyFavorites, { onlyFavorites = !onlyFavorites }, { facility = RoomFacility.BOILER })
            Box(Modifier.fillMaxWidth().let { if (compact) it.height((roomHeight - 188.dp).coerceAtLeast(180.dp)) else it.weight(1f) }.padding(horizontal = 12.dp).clip(RoundedCornerShape(28.dp)).testTag("native-room-scene")) {
                key(scene) {
                    AndroidView(factory = { context -> LaundryRoomView(context, roomScene = scene).also { view ->
                        renderer = view
                        view.onMachineSelected = { id -> currentMachines.find { it.id == id }?.let { selectedMachineId = id; currentOnMachine(it) } ?: currentOnQuality("该机位尚未绑定设备，请在机器列表选择") }
                        view.onFacilitySelected = { facility = it }
                        view.onQualityChanged = { quality -> if(quality.showDowngradeNotice) notice = "为保持流畅，已自动调整画质 · ${quality.targetFps} 帧" }
                        view.onRendererError = { _ ->
                            // The list remains available when the device cannot create the 3D room.
                            rendererUnavailable = true
                            threeD = false
                        }
                    } }, modifier = Modifier.fillMaxSize(), onRelease = { released ->
                        released.dispose()
                        if(renderer === released) renderer = null
                    }, update = {
                        it.setMachines(projection.machines)
                        it.setPerformanceMode(runCatching { PerformanceMode.valueOf(state.quality) }.getOrDefault(PerformanceMode.AUTO))
                    })
                }
                FilledTonalIconButton(onClick = { haptics.tick(); selectedMachineId = null; renderer?.resetCamera() }, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                    Icon(Icons.Outlined.RestartAlt, "返回房间全景")
                }
                val darkLegend = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                Surface(
                    modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        val legend = if (preview) listOf("机位尚未绑定" to MaterialTheme.colorScheme.outline)
                        else listOf(
                            "空闲" to if (darkLegend) Color(0xFF4ADE80) else Color(0xFF16A34A),
                            "使用中" to if (darkLegend) Color(0xFFFBBF24) else Color(0xFFD97706),
                            "疑似未取" to if (darkLegend) Color(0xFFFB923C) else Color(0xFFEA580C),
                            "故障" to if (darkLegend) Color(0xFFF87171) else Color(0xFFDC2626),
                        )
                        legend.forEach { (label, dotColor) ->
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                                Text(label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                if (!preview && machines.isEmpty()) Surface(Modifier.align(Alignment.Center).padding(24.dp), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .95f)) {
                    Text(if (onlyFavorites) "还没有收藏机器" else "当前楼栋暂无机器数据", Modifier.padding(20.dp))
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = notice != null,
                    modifier = Modifier.align(Alignment.TopCenter).padding(16.dp),
                    enter = UiMotion.bannerEnter(),
                    exit = UiMotion.bannerExit(),
                ) {
                    Surface(color = MaterialTheme.colorScheme.inverseSurface, shape = RoundedCornerShape(16.dp)) {
                        Text(notice ?: lastNotice, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (!preview) RoomMachineShortcuts(
                machines = if (onlyFavorites) projection.machines.filter { it.id in state.favorites } else projection.machines,
                selectedId = selectedMachineId,
                onSelect = { target -> currentMachines.find { it.id == target.id }?.let { machine ->
                    selectedMachineId = machine.id
                    renderer?.focusMachine(machine.id)
                    onMachine(machine)
                } },
                compact = compact
            )
            if (!compact) Text(if (preview) "拖动环视 · 双指缩放" else "拖动环视 · 双指缩放 · 点按机器查看",
                Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!preview && !compact && onlyFavorites && machines.isEmpty()) Text("在机器详情中收藏后，可在这里快速选择。", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall)
        }
        if (!showing3D) {
            viewState.SaveableStateProvider("machine-list") {
                MachineBoard(
                    machines = state.machines,
                    favorites = state.favorites,
                    now = now,
                    updatedAt = state.updatedAt,
                    onMachine = onMachine,
                    modifier = Modifier.weight(1f),
                    header = if (rendererUnavailable) ({
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("已切换机器列表", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { rendererUnavailable = false; threeD = true }) { Text("重试 3D") }
                        }
                    }) else null,
                )
            }
        } else if (!preview && !compact) FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val idle = machines.count { it.state == "idle" && !it.suspectedUncollected }
            Text("${machines.size} 台机器", style = MaterialTheme.typography.labelLarge)
            Text("$idle 台空闲", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            Text("${machines.count { it.state == "occupied" }} 台使用中", style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(2.dp))
    }
    }
    facility?.let { selected ->
        AlertDialog(
            onDismissRequest = { facility = null },
            title = { Text(when (selected) { RoomFacility.BOILER -> "开水机使用须知"; RoomFacility.WASHER_NOTICE -> "洗衣机使用须知"; RoomFacility.DRYER_NOTICE -> "烘干机使用须知" }) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).smoothContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        RoomFacility.entries.forEach { option ->
                            FilterChip(
                                selected = selected == option,
                                onClick = { haptics.tick(); facility = option },
                                label = { Text(when (option) { RoomFacility.BOILER -> "开水机"; RoomFacility.WASHER_NOTICE -> "洗衣机"; RoomFacility.DRYER_NOTICE -> "烘干机" }, maxLines = 1) },
                            )
                        }
                    }
                    AnimatedContent(targetState = selected, transitionSpec = { UiMotion.pageTransition() }, label = "facilityRules") { current ->
                        val items = when (current) {
                            RoomFacility.BOILER -> listOf("先把水杯放稳，再刷卡接水。", "水温很高，接水时小心蒸汽和飞溅。", "接好后记得关水，给下一位留个方便。")
                            RoomFacility.WASHER_NOTICE -> listOf("先在这台机器上登记，再按启动", "洗完及时取衣，疑似未取状态需要现场确认", "故障先看现场，再在机器上留言", "地面有水先拖干，再开始下一筒")
                            RoomFacility.DRYER_NOTICE -> listOf("衣物先脱水，再放进烘干机", "到时及时取出，避免回潮", "滤网有毛絮就清掉", "烘干中途开门，先等滚筒停稳")
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items.forEachIndexed { index, line -> Text("${index + 1}. $line", style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { facility = null }) { Text("知道了") } },
        )
    }
}

/** Cache origin, rather than a slow upstream timestamp, owns the historical-data banner. */
@Composable
internal fun RoomDataNotice(boardFromCache: Boolean, warning: String?) {
    val showWarning = !warning.isNullOrBlank() && warning != HISTORICAL_BOARD_LOADING_MESSAGE
    var lastWarning by remember { mutableStateOf("") }
    if (showWarning) lastWarning = warning!!
    AnimatedVisibility(visible = boardFromCache, enter = UiMotion.bannerEnter(), exit = UiMotion.bannerExit()) {
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("board-history-loading"),
            shape = RoundedCornerShape(14.dp),
            color = warningContainerColor(),
            contentColor = onWarningContainerColor(),
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.History, null, Modifier.size(18.dp))
                Text(HISTORICAL_BOARD_LOADING_MESSAGE, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    AnimatedVisibility(visible = showWarning, enter = UiMotion.bannerEnter(), exit = UiMotion.bannerExit()) {
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("board-freshness-warning"),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Text(
                text = if (showWarning) warning!! else lastWarning,
                modifier = Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Room-wide tools sit above the scene, separate from the physical slot strip below it. */
@Composable
internal fun RoomToolsToolbar(onlyFavorites: Boolean, onFavorites: () -> Unit, onFacilities: () -> Unit) {
    val haptics = rememberUiHaptics()
    val scheme = MaterialTheme.colorScheme
    val favContainer by animateColorAsState(
        targetValue = if (onlyFavorites) scheme.secondaryContainer else Color.Transparent,
        animationSpec = tween(UiMotion.FastMs, easing = UiMotion.StandardEasing),
        label = "roomFavBg",
    )
    val favContent by animateColorAsState(
        targetValue = if (onlyFavorites) scheme.onSecondaryContainer else scheme.primary,
        animationSpec = tween(UiMotion.FastMs, easing = UiMotion.StandardEasing),
        label = "roomFavFg",
    )
    val favBorder by animateColorAsState(
        targetValue = if (onlyFavorites) scheme.secondaryContainer else scheme.outlineVariant,
        animationSpec = tween(UiMotion.FastMs, easing = UiMotion.StandardEasing),
        label = "roomFavBorder",
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("room-tools"), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = { haptics.tick(); onFavorites() },
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = onlyFavorites }.testTag("room-favorites"),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            border = BorderStroke(1.dp, favBorder),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = favContainer, contentColor = favContent),
        ) {
            Icon(if (onlyFavorites) Icons.Outlined.Star else Icons.Outlined.StarOutline, null, Modifier.size(18.dp).testTag("room-favorites-icon"))
            Spacer(Modifier.width(8.dp))
            Text("常用机器", maxLines = 2)
        }
        OutlinedButton(
            onClick = { haptics.tick(); onFacilities() },
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("room-facilities"),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            border = BorderStroke(1.dp, scheme.outlineVariant),
        ) {
            Icon(Icons.Outlined.Info, "设施须知", Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("设施信息", maxLines = 2)
        }
    }
}

/** The mode controls keep the full row so text and touch targets never compete with a trailing chip. */
@Composable
internal fun RoomViewModeSwitch(showing3D: Boolean, roomAvailable: Boolean, showRoom: () -> Unit, showList: () -> Unit) {
    val haptics = rememberUiHaptics()
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("room-view-mode")) {
        SegmentedButton(showing3D, { if (!showing3D) haptics.tick(); showRoom() }, SegmentedButtonDefaults.itemShape(0, 2), modifier = Modifier.heightIn(min = 48.dp).testTag("room-mode-3d"), enabled = roomAvailable, icon = {}) {
            Text("3D 洗衣房", maxLines = 2)
        }
        SegmentedButton(!showing3D, { if (showing3D) haptics.tick(); showList() }, SegmentedButtonDefaults.itemShape(1, 2), modifier = Modifier.heightIn(min = 48.dp).testTag("room-mode-list"), icon = {}) {
            Text("机器列表", maxLines = 2)
        }
    }
}

/** Mirrors the Web room's fixed physical slot order, rather than sorting buttons by changing availability. */
@Composable
internal fun RoomMachineShortcuts(machines: List<RoomMachine>, selectedId: String?, onSelect: (RoomMachine) -> Unit, compact: Boolean = false) {
    val haptics = rememberUiHaptics()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        if (!compact) Text("机位快捷选择", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyRow(Modifier.fillMaxWidth().testTag("room-machine-shortcuts"), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(machines, key = { it.id }) { machine ->
                val bound = !machine.id.startsWith("unbound:")
                val status = when (machine.state) {
                    RoomMachineState.IDLE -> "空闲"
                    RoomMachineState.RUNNING, RoomMachineState.FINISHING -> "使用中"
                    RoomMachineState.AWAITING_PICKUP -> "疑似未取"
                    RoomMachineState.REVIEW -> "待复核"
                    RoomMachineState.FAULT -> "暂不可用"
                    RoomMachineState.UNKNOWN -> if (bound) "状态待更新" else "未绑定"
                }
                val scheme = MaterialTheme.colorScheme
                val colors = when (machine.state) {
                    RoomMachineState.IDLE -> scheme.primaryContainer to scheme.onPrimaryContainer
                    RoomMachineState.RUNNING, RoomMachineState.FINISHING -> scheme.secondaryContainer to scheme.onSecondaryContainer
                    RoomMachineState.AWAITING_PICKUP, RoomMachineState.REVIEW -> warningContainerColor() to onWarningContainerColor()
                    RoomMachineState.FAULT -> scheme.errorContainer to scheme.onErrorContainer
                    RoomMachineState.UNKNOWN -> scheme.surfaceContainerHigh to scheme.onSurfaceVariant
                }
                val selected = selectedId == machine.id
                val containerColor by animateColorAsState(
                    targetValue = if (selected) scheme.primary else colors.first,
                    animationSpec = tween(UiMotion.FastMs, easing = UiMotion.StandardEasing),
                    label = "slotBg",
                )
                val contentColor by animateColorAsState(
                    targetValue = if (selected) scheme.onPrimary else colors.second,
                    animationSpec = tween(UiMotion.FastMs, easing = UiMotion.StandardEasing),
                    label = "slotFg",
                )
                val borderColor by animateColorAsState(
                    targetValue = if (selected) scheme.primary else scheme.outlineVariant,
                    animationSpec = tween(UiMotion.FastMs, easing = UiMotion.StandardEasing),
                    label = "slotBorder",
                )
                OutlinedButton(
                    onClick = { haptics.tick(); onSelect(machine) }, enabled = bound,
                    modifier = Modifier.widthIn(min = 60.dp).heightIn(min = 52.dp).testTag("room-slot:${machine.slot}").semantics {
                        contentDescription = "${machine.slot.removePrefix("D")}号${if (machine.kind == "dryer") "烘干机" else "洗衣机"} · ${machine.label}"
                        stateDescription = status + if (selected) " · 已选择" else ""
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = containerColor, contentColor = contentColor),
                    border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                ) { Text(machine.slot, style = MaterialTheme.typography.titleMedium, maxLines = 1) }
            }

        }
    }
}

@Composable fun MachineSheet(machine: Machine, state: AppState, vm: AppViewModel, close: () -> Unit, login: () -> Unit) {
    val session = rememberMachineActionSession(state, vm)
    val haptics = rememberUiHaptics()
    val frozen = MachineActionSnapshot(state.endpoint, state.profile?.id, state.building, machine)
    var registration by remember(state.endpoint, state.profile?.id, state.building, machine.id) { mutableStateOf<Machine?>(null) }
    var commentsVisible by remember { mutableStateOf(false) }
    var contact by remember { mutableStateOf(false) }
    var favoriteConfirmation by remember { mutableStateOf<MachineActionSnapshot?>(null) }
    var registrationError by remember { mutableStateOf<String?>(null) }
    var moreActions by remember(machine.id) { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    val now by produceState(System.currentTimeMillis(), owner, machine.state) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val current = System.currentTimeMillis()
                value = current
                val step = if (machine.state == "occupied") 5_000L else 15_000L
                delay((step - (current % step)).coerceAtLeast(1_000L))
            }
        }
    }
    val currentClose by rememberUpdatedState(close)
    var active by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { active = false } }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(),
        sheetMaxWidth = 560.dp,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        MachineSheetFrame(machine, machine.id in state.favorites, state.authReady && !state.busy && !session.busy, close,
            favoriteClick = { haptics.tick(); if (state.profile == null) login() else favoriteConfirmation = frozen },
            register = { haptics.tick(); if (state.profile == null) login() else { registrationError = null; registration = machine } }) {
            session.error?.let {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer) {
                    Text(it, Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                }
            }
            session.feedback?.let {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(it, Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodySmall)
                }
            }
            state.boardWarning?.let {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer) {
                    Text(it, Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                }
            }
            val boardStatus = machineBoardStatus(machine, now)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    boardStatus.detail?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                    Text("设备状态以现场为准；预计时间归零后仍需确认是否结束。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (machine.note.isNotBlank()) Text("公开备注：${machine.note}", style = MaterialTheme.typography.bodyMedium)
                    if (machine.disinfectant || machine.selfCleaned) {
                        Text(
                            listOfNotNull("已使用消毒液".takeIf { machine.disinfectant }, "已做自清洁".takeIf { machine.selfCleaned }).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (machine.health.isNotBlank()) Text(machine.health, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (machine.suspectedUncollected) Text("疑似未取衣 · 请先确认现场情况", color = warningAccentColor(), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                }
            }
            if (!state.authReady) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (state.sessionRestoring) "账号正在后台恢复，机器状态可正常查看。" else "账号暂未恢复，机器状态可正常查看。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.authError != null) TextButton(onClick = { vm.refresh() }, enabled = !state.sessionRestoring) { Text("重试恢复账号") }
                    }
                }
            }
            OutlinedButton(
                onClick = { haptics.tick(); if (state.profile == null) login() else commentsVisible = true },
                enabled = state.authReady,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("查看这台机器的留言")
            }
            if (state.authReady && machine.occupantId.isNotBlank() && machine.occupantId != state.profile?.id) {
                OutlinedButton(
                    onClick = { haptics.tick(); if (state.profile == null) login() else contact = true },
                    enabled = !state.busy && !session.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Outlined.PersonOutline, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("联系使用者")
                }
            }
            if (state.authReady) MachineFeedback(machine, state, vm, session, login)
            OutlinedButton(
                onClick = { haptics.tick(); moreActions = !moreActions },
                enabled = state.authReady,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("machine-more-actions"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(if (moreActions) "收起排队与现场反馈" else "排队预约与现场反馈")
                Spacer(Modifier.width(6.dp))
                ExpandChevron(expanded = moreActions)
            }
            AnimatedSectionVisibility(visible = state.authReady && moreActions) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    MachineActions(machine, state, vm, session, login)
                }
            }
        }
    }
    registration?.takeIf { state.authReady }?.let { target ->
        RegisterDialog(target, state.busy || session.busy, registrationError, { registration = null }) { minutes, note, disinfectant, cleaned, useMachine, selfClean ->
            registrationError = null
            vm.register(target, minutes, note, disinfectant, cleaned, useMachine, selfClean,
                onSuccess = { if (active) { registration = null; currentClose() } }, onFailure = { if (active) registrationError = it })
        }
    }
    favoriteConfirmation?.takeIf { state.authReady }?.let { target -> AlertDialog(onDismissRequest = { favoriteConfirmation = null }, title = { Text(if (machine.id in state.favorites) "取消收藏机器？" else "收藏这台机器？") }, text = { Text(target.machine.name) }, confirmButton = { TextButton(enabled = !state.busy && !session.busy, onClick = {
        haptics.confirm()
        favoriteConfirmation = null
        session.run(target, "") { request(target, "/api/user/favorites/toggle", org.json.JSONObject().put("machineId", target.machine.id), resource = ""); feedback = "常用机器已更新" }
    }) { Text("确认") } }, dismissButton = { TextButton(onClick = { favoriteConfirmation = null }) { Text("取消") } }) }
    if (state.authReady && contact && machine.occupantId.isNotBlank() && machine.occupantId != state.profile?.id) key(machine.occupantId) { com.laoke.weshirt.ui.social.ContactUserDialog(machine.occupantId, machine.id, state, vm) { contact = false } }
    if (state.authReady && commentsVisible) MachineCommentsDialog(machine, state, vm) { commentsVisible = false }
}

/** Header and primary action stay reachable while the details scroll, including short landscape windows. */
@Composable
internal fun MachineSheetFrame(machine: Machine, favorite: Boolean, enabled: Boolean, close: () -> Unit, favoriteClick: () -> Unit = {}, register: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val badgeColors = machineStatusColors(
        when {
            machine.state == "faulty" -> MachineBoardState.FAULT
            machine.state == "abnormal" -> MachineBoardState.REVIEW
            machine.state == "idle" && machine.suspectedUncollected -> MachineBoardState.PICKUP
            machine.state == "idle" -> MachineBoardState.AVAILABLE
            machine.state == "occupied" -> MachineBoardState.RUNNING
            else -> MachineBoardState.UNKNOWN
        }
    )
    Column(Modifier.fillMaxWidth().fillMaxHeight(.88f).imePadding().testTag("machine-sheet")) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(machine.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (machine.originalName.isNotBlank() && machine.originalName != machine.name) Text("原名：${machine.originalName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Surface(shape = RoundedCornerShape(50), color = badgeColors.first, contentColor = badgeColors.second) {
                    Text(machine.stateLabel, Modifier.padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
            IconButton(onClick = favoriteClick, enabled = enabled) {
                Icon(
                    if (favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                    if (favorite) "取消收藏机器" else "收藏机器",
                    tint = if (favorite) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                )
            }
            IconButton(onClick = close, modifier = Modifier.testTag("machine-sheet-close")) { Icon(Icons.Outlined.Close, "关闭机器面板") }
        }
        HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).testTag("machine-sheet-details").padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Button(
                onClick = register,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("machine-sheet-register"),
                enabled = enabled && machine.state != "faulty",
                shape = RoundedCornerShape(14.dp),
            ) { Text("登记我的${if (machine.kind == "dryer") "烘干" else "洗衣"}") }
        }
    }
}
