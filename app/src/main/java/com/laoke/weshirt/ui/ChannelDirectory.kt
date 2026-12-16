package com.laoke.weshirt.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.laoke.weshirt.data.Channel
import com.laoke.weshirt.data.ChannelLoadState

@Composable
internal fun ChannelDirectory(channels: List<Channel>, building: String, accountKey: String,
                              mentioned: Set<String>, load: ChannelLoadState, onSelect: (Channel) -> Unit, retry: () -> Unit,
                              openMachineMention: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    val warningAccent = warningAccentColor()
    val warningContainer = warningContainerColor()
    val onWarningContainer = onWarningContainerColor()
    val sortedChannels = remember(channels, building) {
        channels.sortedBy { when (it.code) { "public" -> 0; building -> 1; else -> 2 } }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("channel-directory"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "directory-header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("选择频道", style = MaterialTheme.typography.headlineSmall)
                Text("公共频道和你的住宿楼优先显示", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        if (openMachineMention != null) item(key = "machine-mention-banner") {
            Surface(
                onClick = { haptics.tick(); openMachineMention() },
                shape = RoundedCornerShape(16.dp),
                color = warningContainer,
                border = BorderStroke(1.dp, warningAccent.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.AlternateEmail, null, Modifier.size(20.dp), tint = onWarningContainer)
                    Text("查看机器留言中的 @ 提醒", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = onWarningContainer)
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = onWarningContainer)
                }
            }
        }
        if (channels.isEmpty() || load is ChannelLoadState.Failed) item(key = "directory-status") {
            when (load) {
                ChannelLoadState.Loading -> Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = scheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth().testTag("channel-directory-loading"),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.Forum, null, Modifier.size(22.dp), tint = scheme.primary)
                        Text("正在加载频道…", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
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
                        Text("暂无可查看的频道", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
                is ChannelLoadState.Failed -> Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = scheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(20.dp), tint = scheme.onErrorContainer)
                            Text(load.message, style = MaterialTheme.typography.bodyMedium, color = scheme.onErrorContainer)
                        }
                        TextButton(onClick = { haptics.tick(); retry() }) { Text("重新获取频道") }
                    }
                }
            }
        }
        items(sortedChannels, key = { it.code }) { channel ->
            Card(
                onClick = { haptics.tick(); onSelect(channel) },
                modifier = Modifier.fillMaxWidth().animateItem().testTag("channel:${channel.code}"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val public = channel.code == "public"
                    Surface(Modifier.size(48.dp).testTag("channel-icon:${channel.code}"), shape = RoundedCornerShape(16.dp),
                        color = if (public) scheme.primaryContainer else scheme.tertiaryContainer) {
                        if (channel.avatar.isNotBlank()) AsyncImage(
                            ImageRequest.Builder(LocalContext.current).data(channel.avatar)
                                .memoryCacheKey("channel-avatar|$accountKey|${channel.avatar}").diskCachePolicy(CachePolicy.DISABLED).build(),
                            "${channel.name}头像", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Box(contentAlignment = Alignment.Center) {
                            Icon(if (public) Icons.Outlined.Forum else Icons.Outlined.Apartment, null, Modifier.size(24.dp),
                                tint = if (public) scheme.onPrimaryContainer else scheme.onTertiaryContainer)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(channel.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(channel.summary?.preview?.takeIf(String::isNotBlank) ?: "还没有消息", style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("channel-summary:${channel.code}"))
                        if (channel.code in mentioned) Surface(shape = RoundedCornerShape(8.dp), color = warningContainer) {
                            Text("有人 @ 你", Modifier.padding(horizontal = 7.dp, vertical = 2.dp), color = onWarningContainer, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (channel.unreadCount > 0) Badge(
                            Modifier.defaultMinSize(minWidth = 22.dp, minHeight = 20.dp)
                                .testTag("channel-unread:${channel.code}")
                                .semantics { contentDescription = "${channel.unreadCount} 条未读消息" },
                        ) {
                            Text(if (channel.unreadCount > 99) "99+" else channel.unreadCount.toString(), maxLines = 1)
                        }
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
