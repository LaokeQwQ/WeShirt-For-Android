package com.laoke.weshirt.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.laoke.weshirt.AppViewModel
import com.laoke.weshirt.data.*
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

private data class ReminderWindow(val start: String = "19:00", val end: String = "22:00", val days: Set<Int> = (1..7).toSet())

@Composable
fun FavoritePreferencesDialog(state: AppState, vm: AppViewModel, close: () -> Unit) {
    val haptics = rememberUiHaptics()
    val account = state.endpoint + "|" + state.profile?.id
    key(account) {
        var loaded by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var enabled by remember { mutableStateOf(false) }
        var favorites by remember { mutableStateOf(setOf<String>()) }
        var machines by remember { mutableStateOf(emptyList<JSONObject>()) }
        var windows by remember { mutableStateOf(emptyList<ReminderWindow>()) }
        var saved by remember { mutableStateOf(false) }
        val dayLabels = listOf("一", "二", "三", "四", "五", "六", "日")
        fun current() = vm.state.value.let { it.endpoint + "|" + it.profile?.id == account && it.profile != null }
        fun editWindow(index: Int, update: (ReminderWindow) -> ReminderWindow) {
            windows = windows.mapIndexed { i, window -> if (i == index) update(window) else window }
            saved = false
        }
        LaunchedEffect(account) {
            try {
                val response = vm.api.call("/api/user/laundry-preferences")
                if (!current()) return@LaunchedEffect
                val prefs = response.optJSONObject("preferences") ?: JSONObject()
                val ids = prefs.optJSONArray("favorites") ?: JSONArray()
                favorites = (0 until ids.length()).map { ids.optString(it) }.toSet()
                enabled = prefs.optBoolean("enabled")
                machines = response.optJSONArray("machines")?.objects().orEmpty()
                windows = prefs.optJSONArray("timeWindows")?.objects().orEmpty().map { w -> val d = w.optJSONArray("days") ?: JSONArray(); ReminderWindow(w.str("start"), w.str("end"), (0 until d.length()).map { d.optInt(it) }.toSet()) }
                loaded = true
            } catch (cancel: CancellationException) { throw cancel }
            catch (problem: Exception) { error = clientFailure(problem, "偏好读取失败，请重新打开") }
        }
        AlertDialog(onDismissRequest = { if (!state.busy) close() }, title = { Text("常用机器与洗衣提醒") }, text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()).smoothContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("在常洗时间段发现收藏机器空闲时，每半小时提醒一次，最多三次；登记洗衣后停止。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!loaded && error == null) Text("正在读取偏好…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (loaded) {
                    Text("常用机器", style = MaterialTheme.typography.titleSmall)
                    if (favorites.isEmpty()) Text("先在洗衣房收藏常用机器", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val names = machines.associate { it.str("id") to it.str("displayName", it.str("name")) }
                    favorites.forEach { id ->
                        val name = names[id]?.takeIf(String::isNotBlank) ?: "机器 $id"
                        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Outlined.LocalLaundryService, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                TextButton(enabled = !state.busy, onClick = {
                                    haptics.tick()
                                    favorites = favorites - id
                                    if (favorites.isEmpty()) enabled = false
                                    saved = false
                                }) { Text("移除") }
                            }
                        }
                    }
                }
                ToggleableSwitchRow(
                    checked = enabled,
                    onCheckedChange = { enabled = it; saved = false },
                    label = "空闲提醒",
                    enabled = loaded && !state.busy,
                )
                windows.forEachIndexed { index, window -> OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("时段 ${index + 1}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { haptics.tick(); windows = windows.filterIndexed { i, _ -> i != index }; saved = false }, enabled = !state.busy) { Text("删除") }
                    }
                    BoxWithConstraints {
                        val minWidth = 112.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                        val wide = maxWidth >= minWidth * 2 + 8.dp
                        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReminderTimeFields(window, index, Modifier.weight(1f), !state.busy) { next -> editWindow(index) { next } }
                        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReminderTimeFields(window, index, Modifier.fillMaxWidth(), !state.busy) { next -> editWindow(index) { next } }
                        }
                    }
                    Text("按开始时间所在日选择星期，可跨午夜。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        (1..7).forEach { day ->
                            FilterChip(day in window.days, {
                                haptics.tick()
                                editWindow(index) { it.copy(days = if (day in it.days) it.days - day else it.days + day) }
                            }, label = { Text("周${dayLabels[day - 1]}") }, enabled = !state.busy)
                        }
                    }
                } } }
                if (windows.size < 3) TextButton(onClick = { haptics.tick(); windows = windows + ReminderWindow(); saved = false }, enabled = loaded && !state.busy) { Text("添加时间段") }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
                if (saved) Text("已保存", color = MaterialTheme.colorScheme.primary)
            }
        }, dismissButton = { TextButton(onClick = close, enabled = !state.busy) { Text("关闭") } }, confirmButton = { TextButton(enabled = loaded && !state.busy, onClick = {
            val time = Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")
            if (windows.any { !time.matches(it.start) || !time.matches(it.end) || it.start == it.end || it.days.isEmpty() } || (enabled && (favorites.isEmpty() || windows.isEmpty()))) {
                haptics.reject()
                error = clientFailure(IllegalArgumentException(), "请先收藏机器，并为每个时段选择星期和不同的有效起止时间")
            } else {
                haptics.confirm()
                val body = JSONObject().put("enabled", enabled).put("favorites", JSONArray(favorites.toList())).put("timeWindows", JSONArray(windows.map { JSONObject().put("start", it.start).put("end", it.end).put("days", JSONArray(it.days.sorted())) }))
                error = null
                vm.mutate(null) {
                    try {
                        if (!current()) throw CancellationException("Account changed")
                        vm.api.call("/api/user/laundry-preferences", "PATCH", body)
                        if (current()) saved = true
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (problem: Exception) { if (current()) error = clientFailure(problem, "偏好保存失败，编辑内容已保留"); throw problem }
                }
            }
        }) { Text(if (state.busy) "正在保存…" else "保存") } })
    }
}

@Composable
private fun ReminderTimeFields(window: ReminderWindow, index: Int, modifier: Modifier, enabled: Boolean, change: (ReminderWindow) -> Unit) {
    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii)
    OutlinedTextField(window.start, { change(window.copy(start = it.take(5))) },
        label = { Text("开始") }, placeholder = { Text("HH:mm") },
        modifier = modifier.testTag("favorite-time-start:$index"), enabled = enabled, singleLine = true, keyboardOptions = keyboard)
    OutlinedTextField(window.end, { change(window.copy(end = it.take(5))) },
        label = { Text("结束") }, placeholder = { Text("HH:mm") },
        modifier = modifier.testTag("favorite-time-end:$index"), enabled = enabled, singleLine = true, keyboardOptions = keyboard)
}
