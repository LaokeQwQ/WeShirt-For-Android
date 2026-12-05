@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.laoke.weshirt.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.laoke.weshirt.platform.widget.LaundryWidgetRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

internal class AndroidWidgetsManager(private val context: Context) {
    fun read(): WidgetsManagementState {
        val manager = AppWidgetManager.getInstance(context)
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launcher = runCatching { context.packageManager.resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull()
        val entries = LaundryWidgetRegistry.entries.map { entry ->
            val size = entry.create().widgetSize
            WidgetEntryStatus(entry.providerClass.name, size.columns, size.rows,
                manager.getAppWidgetIds(ComponentName(context, entry.providerClass)).size)
        }
        return WidgetsManagementState(entries, manager.isRequestPinAppWidgetSupported,
            detectWidgetDesktop(Build.MANUFACTURER, Build.BRAND, launcher?.activityInfo?.packageName),
            runCatching { launcher?.loadLabel(context.packageManager)?.toString().orEmpty() }.getOrDefault(""))
    }

    fun add(key: String): Boolean {
        val entry = LaundryWidgetRegistry.entries.firstOrNull { it.providerClass.name == key } ?: return false
        val manager = AppWidgetManager.getInstance(context)
        return manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(ComponentName(context, entry.providerClass), null, null)
    }
}

@Composable internal fun WidgetsSettingsScreen(close: () -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { AndroidWidgetsManager(context) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<WidgetsManagementState?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var lastPinAt by remember { mutableLongStateOf(0L) }
    fun refresh() {
        if (loading) return
        loading = true
        scope.launch {
            try { state = withContext(Dispatchers.IO) { manager.read() } }
            catch (_: RuntimeException) { info = "暂时无法读取桌面组件，仍可按下方步骤添加。\n状态码 0 · 事件 client_widget_${UUID.randomUUID().toString().replace("-", "")}" }
            finally { loading = false }
        }
    }
    val lifecycle = LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { refresh() }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler(onBack = close)
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(topBar = { TopAppBar(title = { Text("桌面小组件") }, navigationIcon = {
                IconButton(onClick = close) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
            }) }) { padding ->
                PullToRefreshBox(isRefreshing = loading, onRefresh = ::refresh, modifier = Modifier.fillMaxSize().padding(padding)) {
                    WidgetsSettingsContent(state ?: WidgetsManagementState(emptyList(), false, WidgetDesktopFamily.GENERIC),
                        info = info, modifier = Modifier, onAdd = { entry ->
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastPinAt >= 1500) {
                                lastPinAt = now
                                info = try {
                                    if (manager.add(entry.key)) "已请求系统添加，请在桌面弹窗中确认；确认前不会计入已添加数量。"
                                    else "当前桌面未打开添加弹窗，请按下方指引手动添加。"
                                } catch (_: RuntimeException) { "添加请求未打开，请按下方指引手动添加。\n状态码 0 · 事件 client_widget_${UUID.randomUUID().toString().replace("-", "")}" }
                            }
                        }, onHome = {
                            try { context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            catch (_: RuntimeException) { info = "请使用系统手势或主屏幕键返回桌面。" }
                        })
                }
            }
        }
    }
}

@Composable internal fun WidgetsSettingsContent(
    state: WidgetsManagementState, info: String? = null, modifier: Modifier = Modifier,
    onAdd: (WidgetEntryStatus) -> Unit, onHome: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    var familyName by rememberSaveable { mutableStateOf<String?>(null) }
    val family = WidgetDesktopFamily.entries.firstOrNull { it.name == familyName } ?: state.detected
    var chooseFamily by remember { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize().testTag("widgets-management"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(key = "widgets-hero") {
            Surface(shape = RoundedCornerShape(22.dp), color = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer) {
                Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Widgets, null, Modifier.size(30.dp), tint = scheme.onPrimaryContainer)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("桌面上的洗衣进度", style = MaterialTheme.typography.titleLarge, color = scheme.onPrimaryContainer)
                        Text("外观跟随应用，洗衣时自动更新。", style = MaterialTheme.typography.bodyMedium, color = scheme.onPrimaryContainer.copy(alpha = 0.85f))
                    }
                }
            }
        }
        if (info != null) item(key = "widgets-feedback") {
            Surface(
                Modifier.fillMaxWidth().animateItem(),
                shape = RoundedCornerShape(14.dp),
                color = scheme.secondaryContainer,
                contentColor = scheme.onSecondaryContainer,
            ) {
                Text(info, Modifier.padding(14.dp).testTag("widget-management-feedback"), style = MaterialTheme.typography.bodySmall)
            }
        }
        items(state.entries, key = { it.key }) { entry ->
            OutlinedCard(
                Modifier.fillMaxWidth().testTag("widget-size:${entry.columns}x${entry.rows}"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.outlinedCardColors(containerColor = scheme.surfaceContainerLow),
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
            ) {
                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    WidgetSizeSchematic(entry.columns, entry.rows)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(entry.sizeLabel, style = MaterialTheme.typography.titleMedium)
                        Text(entry.description, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        if (entry.installed > 0) Surface(shape = RoundedCornerShape(8.dp), color = scheme.primaryContainer) {
                            Text(
                                "已添加 ${entry.installed} 个",
                                Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onPrimaryContainer,
                            )
                        }
                    }
                    FilledTonalIconButton(
                        onClick = { haptics.confirm(); onAdd(entry) },
                        enabled = state.pinSupported,
                        modifier = Modifier.size(48.dp).testTag("widget-add:${entry.columns}x${entry.rows}"),
                    ) {
                        Icon(Icons.Outlined.Add, "添加 ${entry.sizeLabel} 小组件")
                    }
                }
            }
        }
        item(key = "widgets-pin-hint") {
            Text(
                if (state.pinSupported) "由系统弹窗确认添加，是否成功以桌面实际显示为准。" else "当前桌面不支持应用内直接添加，请使用下面的手动添加指引。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        item(key = "widgets-guide") {
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = scheme.surfaceContainerLow,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("添加指引", style = MaterialTheme.typography.titleLarge)
                    if (state.launcherName.isNotBlank()) Text("当前桌面：${state.launcherName}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    OutlinedButton(
                        onClick = { haptics.tick(); chooseFamily = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("widget-guide-family"),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(if (familyName == null) "按设备推荐，可手动切换" else "已手动选择", style = MaterialTheme.typography.labelLarge)
                            Text(family.label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                        ExpandChevron(expanded = chooseFamily)
                    }
                    AnimatedContent(
                        targetState = family,
                        transitionSpec = { UiMotion.pageTransition() },
                        label = "widget-guide-family",
                    ) { currentFamily ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            currentFamily.steps.forEachIndexed { index, step ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                                    Surface(Modifier.size(22.dp), shape = CircleShape, color = scheme.primaryContainer) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text("${index + 1}", style = MaterialTheme.typography.labelSmall, color = scheme.onPrimaryContainer)
                                        }
                                    }
                                    Text(step, Modifier.weight(1f).testTag("widget-guide-step:$index"), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (currentFamily.hint.isNotBlank()) {
                                Surface(shape = RoundedCornerShape(12.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                    Text(currentFamily.hint, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    Text("菜单名称可能随系统版本和桌面应用变化；找不到时可切换为通用指引。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    FilledTonalButton(onClick = { haptics.tick(); onHome() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("回到桌面添加")
                    }
                }
            }
        }
        item(key = "widgets-manage-help") {
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = scheme.surfaceContainerLow,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("移动与移除", style = MaterialTheme.typography.titleMedium)
                    Text("在桌面长按 WeShirt 小组件，可拖动调整位置，或选择「移除」。移除组件不会删除洗衣记录。", style = MaterialTheme.typography.bodyMedium)
                    Text("在系统组件列表搜索 WeShirt，再滑动浏览尺寸。找不到 2×2 时，检查桌面是否有连续两行两列的空位，也可以从上方点击 2×2 旁的加号。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
    if (chooseFamily) AlertDialog(onDismissRequest = { chooseFamily = false }, title = { Text("选择桌面指引") }, text = {
        LazyColumn(Modifier.heightIn(max = 430.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item {
                TextButton(
                    onClick = { haptics.tick(); familyName = null; chooseFamily = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("按设备推荐", Modifier.weight(1f))
                        if (familyName == null) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                    }
                }
            }
            items(WidgetDesktopFamily.entries) { option ->
                val isSelected = familyName == option.name
                TextButton(
                    onClick = { haptics.tick(); familyName = option.name; chooseFamily = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("widget-guide-option:${option.name}"),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(option.label, Modifier.weight(1f))
                        if (isSelected) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { chooseFamily = false }) { Text("返回") } })
}

@Composable
private fun WidgetSizeSchematic(columns: Int, rows: Int) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(width = 58.dp, height = 52.dp), contentAlignment = Alignment.Center) {
        when (columns to rows) {
            2 to 1 -> Surface(
                Modifier.size(width = 54.dp, height = 24.dp),
                shape = RoundedCornerShape(10.dp),
                color = scheme.secondaryContainer,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Outlined.LocalLaundryService, null, Modifier.size(14.dp), tint = scheme.onSecondaryContainer)
                    Box(Modifier.weight(1f).height(5.dp).background(scheme.primary.copy(alpha = 0.7f), RoundedCornerShape(3.dp)))
                }
            }
            2 to 2 -> Surface(
                Modifier.size(44.dp),
                shape = RoundedCornerShape(12.dp),
                color = scheme.secondaryContainer,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Column(Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.LocalLaundryService, null, Modifier.size(18.dp), tint = scheme.onSecondaryContainer)
                    Box(Modifier.fillMaxWidth().height(4.dp).background(scheme.primary.copy(alpha = 0.7f), RoundedCornerShape(2.dp)))
                }
            }
            else -> Surface(
                Modifier.size(width = 56.dp, height = 34.dp),
                shape = RoundedCornerShape(11.dp),
                color = scheme.secondaryContainer,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Row(Modifier.fillMaxSize().padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Outlined.LocalLaundryService, null, Modifier.size(18.dp), tint = scheme.onSecondaryContainer)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.fillMaxWidth().height(4.dp).background(scheme.onSecondaryContainer.copy(alpha = 0.5f), RoundedCornerShape(2.dp)))
                        Box(Modifier.fillMaxWidth(0.75f).height(4.dp).background(scheme.primary.copy(alpha = 0.7f), RoundedCornerShape(2.dp)))
                    }
                }
            }
        }
    }
}
