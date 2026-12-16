@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.laoke.weshirt.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.laoke.weshirt.AppViewModel
import com.laoke.weshirt.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@Composable fun ChannelScreen(state: AppState, vm: AppViewModel, login: () -> Unit) {
    var directory by remember(state.endpoint, state.profile?.id) { mutableStateOf(state.discussionMachine.isBlank()) }
    LaunchedEffect(state.endpoint, state.profile?.id, state.authReady, directory) { if (state.profile != null && state.authReady && directory) vm.refreshChannels() }
    LaunchedEffect(state.discussionMachine) { if (state.discussionMachine.isNotBlank()) directory = false }
    var connected by remember(state.channel, state.discussionMachine) { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(state.endpoint, state.profile?.id, state.authReady, state.channel, state.discussionMachine, directory, owner) {
        if (state.profile != null && state.authReady && !directory) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            vm.ensureConversationLoaded()
            coroutineScope {
                launch {
                    channelHttpFallback(current = {
                        val current = vm.state.value
                        current.tab == 2 && current.channel == state.channel && current.discussionMachine == state.discussionMachine &&
                            current.endpoint == state.endpoint && current.profile?.id == state.profile.id
                    }, connected = { connected }, refresh = { vm.refreshMessages() })
                }
                if (state.discussionMachine.isBlank())
                    ChannelRealtime(vm.api).run(state.channel, { vm.refreshMessages() }, { connected = it; vm.channelConnection(it) })
            }
        }
    }
    DisposableEffect(Unit) { onDispose { vm.channelConnection(false) } }
    fun openDirectory() {
        directory = true
        vm.channelConnection(false)
    }
    if (state.profile == null) {
        if (state.sessionRestoring) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("正在恢复账号…") }
        else EmptyPanel("和楼里的朋友聊聊", "登录后可查看公共频道和自己的住宿楼频道。", Icons.Outlined.ChatBubbleOutline, "钉钉登录", login)
        return
    }
    if (directory) {
        val unreadNotices = state.messageNotices.filter { it.str("readAt").isBlank() }
        val machineMention = unreadNotices.firstNotNullOfOrNull { notice ->
            val channel = notice.str("channel")
            val machine = machineNoticeId(notice)
            if (machine.isNotBlank() && channel != "public" && channel.matches(Regex("[A-Za-z0-9_-]{1,40}"))) channel to machine else null
        }
        ChannelDirectory(state.channels, state.profile.building, "${state.endpoint}|${state.profile.id}",
            unreadNotices.filter { machineNoticeId(it).isBlank() }.map { it.str("channel") }.toSet(),
            load = if (!state.authReady && state.authError != null) ChannelLoadState.Failed(state.authError) else state.channelLoad,
            onSelect = { vm.channel(it.code); directory = false },
            retry = { if (state.authReady) vm.refreshChannels() else vm.refresh() },
            openMachineMention = machineMention?.let { (channel, machine) -> { vm.channel(channel, machine); directory = false } })
        return
    }
    val scope = ChatScope(state.endpoint, state.profile?.id, state.channel, state.discussionMachine)
    val messageList = key(scope) { rememberLazyListState() }
    val currentMessages by rememberUpdatedState(state.messages)
    val acknowledged = remember(scope) { mutableSetOf<String>() }
    val draft = remember(scope) { Any() }
    val currentDraft by rememberUpdatedState(draft)
    var input by remember(scope) { mutableStateOf("") }; var reply by remember(scope) { mutableStateOf<Message?>(null) }
    var mentions by remember(scope) { mutableStateOf(setOf<String>()) }; var all by remember(scope) { mutableStateOf(false) }
    var menu by remember(scope) { mutableStateOf<Message?>(null) }; var media by remember(scope) { mutableStateOf<Message?>(null) }
    var pendingDelete by remember(scope) { mutableStateOf<Message?>(null) }
    var attached by remember(scope) { mutableStateOf<String?>(null) }
    var announcement by remember(scope) { mutableStateOf(false) }
    var channelAvatar by remember(scope) { mutableStateOf(false) }
    var attachmentModal by remember(scope) { mutableStateOf(false) }
    var avatarModal by remember(scope) { mutableStateOf(false) }
    BackHandler {
        when {
            channelAvatar -> channelAvatar = false
            state.discussionMachine.isNotBlank() -> vm.channel(state.channel)
            else -> openDirectory()
        }
    }
    val windowInfo = androidx.compose.ui.platform.LocalWindowInfo.current
    val minimumVisiblePixels = with(androidx.compose.ui.platform.LocalDensity.current) { 120.dp.roundToPx() }
    LaunchedEffect(scope, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                if (!windowInfo.isWindowFocused || menu != null || media != null || pendingDelete != null || attachmentModal || avatarModal) emptyList()
                else {
                    val layout = messageList.layoutInfo
                    visibleIncomingMessageIds(currentMessages, layout.visibleItemsInfo.filter {
                        isMessageVisible(it.offset, it.size, layout.viewportStartOffset, layout.viewportEndOffset, minimumVisiblePixels)
                    }.map { it.key })
                }
            }
                .distinctUntilChanged().collectLatest { visible ->
                    // Do not acknowledge while a fling is exposing an item for a single frame.
                    delay(350)
                    val pending = visible.filterNot { it in acknowledged }
                    if (pending.isNotEmpty() && scope.matches(vm.state.value) && vm.state.value.tab == 2) {
                        var attempts = 0
                        while (attempts++ < 3 && scope.matches(vm.state.value) && vm.state.value.tab == 2) {
                            if (vm.readVisibleMessages(scope.channel, pending, scope.machineId)) { acknowledged.addAll(pending); break }
                            delay(1_500)
                        }
                    }
                }
        }
    }
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    val warningAccent = warningAccentColor()
    val warningContainer = warningContainerColor()
    val onWarningContainer = onWarningContainerColor()
    val hasUnreadNotice = state.messageNotices.any { it.str("channel") == state.channel && it.str("readAt").isBlank() && machineNoticeId(it) == scope.machineId }
    Column(Modifier.fillMaxSize()) {
        Surface(color = scheme.surface) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(
                        onClick = { haptics.tick(); openDirectory() },
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("所有频道", maxLines = 1)
                    }
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(7.dp).background(if (connected) scheme.primary else scheme.outline, CircleShape))
                        Text(
                            if (connected) "实时连接" else "定期同步",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (connected) scheme.primary else scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state.channels.find { it.code == state.channel }?.canManageAvatar == true) {
                        TextButton(
                            onClick = { haptics.tick(); channelAvatar = !channelAvatar },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("频道头像", maxLines = 1) }
                    }
                }
                AnimatedSectionVisibility(channelAvatar) {
                    Surface(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NativeAttachmentActions(!state.busy, "avatar|${scope.endpoint}|${scope.profileId}|${scope.channel}", onMedia = { uri, cleanup ->
                                vm.mutate("频道头像已更新", wait = true) { try {
                                    if (!scope.matches(vm.state.value)) throw CancellationException("Chat changed")
                                    val image = withContext(Dispatchers.IO) { compressPhoto(context, uri, 64 * 1024, 256) }
                                    if (!scope.matches(vm.state.value)) throw CancellationException("Chat changed")
                                    vm.api.upload("/api/messages/channels/${vm.api.encoded(scope.channel)}/avatar", image, "image/jpeg")
                                    channelAvatar = false
                                } finally { cleanup() } }
                            }, onError = vm::message, imagesOnly = true, onModalVisibility = { avatarModal = it })
                            Text("选择或拍摄频道头像", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.channels, key = { it.code }) { channel ->
                        FilterChip(
                            selected = channel.code == state.channel,
                            onClick = { haptics.tick(); vm.channel(channel.code) },
                            label = { Text(channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
                AnimatedSectionVisibility(state.discussionMachine.isNotBlank()) {
                    Surface(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = scheme.secondaryContainer,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.LocalLaundryService, null, Modifier.size(18.dp), tint = scheme.onSecondaryContainer)
                            Text(
                                "${state.machines.find { it.id == state.discussionMachine }?.name ?: "当前机器"} · 留言板",
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSecondaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = { haptics.tick(); vm.channel(state.channel) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("返回楼栋频道") }
                        }
                    }
                }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("channel-message-list"), state = messageList, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp), reverseLayout = true) {
            val messageLoad = if (!state.authReady && state.authError != null) ChannelLoadState.Failed(state.authError) else state.messageLoad
            if (state.messages.isEmpty() || messageLoad is ChannelLoadState.Failed) item(key = "channel-message-status") {
                when (messageLoad) {
                    ChannelLoadState.Loading -> Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth().testTag("channel-messages-loading"),
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.Forum, null, Modifier.size(20.dp), tint = scheme.primary)
                            Text("正在加载消息…", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        }
                    }
                    ChannelLoadState.Loaded -> Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Forum, null, Modifier.size(28.dp), tint = scheme.onSurfaceVariant)
                            Text(
                                if (state.discussionMachine.isBlank()) "还没有消息，来打个招呼吧。" else "这台机器还没有留言。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    is ChannelLoadState.Failed -> Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = scheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(messageLoad.message, style = MaterialTheme.typography.bodyMedium, color = scheme.onErrorContainer)
                            TextButton(onClick = { haptics.tick(); if (state.authReady) vm.refreshMessages() else vm.refresh() }) { Text("重新加载消息") }
                        }
                    }
                }
            }
            items(state.messages, key = { it.id }) { message ->
                Row(Modifier.fillMaxWidth().testTag("channel-message:${message.id}"), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        Modifier.size(40.dp).clip(CircleShape).combinedClickable(
                            onClick = {},
                            onLongClick = {
                                if (!state.busy && message.mentionRef.isNotBlank()) {
                                    haptics.longPress()
                                    mentions = mentions + message.mentionRef
                                    input = (input + "@${message.nick} ").take(200)
                                }
                            },
                        ),
                        shape = CircleShape,
                        color = scheme.secondaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (message.avatar.isNotBlank()) AsyncImage(
                                ImageRequest.Builder(context).data(message.avatar)
                                    .memoryCacheKey("avatar|${scope.endpoint}|${scope.profileId}|${message.avatar}")
                                    .diskCachePolicy(coil3.request.CachePolicy.DISABLED).build(),
                                "${message.nick}的头像",
                                Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            ) else Text(message.nick.take(1), style = MaterialTheme.typography.labelLarge, color = scheme.onSecondaryContainer)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                            Text(message.nick, style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                            if (message.building.isNotBlank()) Text(message.building, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                            if (message.role.isNotBlank() && message.role != "用户") Surface(shape = RoundedCornerShape(6.dp), color = scheme.secondaryContainer) {
                                Text(message.role, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = scheme.onSecondaryContainer)
                            }
                        }
                        val bubbleShape = RoundedCornerShape(
                            topStart = if (message.mine) 18.dp else 6.dp,
                            topEnd = if (message.mine) 6.dp else 18.dp,
                            bottomStart = 18.dp,
                            bottomEnd = 18.dp,
                        )
                        Surface(
                            Modifier.clip(bubbleShape).combinedClickable(
                                onClick = { if (message.mediaId.isNotBlank()) { haptics.tick(); media = message } },
                                onLongClick = { haptics.longPress(); menu = message },
                            ),
                            shape = bubbleShape,
                            color = if (message.mine) scheme.primaryContainer else scheme.surfaceContainerHigh,
                            contentColor = if (message.mine) scheme.onPrimaryContainer else scheme.onSurface,
                            border = if (message.mine) null else BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (message.pinned || message.announcement || message.mentioned) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (message.pinned) Surface(shape = RoundedCornerShape(6.dp), color = scheme.surface.copy(alpha = 0.72f)) {
                                            Text("置顶", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = scheme.primary, style = MaterialTheme.typography.labelSmall)
                                        }
                                        if (message.announcement) Surface(shape = RoundedCornerShape(6.dp), color = scheme.surface.copy(alpha = 0.72f)) {
                                            Text("频道公告", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = scheme.primary, style = MaterialTheme.typography.labelSmall)
                                        }
                                        if (message.mentioned) Surface(shape = RoundedCornerShape(6.dp), color = warningContainer) {
                                            Text("有人 @ 你", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = onWarningContainer, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                if (message.reply.isNotBlank()) {
                                    Surface(shape = RoundedCornerShape(10.dp), color = scheme.surface.copy(alpha = 0.55f)) {
                                        Row(Modifier.height(IntrinsicSize.Min).padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(Modifier.width(3.dp).fillMaxHeight().background(scheme.primary, RoundedCornerShape(2.dp)))
                                            Text(message.reply, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                                if (message.text.isNotBlank()) Text(message.text, style = MaterialTheme.typography.bodyMedium)
                                if (message.mediaId.isNotBlank()) {
                                    if (message.mediaKind == "image") {
                                        val visible by remember(messageList, message.id) { derivedStateOf { messageList.layoutInfo.visibleItemsInfo.any { it.key == message.id } } }
                                        PrivateMessageImage(message.id, message.mediaId, scope.endpoint, scope.profileId.orEmpty(), vm.api, visible,
                                            current = { scope.matches(vm.state.value) }, open = { media = message })
                                    } else Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = scheme.surfaceContainer,
                                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                                    ) {
                                        Row(
                                            Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(Icons.Outlined.PlayCircleOutline, null, tint = scheme.primary)
                                            Text("播放视频", style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (state.messagesHasMore) item(key = "channel-load-more") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(onClick = { haptics.tick(); vm.moreMessages() }, enabled = !state.busy) { Text("加载更早的消息") }
                }
            }
        }
        AnimatedVisibility(visible = hasUnreadNotice, enter = UiMotion.bannerEnter(), exit = UiMotion.bannerExit()) {
            Surface(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(14.dp),
                color = warningContainer,
                border = BorderStroke(1.dp, warningAccent.copy(alpha = 0.28f)),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.AlternateEmail, null, Modifier.size(18.dp), tint = onWarningContainer)
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { haptics.tick(); vm.readChannelNotices() },
                        enabled = !state.busy,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("有人 @ 你 · 标为已读", color = onWarningContainer) }
                }
            }
        }
        if (scope.machineId.isBlank() && state.channels.find { it.code == state.channel }?.canAnnounce == true) {
            ToggleableCheckRow(
                checked = announcement,
                onCheckedChange = { announcement = it },
                label = "作为频道公告发送",
                enabled = !state.busy,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        AnimatedVisibility(visible = reply != null, enter = UiMotion.bannerEnter(), exit = UiMotion.bannerExit()) {
            val activeReply = reply
            if (activeReply != null) Surface(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
                shape = RoundedCornerShape(14.dp),
                color = scheme.surfaceContainerLow,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Reply, null, Modifier.size(16.dp), tint = scheme.primary)
                    Text(
                        "回复 ${activeReply.nick}：${activeReply.text.take(36)}",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = { haptics.tick(); reply = null }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, "取消回复", Modifier.size(18.dp))
                    }
                }
            }
        }
        AnimatedVisibility(visible = attached != null, enter = UiMotion.bannerEnter(), exit = UiMotion.bannerExit()) {
            Surface(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
                shape = RoundedCornerShape(14.dp),
                color = scheme.secondaryContainer,
            ) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.AttachFile, null, Modifier.size(16.dp), tint = scheme.onSecondaryContainer)
                    Text("已添加附件", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = scheme.onSecondaryContainer)
                    IconButton(onClick = { haptics.tick(); attached = null }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, "移除附件", Modifier.size(18.dp), tint = scheme.onSecondaryContainer)
                    }
                }
            }
        }
        NativeAttachmentActions(!state.busy, "${scope.endpoint}|${scope.profileId}|${scope.channel}|${scope.machineId}", onMedia = { uri, cleanup ->
                    val target = scope
                    val sentDraft = draft
                    vm.mutate(null, wait = true) {
                        try {
                            if (!target.matches(vm.state.value) || sentDraft !== currentDraft) throw CancellationException("Chat changed")
                            val pair = withContext(Dispatchers.IO) { prepareMedia(context, uri) }
                            if (!target.matches(vm.state.value) || sentDraft !== currentDraft) throw CancellationException("Chat changed")
                            val result = vm.api.upload("/api/messages/media?channel=${vm.api.encoded(target.channel)}", pair.first, pair.second)
                            if (target.matches(vm.state.value) && sentDraft === currentDraft) {
                                attached = result.optJSONObject("media")?.str("id")?.takeIf { it.isNotBlank() }
                                    ?: throw ApiException(502, "missing_media_id", "client_" + UUID.randomUUID().toString().replace("-", ""), "附件上传结果异常")
                                vm.message("附件已准备好，点击发送发布")
                            }
                        } finally { cleanup() }
                    }
                }, onError = vm::message, onModalVisibility = { attachmentModal = it }, content = { actions ->
            BackHandler(enabled = actions.expanded, onBack = actions.close)
            val toggleRotation by animateFloatAsState(
                targetValue = if (actions.expanded) 45f else 0f,
                animationSpec = tween(UiMotion.FastMs),
                label = "attachment-toggle-rotation",
            )
            val canSend = !state.busy && (input.isNotBlank() || attached != null)
            Column(Modifier.fillMaxWidth().imePadding()) {
                Surface(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(28.dp),
                    color = scheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
                ) {
                    Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { haptics.tick(); actions.toggle() },
                            enabled = actions.enabled,
                            modifier = Modifier.size(48.dp).testTag("channel-attachments-toggle"),
                        ) {
                            Icon(Icons.Outlined.Add, "添加图片、视频或拍摄", Modifier.rotate(toggleRotation))
                        }
                        TextField(
                            input,
                            { input = it.take(200) },
                            enabled = !state.busy,
                            placeholder = { Text("聊点什么 · 长按头像 @", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.weight(1f),
                            maxLines = 4,
                            shape = RoundedCornerShape(24.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                            ),
                        )
                        if (input.length >= 160) {
                            Text(
                                "${input.length}/200",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (input.length >= 195) scheme.error else scheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        }
                        IconButton(onClick = {
                            haptics.confirm()
                            val text = input; val ref = reply?.id; val refs = mentions.toList(); val mentionAll = all; val mediaId = attached; val asAnnouncement = announcement
                            val sentDraft = draft
                            vm.mutate(null) {
                                if (!scope.matches(vm.state.value) || sentDraft !== currentDraft) throw CancellationException("Chat changed")
                                vm.api.call("/api/messages", "POST", JSONObject().put("channel", scope.channel).put("text", text).put("replyTo", ref).put("mentions", org.json.JSONArray(refs)).put("mentionAll", mentionAll).put("mediaId", mediaId).put("type", if (asAnnouncement) "announcement" else "message").also { if (scope.machineId.isNotBlank()) it.put("machineId", scope.machineId) })
                                if (scope.matches(vm.state.value)) vm.refreshMessages()
                                // Keep the draft after a failed request or if another conversation replaced it.
                                if (scope.matches(vm.state.value) && sentDraft === currentDraft && input == text && reply?.id == ref &&
                                    mentions == refs.toSet() && all == mentionAll && attached == mediaId && announcement == asAnnouncement) {
                                    input = ""; reply = null; mentions = emptySet(); all = false; attached = null
                                }
                            }
                        }, enabled = canSend, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.AutoMirrored.Outlined.Send,
                                "发送",
                                tint = if (canSend) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.38f),
                            )
                        }
                    }
                }
                AnimatedSectionVisibility(actions.expanded) { AttachmentComposerPanel(actions) }
            }
        })
    }
    menu?.let { message ->
        AlertDialog(
            onDismissRequest = { menu = null },
            title = { Text("消息操作") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ChannelMenuRow("回复", Icons.AutoMirrored.Outlined.Reply, enabled = !state.busy) {
                        haptics.tick(); reply = message; menu = null
                    }
                    ChannelMenuRow("举报", Icons.Outlined.Flag, enabled = !state.busy) {
                        haptics.confirm()
                        vm.mutate("举报已提交管理员") {
                            if (!scope.matches(vm.state.value)) throw CancellationException("Chat changed")
                            vm.api.call("/api/messages/${vm.api.encoded(message.id)}/report", "POST", JSONObject().put("reason", "other").put("detail", "用户通过原生客户端举报"))
                        }
                        menu = null
                    }
                    if (scope.machineId.isBlank() && state.channels.find { it.code == state.channel }?.mentionAll == true) {
                        ChannelMenuRow("@ 全体成员", Icons.Outlined.Campaign, enabled = !state.busy) {
                            haptics.tick(); all = true; input = (input + "@全体成员 ").take(200); menu = null
                        }
                    }
                    if (message.canPin) {
                        ChannelMenuRow(if (message.pinned) "取消置顶" else "置顶消息", Icons.Outlined.PushPin, enabled = !state.busy) {
                            haptics.confirm()
                            vm.mutate { if (!scope.matches(vm.state.value)) throw CancellationException("Chat changed"); vm.api.call("/api/messages/${vm.api.encoded(message.id)}/pin", "POST", JSONObject().put("pinned", !message.pinned)); if (scope.matches(vm.state.value)) vm.refreshMessages() }
                            menu = null
                        }
                    }
                    if (message.canDelete) {
                        ChannelMenuRow("删除消息", Icons.Outlined.DeleteOutline, enabled = !state.busy, destructive = true) {
                            haptics.reject(); menu = null; pendingDelete = message
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { menu = null }) { Text("取消") } },
        )
    }
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            icon = { Icon(Icons.Outlined.DeleteOutline, null, tint = scheme.error) },
            title = { Text("删除这条消息？") },
            text = { Text("删除后将无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.confirm()
                        pendingDelete = null
                        vm.mutate {
                            if (!scope.matches(vm.state.value)) throw CancellationException("Chat changed")
                            vm.api.call("/api/messages/${vm.api.encoded(target.id)}", "DELETE")
                            if (scope.matches(vm.state.value)) vm.refreshMessages()
                        }
                    },
                    enabled = !state.busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                ) { Text("确认删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }
    media?.let { message -> key(scope.endpoint, scope.profileId, message.mediaId) { MediaDialog(message, scope, vm) { media = null } } }
}

@Composable
private fun ChannelMenuRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private data class ChatScope(val endpoint: String, val profileId: String?, val channel: String, val machineId: String = "") {
    fun matches(state: AppState) = profileId != null && endpoint == state.endpoint && profileId == state.profile?.id && channel == state.channel && machineId == state.discussionMachine
}

private fun machineNoticeId(notice: JSONObject): String {
    val id = notice.str("machineId").ifBlank {
        val fragment = Uri.parse(notice.str("url")).fragment.orEmpty()
        Uri.parse("https://example.invalid/" + fragment.trimStart('/')).getQueryParameter("machine").orEmpty()
    }
    return id.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,100}")) }.orEmpty()
}
internal fun prepareMedia(context: android.content.Context, uri: Uri): Pair<ByteArray, String> {
    try { return decodeMedia(context, uri) }
    catch(problem: Exception) {
        if(problem is CancellationException || problem is ApiException) throw problem
        val allowed = setOf("无法读取图片", "图片过大，请裁剪后重试", "请使用 JPG/PNG 图片或 MP4/MOV 视频", "无法读取视频时长", "视频最长30秒", "无法读取视频", "视频最大4MB，请压缩后重试")
        val message = problem.message?.takeIf { it in allowed } ?: "无法读取这个附件，请重新选择"
        throw ApiException(422, "invalid_media", "client_" + UUID.randomUUID().toString().replace("-", ""), message)
    }
}
private fun decodeMedia(context: android.content.Context, uri: Uri): Pair<ByteArray, String> {
    val mime = context.contentResolver.getType(uri).orEmpty()
    if(mime.startsWith("image/")) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
        require(options.outWidth > 0 && options.outHeight > 0) { "无法读取图片" }
        var sample = 1; while(options.outWidth / sample > 1600 || options.outHeight / sample > 1600) sample *= 2
        var bitmap = context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: error("无法读取图片")
        val orientation = runCatching { context.contentResolver.openInputStream(uri).use { android.media.ExifInterface(requireNotNull(it)).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)
        val matrix = android.graphics.Matrix().apply { when (orientation) {
            2 -> setScale(-1f, 1f); 3 -> setRotate(180f); 4 -> setScale(1f, -1f)
            5 -> { setRotate(90f); postScale(-1f, 1f) }; 6 -> setRotate(90f)
            7 -> { setRotate(270f); postScale(-1f, 1f) }; 8 -> setRotate(270f)
        } }
        if (orientation in 2..8) { val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true); if (oriented !== bitmap) bitmap.recycle(); bitmap = oriented }
        val output = ByteArrayOutputStream(); var quality = 85
        do { output.reset(); bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output); quality -= 10 } while(output.size() > 490_000 && quality > 20)
        bitmap.recycle(); require(output.size() <= 500_000) { "图片过大，请裁剪后重试" }; return output.toByteArray() to "image/jpeg"
    }
    require(mime in listOf("video/mp4", "video/quicktime")) { "请使用 JPG/PNG 图片或 MP4/MOV 视频" }
    MediaMetadataRetriever().use { r -> r.setDataSource(context, uri); val duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: error("无法读取视频时长"); require(duration in 1..30_000) { "视频最长30秒" } }
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (output.size() <= ApiClient.MAX_UPLOAD_BYTES) {
            val count = input.read(buffer, 0, minOf(buffer.size, ApiClient.MAX_UPLOAD_BYTES + 1 - output.size()))
            if(count < 0) break
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    } ?: error("无法读取视频")
    require(bytes.size <= ApiClient.MAX_UPLOAD_BYTES) { "视频最大4MB，请压缩后重试" }; return bytes to mime
}
@Composable private fun MediaDialog(message: Message, scope: ChatScope, vm: AppViewModel, close: () -> Unit) {
    var file by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var player by remember { mutableStateOf<VideoView?>(null) }
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val failure = remember { "媒体暂时无法显示\n状态码 502 · 事件 client_" + UUID.randomUUID().toString().replace("-", "") }
    LaunchedEffect(message.mediaId, scope) {
        try {
            if (!scope.matches(vm.state.value)) throw CancellationException("Chat changed")
            val downloaded = vm.api.downloadMedia(message.mediaId, if(message.mediaKind == "video") 8L * 1024 * 1024 else 4L * 1024 * 1024)
            if (!scope.matches(vm.state.value)) { downloaded.delete(); throw CancellationException("Chat changed") }
            file = downloaded
        } catch (cancel: CancellationException) { throw cancel }
        catch (problem: Exception) { error = if(problem is ApiException) problem.message else failure }
    }
    DisposableEffect(owner, player) {
        val video = player
        val observer = LifecycleEventObserver { _, event ->
            if(event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) video?.pause()
            if(event == Lifecycle.Event.ON_DESTROY) video?.stopPlayback()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); video?.stopPlayback() }
    }
    DisposableEffect(file) {
        val downloaded = file
        onDispose { downloaded?.delete() }
    }
    AlertDialog(onDismissRequest = close, title = { Text(if (message.mediaKind == "video") "频道视频" else "频道图片") }, text = {
        val local = file
        val scheme = MaterialTheme.colorScheme
        if (error != null) Surface(shape = RoundedCornerShape(14.dp), color = scheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
            Text(error!!, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onErrorContainer)
        }
        else if (local == null) Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                Text("正在加载媒体…", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        else if (message.mediaKind == "video") key(local.absolutePath) {
            AndroidView(factory = { c -> VideoView(c).apply {
                player = this
                // Playback receives a private local file, never an authenticated network URL.
                setVideoURI(Uri.fromFile(local))
                setMediaController(MediaController(c).also { it.setAnchorView(this) })
                setOnPreparedListener { if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start() }
                setOnErrorListener { _, _, _ -> error = failure; true }
            } }, modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(14.dp)), onRelease = { released ->
                released.stopPlayback()
                if (player === released) player = null
            })
        } else {
            val request = remember(local, scope.endpoint, scope.profileId, message.mediaId) {
                ImageRequest.Builder(context).data(local)
                    .memoryCacheKey("media|${scope.endpoint}|${scope.profileId}|${message.mediaId}")
                    .diskCachePolicy(coil3.request.CachePolicy.DISABLED).build()
            }
            AsyncImage(request, "频道图片", Modifier.fillMaxWidth().heightIn(max = 400.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Fit, onError = { error = failure })
        }
    }, confirmButton = { TextButton(onClick = close) { Text("关闭") } })
}
