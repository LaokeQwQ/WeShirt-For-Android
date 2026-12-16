package com.laoke.weshirt.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.laoke.weshirt.AppViewModel
import com.laoke.weshirt.BuildConfig
import com.laoke.weshirt.R
import com.laoke.weshirt.data.*
import com.laoke.weshirt.platform.update.AppUpdateViewModel
import com.laoke.weshirt.ui.assistant.AssistantMcpSettings
import com.laoke.weshirt.ui.assistant.AssistantMemorySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream

@Composable internal fun SettingsScreen(
    state: AppState,
    vm: AppViewModel,
    login: () -> Unit,
    requestNotifications: () -> Unit,
    building: () -> Unit,
    backgroundSettings: () -> Unit = {},
    appUpdates: AppUpdateViewModel? = null,
    onInstallUpdate: () -> Unit = {},
) {
    var nick by remember(state.profile?.nick) { mutableStateOf(state.profile?.nick.orEmpty()) }; var avatarMenu by remember { mutableStateOf(false) }
    var logout by remember { mutableStateOf(false) }
    var admin by remember(state.endpoint, state.profile?.id) { mutableStateOf(false) }
    var favoriteSettings by remember(state.endpoint, state.profile?.id) { mutableStateOf(false) }
    var widgetsSettings by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    val owner = state.profile?.id?.let { state.endpoint + "|" + it }
    var expandedSections by rememberSaveable(owner, stateSaver = listSaver(save = { it }, restore = { it })) {
        mutableStateOf(listOf("account", "building", "update", "about"))
    }
    var avatarOwner by remember { mutableStateOf<String?>(null) }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if(uri != null && avatarOwner != null && avatarOwner == vm.state.value.let { s -> s.profile?.id?.let { s.endpoint + "|" + it } }) vm.mutate {
        val requestOwner = avatarOwner
        val data = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }; context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it,null,bounds) }
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "无法读取图片" }
            var sample = 1; while(bounds.outWidth/sample > 512 || bounds.outHeight/sample > 512) sample *= 2
            val raw = context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply { inSampleSize = sample }) } ?: error("无法读取图片")
            var square: Bitmap? = null
            var resized: Bitmap? = null
            try {
                val side = minOf(raw.width, raw.height)
                square = Bitmap.createBitmap(raw, (raw.width - side) / 2, (raw.height - side) / 2, side, side)
                resized = Bitmap.createScaledBitmap(square, 128, 128, true)
                val bytes = ByteArrayOutputStream().apply { resized.compress(Bitmap.CompressFormat.JPEG, 82, this) }.toByteArray()
                "data:image/jpeg;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            } finally {
                if (resized != null && resized !== square && resized !== raw) resized.recycle()
                if (square != null && square !== raw) square.recycle()
                raw.recycle()
            }
        }
        if(requestOwner != vm.state.value.let { s -> s.profile?.id?.let { s.endpoint + "|" + it } }) return@mutate
        vm.api.call("/api/user/profile","POST",JSONObject().put("avatarUrl",data))
    } }
    LazyColumn(Modifier.fillMaxSize().testTag("settings-sections"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item("account") { SettingsCard("资料与账号", "account", Icons.Outlined.AccountCircle, expandedSections, { expandedSections = it }) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(64.dp)) {
                    Surface(
                        Modifier.fillMaxSize().clip(CircleShape).clickable(enabled = state.profile != null) {
                            haptics.tick(); avatarMenu = true
                        },
                        color = scheme.secondaryContainer,
                    ) {
                        if (state.profile?.avatarUrl?.isNotBlank() == true) AsyncImage(
                            state.profile.avatarUrl,
                            "点击修改头像",
                            Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        ) else Icon(Icons.Outlined.PersonOutline, "头像", Modifier.padding(14.dp), tint = scheme.onSecondaryContainer)
                    }
                    if (state.profile != null) {
                        Surface(
                            Modifier.align(Alignment.BottomEnd).size(22.dp),
                            shape = CircleShape,
                            color = scheme.primaryContainer,
                            border = BorderStroke(1.5.dp, scheme.surfaceContainerLow),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(13.dp), tint = scheme.onPrimaryContainer)
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        if (!state.authReady) "正在恢复账号" else state.profile?.nick ?: "还未登录",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (!state.authReady) "正在确认本机登录状态" else if (state.profile != null) "钉钉账号已关联" else "登录后同步你的洗衣记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            if (!state.authReady) {
                Text(state.authError ?: "请稍候，恢复完成后会显示账号资料。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                if (!state.sessionRestoring) OutlinedButton(onClick = { haptics.tick(); vm.refresh() }, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("重试恢复账号") }
            }
            else if (state.profile == null) Button(onClick = { haptics.confirm(); login() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !state.busy) { Text("钉钉登录") }
            else {
                state.authError?.let {
                    Surface(shape = RoundedCornerShape(12.dp), color = scheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onErrorContainer)
                            TextButton(onClick = { haptics.tick(); vm.refresh() }) { Text("重试同步账号") }
                        }
                    }
                }
                OutlinedTextField(nick, { nick = it.take(16) }, label = { Text("昵称") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { haptics.confirm(); vm.nick(nick) },
                        enabled = !state.busy && nick.isNotBlank(),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("保存") }
                    OutlinedButton(
                        onClick = { haptics.tick(); vm.randomNick { nick = it } },
                        enabled = !state.busy,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("随机昵称") }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("钉钉账号 · ${state.profile.dingNick.ifBlank { "已关联" }}", style = MaterialTheme.typography.bodyMedium)
                        Text("手机号 · ${state.profile.mobile.ifBlank { "尚未获取" }}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
                OutlinedButton(
                    onClick = { haptics.reject(); logout = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    enabled = !state.busy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                    border = BorderStroke(1.dp, scheme.error.copy(alpha = 0.45f)),
                ) { Text("退出登录") }
            }
        } }
        item("building") { SettingsCard("宿舍楼", "building", Icons.Outlined.Apartment, expandedSections, { expandedSections = it }) {
            val profile = state.profile
            val currentBuilding = (profile?.building?.takeIf { it.isNotBlank() } ?: state.building)
            val buildingName = state.buildings.find { it.code == currentBuilding }?.name
            Text(buildingName ?: "请选择宿舍楼", style = MaterialTheme.typography.titleMedium)
            if (profile != null) {
                Text(
                    if (profile.changesLeft > 0) "还可自行修改 ${profile.changesLeft} 次，之后请联系管理员。"
                    else "自行修改次数已用完，换楼请联系管理员。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = { haptics.tick(); building() },
                enabled = state.authReady && !state.busy && (profile == null || profile.changesLeft > 0 || profile.building.isBlank()),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(Icons.Outlined.Apartment, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("选择宿舍楼")
            }
        } }
        item("notifications") { SettingsCard("通知", "notifications", Icons.Outlined.NotificationsNone, expandedSections, { expandedSections = it }) {
            ToggleableSwitchRow(
                checked = state.notificationsOn,
                onCheckedChange = { if (it) requestNotifications() else vm.toggleNotify(false) },
                label = "系统洗衣提醒",
                subtitle = "结束前提醒、排队与被 @ 提示",
            )
            if (state.profile == null) Text("可以先开启通知，登录后才会接收洗衣、排队和聊天提醒。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            ToggleableSwitchRow(
                checked = state.announcementsOn,
                onCheckedChange = { vm.toggleAnnouncements(it) },
                label = "开屏公告",
                subtitle = "接收所在楼栋和公共公告",
            )
            Text("优先使用 FCM，不可用时使用基础 U-Push。实际送达受网络和系统后台限制影响。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            OutlinedButton(onClick = { haptics.tick(); backgroundSettings() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("后台提醒与省电白名单")
            }
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
            Text("结束前提醒", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 3, 5, 10).forEach { minutes ->
                    FilterChip(
                        selected = state.profile?.notifyLeadMin == minutes,
                        onClick = { haptics.tick(); vm.mutate { vm.api.call("/api/user/notify", "POST", JSONObject().put("leadMin", minutes)) } },
                        enabled = state.profile != null && !state.busy,
                        label = { Text(if (minutes == 0) "结束时" else "${minutes}分") },
                    )
                }
            }
            FilledTonalButton(
                onClick = { haptics.confirm(); if (!state.notificationsOn) requestNotifications() else vm.testMobileNotification() },
                enabled = state.authReady && state.profile != null && !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("mobile-test-notification"),
            ) { Text("测试本机推送") }
            Text("仅测试当前手机的 FCM/U-Push；服务商接受请求不代表已送达。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        } }
        item("favorites") { SettingsCard("常用机器与洗衣时段", "favorites", Icons.Outlined.FavoriteBorder, expandedSections, { expandedSections = it }) {
            Text(if (state.favoriteRemindersOn) "洗衣空闲提醒已开启" else "洗衣空闲提醒已关闭", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            FilledTonalButton(
                onClick = { haptics.tick(); favoriteSettings = true },
                enabled = state.authReady && state.profile != null && !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("管理机器与提醒时段") }
        } }
        item("widgets") { SettingsCard("桌面小组件", "widgets", Icons.Outlined.Widgets, expandedSections, { expandedSections = it }) {
            Text("选择 2×1、2×2 或 4×2 卡片，在桌面查看洗衣任务。", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            FilledTonalButton(
                onClick = { haptics.tick(); widgetsSettings = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings-widgets-management"),
            ) { Text("管理与添加小组件") }
        } }
        item("performance") { SettingsCard("显示与性能", "performance", Icons.Outlined.Tune, expandedSections, { expandedSections = it }) {
            Text("外观", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色").forEach { (key, label) ->
                    FilterChip(state.appearance == key, { haptics.tick(); vm.preference("appearance", key) }, label = { Text(label) })
                }
            }
            Text("配色", style = MaterialTheme.typography.labelLarge)
            PalettePicker(state.appearance, state.palette) { vm.preference("palette", it) }
            Text("3D 画质与帧率", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("AUTO" to "自动", "HIGH" to "清晰", "SMOOTH" to "流畅", "BATTERY" to "省电").forEach { (key, label) ->
                    FilterChip(state.quality == key, { haptics.tick(); vm.preference("quality", key) }, label = { Text(label) })
                }
            }
            Text("自动模式保持清晰，持续掉帧或温度较高时才调整；回到后台停止渲染。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        } }
        item("privacy") { SettingsCard("隐私", "privacy", Icons.Outlined.Shield, expandedSections, { expandedSections = it }) {
            ToggleableSwitchRow(
                checked = state.telemetryOn,
                onCheckedChange = vm::telemetry,
                label = "匿名性能数据",
                subtitle = "不包含聊天、备注、手机号与账号标识",
            )
        } }
        if (state.authReady && state.profile != null &&
            state.access.optJSONObject("permissions")?.optJSONObject("assistant")?.optBoolean("view", true) != false) {
            item("assistant") { SettingsCard("AI 助手", "assistant", Icons.Outlined.AutoAwesome, expandedSections, { expandedSections = it }) {
                FilledTonalButton(onClick = { haptics.tick(); vm.tab(4) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("打开洗衣助手")
                }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                SettingsDisclosure("个人记忆", "assistant-memory", expandedSections, { expandedSections = it }) {
                    AssistantMemorySettings(state, vm)
                }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                SettingsDisclosure("连接个人只读 MCP", "assistant-mcp", expandedSections, { expandedSections = it }) {
                    AssistantMcpSettings(state, vm)
                }
            } }
        }
        if (state.access.optBoolean("adminVisible")) item("admin") { SettingsCard("管理", "admin", Icons.Outlined.AdminPanelSettings, expandedSections, { expandedSections = it }) {
            FilledTonalButton(onClick = { haptics.tick(); admin = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("管理员后台")
            }
        } }
        if (appUpdates?.enabled == true) item("update") { SettingsCard("应用更新", "update", Icons.Outlined.SystemUpdate, expandedSections, { expandedSections = it }) { AppUpdatePanel(appUpdates, onInstallUpdate) } }
        item("about") { SettingsCard("关于 WeShirt", "about", Icons.Outlined.Info, expandedSections, { expandedSections = it }) {
            Text("WeShirt v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
            Text("本程序的初衷只是为了方便作者自己洗衣服。若有帮到您，您的认可是对我最大的鼓励。如果可以的话，可以请我喝杯咖啡嘛。")
            Text("至今耗费20亿Token和数天用于开发调试，部署于腾讯云CloudBase，这些都是不小的费用。", style = MaterialTheme.typography.bodySmall)
            Text("基于海乐生活公开数据提供服务。设备实际情况请以现场为准。", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/LaokeQwQ/WeShirt-For-Android"))) }) { Icon(painterResource(R.drawable.ic_github), null); Spacer(Modifier.width(8.dp)); Text("源代码仓库") }
            Image(painterResource(R.drawable.donation_wechat), "微信捐赠二维码", Modifier.fillMaxWidth().heightIn(max = 340.dp))
            Text("Made with 💗 by Laoke", style = MaterialTheme.typography.labelMedium)
        } }
    }
    if (admin && state.access.optBoolean("adminVisible")) com.laoke.weshirt.ui.admin.NativeAdminScreen(state, vm) { admin = false }
    if (favoriteSettings && state.profile != null) FavoritePreferencesDialog(state, vm) { favoriteSettings = false }
    if (widgetsSettings) WidgetsSettingsScreen { widgetsSettings = false }
    if (avatarMenu) AlertDialog(
        onDismissRequest = { avatarMenu = false },
        title = { Text("头像") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsDialogOption("用钉钉头像", Icons.Outlined.AccountCircle) {
                    haptics.confirm(); vm.mutate { vm.api.call("/api/user/dingtalk-avatar") }; avatarMenu = false
                }
                SettingsDialogOption("移除头像，使用昵称首字", Icons.Outlined.PersonOff) {
                    haptics.tick(); vm.mutate { vm.api.call("/api/user/profile", "POST", JSONObject().put("avatarUrl", "")) }; avatarMenu = false
                }
                SettingsDialogOption("自定义头像", Icons.Outlined.PhotoLibrary) {
                    haptics.tick(); avatarOwner = owner; avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)); avatarMenu = false
                }
            }
        },
        confirmButton = { TextButton(onClick = { avatarMenu = false }) { Text("取消") } },
    )
    if (logout) AlertDialog(
        onDismissRequest = { logout = false },
        icon = { Icon(Icons.AutoMirrored.Outlined.Logout, null, tint = scheme.error) },
        title = { Text("退出当前账号？") },
        text = { Text("会清理本机账号数据和洗衣通知。") },
        confirmButton = {
            TextButton(
                onClick = { haptics.confirm(); vm.logout(); logout = false },
                colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
            ) { Text("退出登录") }
        },
        dismissButton = { TextButton(onClick = { logout = false }) { Text("取消") } },
    )
}

@Composable
private fun SettingsDialogOption(label: String, icon: ImageVector, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable internal fun PalettePicker(appearance: String, selected: String, select: (String) -> Unit) {
    val context = LocalContext.current
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val haptics = rememberUiHaptics()
    val palette = normalizePalette(selected)
    var expanded by rememberSaveable { mutableStateOf(false) }
    val labels = remember { linkedMapOf("blue" to "蓝色", "green" to "绿色", "purple" to "紫色", "dynamic" to "系统配色") }
    val schemes = remember(context, appearance, systemDark) {
        labels.keys.associateWith { resolveWeShirtColorScheme(context, appearance, it, systemDark) }
    }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { haptics.tick(); expanded = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("palette-dropdown"),
        ) {
            PaletteSwatch(schemes.getValue(palette).primary)
            Spacer(Modifier.width(10.dp))
            Text(labels.getValue(palette), Modifier.weight(1f))
            ExpandChevron(expanded = expanded)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            labels.forEach { (key, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        haptics.tick()
                        expanded = false
                        select(key)
                    },
                    leadingIcon = { PaletteSwatch(schemes.getValue(key).primary) },
                    trailingIcon = if (palette == key) ({ Icon(Icons.Outlined.Check, "当前配色", Modifier.size(16.dp)) }) else null,
                )
            }
        }
    }
}

@Composable private fun PaletteSwatch(color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.size(19.dp).background(color, CircleShape)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
}

@Composable private fun SettingsCard(
    title: String,
    id: String,
    icon: ImageVector,
    expandedSections: List<String>,
    onExpand: (List<String>) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        SettingsDisclosure(title, id, expandedSections, onExpand, padding = 16.dp, icon = icon, content = content)
    }
}

@Composable private fun SettingsDisclosure(
    title: String,
    id: String,
    expandedSections: List<String>,
    onExpand: (List<String>) -> Unit,
    padding: androidx.compose.ui.unit.Dp = 0.dp,
    icon: ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val expanded = id in expandedSections
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("settings-section:$id")
                .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
                .clickable {
                    haptics.tick()
                    onExpand(if (expanded) expandedSections - id else expandedSections + id)
                }
                .padding(horizontal = padding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = scheme.primary)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = scheme.primary)
            ExpandChevron(expanded = expanded, tint = scheme.onSurfaceVariant)
        }
        AnimatedSectionVisibility(expanded) {
            Column(
                Modifier.fillMaxWidth().padding(start = padding, end = padding, bottom = padding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}
