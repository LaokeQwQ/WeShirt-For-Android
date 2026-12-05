@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.laoke.weshirt.ui.admin

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.laoke.weshirt.AppViewModel
import com.laoke.weshirt.data.AppState
import com.laoke.weshirt.ui.UiMotion
import com.laoke.weshirt.ui.rememberUiHaptics
import org.json.JSONObject

private data class AdminSection(val key: String, val title: String, val permission: String, val group: String, val description: String, val icon: ImageVector)
private val adminSections = listOf(
    AdminSection("dashboard", "概览与同步", "adminDashboard", "日常管理", "数据状态与手动同步", Icons.Outlined.Dashboard),
    AdminSection("users", "用户管理", "adminUsers", "日常管理", "资料、住宿楼与账号", Icons.Outlined.PeopleOutline),
    AdminSection("machines", "机器与机位", "adminMachines", "日常管理", "登记、排队与 3D 机位", Icons.Outlined.LocalLaundryService),
    AdminSection("machineTime", "机器时间校准", "adminMachines", "日常管理", "分钟偏移与自动校时", Icons.Outlined.Schedule),
    AdminSection("messages", "内容治理", "adminMessages", "日常管理", "聊天举报、留言与禁言", Icons.Outlined.Forum),
    AdminSection("operations", "运营与通知", "adminOperations", "公告与通知", "整点播报、待处理通知与诊断", Icons.Outlined.NotificationsNone),
    AdminSection("announcements", "开屏公告", "adminAnnouncements", "公告与通知", "Markdown 编辑与定时发布", Icons.Outlined.Campaign),
    AdminSection("site", "网站与楼栋", "adminSite", "网站与系统", "站点、楼栋、成员与钉钉配置", Icons.Outlined.Apartment),
    AdminSection("telemetry", "性能统计", "adminTelemetry", "网站与系统", "访问、接口与 3D 性能", Icons.Outlined.Insights),
    AdminSection("audits", "上报审计与日志", "adminAudit", "网站与系统", "事件追踪、上报凭证与日志导出", Icons.Outlined.History),
    AdminSection("assistant", "模型配置", "adminAssistant", "网站与系统", "助手端点与调用限制", Icons.Outlined.AutoAwesome),
    AdminSection("system", "上游与系统", "adminSystem", "网站与系统", "上游账号与连接诊断", Icons.Outlined.Dns),
)

@Composable fun NativeAdminScreen(state: AppState, vm: AppViewModel, close: () -> Unit) {
    val owner = state.profile?.id.orEmpty()
    val binding = "$owner|${state.endpoint}"
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    var section by remember(binding) { mutableStateOf("") }
    var userQuery by remember(binding) { mutableStateOf("") }
    val permissions = state.access.optJSONObject("permissions") ?: JSONObject()
    val visible = remember(permissions) { adminSections.filter { permissions.optJSONObject(it.permission)?.optBoolean("view") == true } }
    val openedSection = section
    val permission = adminSections.find { it.key == openedSection }?.permission
    val permissionScope = permission?.let { permissions.optJSONObject(it)?.toString() }
    val controller = remember(binding, openedSection, permissionScope) {
        AdminController(vm.api, scope) {
            val live = vm.state.value
            live.authReady && live.profile?.id == owner && live.endpoint == state.endpoint &&
                live.access.optBoolean("adminVisible") && section == openedSection &&
                (permission == null || live.access.optJSONObject("permissions")?.optJSONObject(permission)?.toString() == permissionScope) &&
                (openedSection !in listOf("permissions", "accessCodes") || live.access.optJSONObject("identity")?.text("role") == "super")
        }
    }
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val alreadySecure = window?.attributes?.flags?.and(WindowManager.LayoutParams.FLAG_SECURE)?.let { it != 0 } == true
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (!alreadySecure) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    DisposableEffect(controller) { onDispose { controller.close() } }
    fun goBack() { if (!controller.submitting) { haptics.tick(); if (section.isBlank()) close() else section = "" } }
    Dialog(onDismissRequest = ::goBack, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize(), color = scheme.background) {
            Scaffold(topBar = {
                TopAppBar(
                    title = {
                        Text(
                            when (section) {
                                "permissions" -> "成员功能权限与范围"
                                "accessCodes" -> "临时管理员口令"
                                else -> visible.find { it.key == section }?.title ?: "管理员后台"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = ::goBack, enabled = !controller.submitting) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回")
                        }
                    },
                    actions = {
                        IconButton(onClick = { haptics.tick(); close() }, enabled = !controller.submitting) {
                            Icon(Icons.Outlined.Close, "关闭后台")
                        }
                    },
                )
            }) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
                    if (!state.authReady || !state.access.optBoolean("adminVisible") || owner.isBlank()) {
                        Text("当前账号没有后台权限", Modifier.padding(24.dp))
                        return@Column
                    }
                    AnimatedVisibility(visible = controller.error != null, enter = UiMotion.bannerEnter(), exit = UiMotion.bannerExit()) {
                        controller.error?.let { message ->
                            Surface(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = scheme.errorContainer,
                            ) {
                                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                                    Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp), tint = scheme.onErrorContainer)
                                    Text(message, style = MaterialTheme.typography.bodySmall, color = scheme.onErrorContainer)
                                }
                            }
                        }
                    }
                    AnimatedVisibility(visible = controller.info != null, enter = UiMotion.bannerEnter(), exit = UiMotion.bannerExit()) {
                        controller.info?.let { message ->
                            Surface(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = scheme.primaryContainer,
                            ) {
                                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.CheckCircleOutline, null, Modifier.size(18.dp), tint = scheme.onPrimaryContainer)
                                    Text(message, style = MaterialTheme.typography.bodySmall, color = scheme.onPrimaryContainer)
                                }
                            }
                        }
                    }
                    AnimatedVisibility(visible = controller.loading || controller.saving, enter = UiMotion.bannerEnter(), exit = UiMotion.bannerExit()) {
                        Surface(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = scheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                        ) {
                            Text(
                                if (controller.submitting) "正在提交…" else "正在读取…",
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    AnimatedContent(
                        targetState = section to controller,
                        contentKey = { it.first },
                        transitionSpec = {
                            when {
                                targetState.first.isNotBlank() && initialState.first.isBlank() -> UiMotion.stepTransition(forward = true)
                                targetState.first.isBlank() && initialState.first.isNotBlank() -> UiMotion.stepTransition(forward = false)
                                else -> UiMotion.pageTransition()
                            }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        label = "admin-section-transition",
                    ) { (activeSection, activeController) ->
                        val resource = visible.find { it.key == activeSection }?.permission
                        val canOperate = resource?.let { permissions.optJSONObject(it)?.optBoolean("operate") } == true
                        key(activeController) {
                            if (resource != null && activeSection == "users") {
                                AdminUsersPanel(activeController, state, canOperate, initialUserQuery = userQuery)
                            } else if (resource != null && activeSection == "machines") {
                                AdminMachinesPanel(activeController, state, canOperate) { id ->
                                    if (permissions.optJSONObject("adminUsers")?.optBoolean("view") == true) {
                                        haptics.tick(); userQuery = id; section = "users"
                                    } else activeController.localError("当前账号没有用户管理查看权限")
                                }
                            } else AdminPanelList {
                                if (activeSection.isBlank()) {
                                    visible.groupBy { it.group }.forEach { (group, entries) ->
                                        item(key = "group:$group") {
                                            Text(group, style = MaterialTheme.typography.titleSmall, color = scheme.onSurfaceVariant)
                                        }
                                        item(key = "card:$group") {
                                            Card(
                                                Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(18.dp),
                                                colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
                                                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                                            ) {
                                                Column {
                                                    entries.forEachIndexed { index, entry ->
                                                        AdminNavigationItem(
                                                            entry.title,
                                                            entry.description,
                                                            entry.icon,
                                                            permissions.optJSONObject(entry.permission)?.optBoolean("operate") != true,
                                                        ) { haptics.tick(); section = entry.key }
                                                        if (index < entries.lastIndex) HorizontalDivider(Modifier.padding(start = 56.dp), color = scheme.outlineVariant.copy(alpha = 0.45f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (state.access.optJSONObject("identity")?.text("role") == "super") {
                                        item(key = "group:super") {
                                            Text("安全与权限", style = MaterialTheme.typography.titleSmall, color = scheme.onSurfaceVariant)
                                        }
                                        item(key = "card:super") {
                                            Card(
                                                Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(18.dp),
                                                colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
                                                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                                            ) {
                                                Column {
                                                    AdminNavigationItem("成员功能权限与范围", "逐项设置查看、操作和楼栋范围", Icons.Outlined.AdminPanelSettings) {
                                                        haptics.tick(); section = "permissions"
                                                    }
                                                    HorizontalDivider(Modifier.padding(start = 56.dp), color = scheme.outlineVariant.copy(alpha = 0.45f))
                                                    AdminNavigationItem("临时管理员口令", "创建、限定权限与即时销毁", Icons.Outlined.Key) {
                                                        haptics.tick(); section = "accessCodes"
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else item(key = "panel:$activeSection") {
                                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                        if (!canOperate && resource != null) Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = scheme.surfaceContainerLow,
                                            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text("当前为只读权限，可查看授权范围内的信息。", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                        }
                                        when (if (resource != null || activeSection in listOf("permissions", "accessCodes") && state.access.optJSONObject("identity")?.text("role") == "super") activeSection else "unavailable") {
                                            "site" -> AdminSitePanel(activeController, state, canOperate)
                                            "permissions" -> AdminPermissionsPanel(activeController, state)
                                            "accessCodes" -> AdminAccessCodesPanel(activeController, state)
                                            "machineTime" -> AdminMachineTimePanel(activeController, canOperate)
                                            "operations" -> AdminOperationsPanel(activeController, state, canOperate)
                                            "announcements" -> AdminAnnouncementsPanel(activeController, state, canOperate)
                                            "assistant" -> AdminAssistantPanel(activeController, canOperate)
                                            "system" -> AdminSystemPanel(activeController, canOperate)
                                            "telemetry" -> AdminTelemetryPanel(activeController, state)
                                            "messages" -> AdminModerationPanel(activeController, state, canOperate)
                                            "audits" -> AdminAuditPanel(activeController, permissions.optJSONObject("adminSystem")?.optBoolean("operate") == true)
                                            "dashboard" -> AdminDashboardPanel(activeController, state, permissions.optJSONObject("adminSystem")?.optBoolean("operate") == true)
                                            else -> Text("此功能的权限已改变，请返回重新选择。")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun AdminPanelList(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

internal fun LazyListScope.adminReadOnlyNotice(operate: Boolean) {
    if (!operate) item(key = "admin-readonly-notice") {
        val scheme = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = scheme.surfaceContainerLow,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("当前为只读权限，可查看授权范围内的信息。", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable private fun AdminNavigationItem(title: String, description: String, icon: ImageVector, readOnly: Boolean = false, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().testTag("admin-open:$title"), color = scheme.surfaceContainerLow) {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(description + if (readOnly) " · 只读" else "") },
            leadingContent = { Icon(icon, null, tint = scheme.primary) },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, null, tint = scheme.onSurfaceVariant) },
            colors = ListItemDefaults.colors(containerColor = scheme.surfaceContainerLow),
        )
    }
}
