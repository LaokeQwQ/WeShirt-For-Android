package com.laoke.weshirt.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.laoke.weshirt.ui.ExpandChevron
import com.laoke.weshirt.ui.ToggleableSwitchRow
import com.laoke.weshirt.ui.rememberUiHaptics
import org.json.JSONArray
import org.json.JSONObject

internal enum class AdminActionTone { Primary, Secondary, Destructive }

@Composable internal fun AdminCard(title: String, nested: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(if (nested) 14.dp else 18.dp),
        colors = CardDefaults.cardColors(containerColor = if (nested) scheme.surfaceContainer else scheme.surfaceContainerLow),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = if (nested) 0.55f else 0.45f)),
    ) {
        Column(Modifier.padding(if (nested) 14.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title.isNotBlank()) {
                Text(
                    title,
                    style = if (nested) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    color = if (nested) scheme.onSurface else scheme.primary,
                )
            }
            content()
        }
    }
}

@Composable internal fun AdminField(
    label: String,
    value: String,
    changed: (String) -> Unit,
    enabled: Boolean = true,
    secret: Boolean = false,
    multiline: Boolean = false,
    numeric: Boolean = false,
    decimal: Boolean = false,
    imeAction: ImeAction = ImeAction.Default,
    onImeAction: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value,
        { changed(it.take(if (multiline) 24000 else 2048)) },
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = !multiline,
        minLines = if (multiline) 3 else 1,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                secret -> KeyboardType.Password
                decimal -> KeyboardType.Decimal
                numeric -> KeyboardType.Number
                else -> KeyboardType.Text
            },
            imeAction = if (multiline) ImeAction.Default else imeAction,
        ),
        keyboardActions = if (onImeAction != null && !multiline) {
            KeyboardActions(
                onSearch = { onImeAction() },
                onDone = { onImeAction() },
                onGo = { onImeAction() },
            )
        } else KeyboardActions.Default,
    )
}

@Composable internal fun AdminToggle(label: String, checked: Boolean, changed: (Boolean) -> Unit, enabled: Boolean = true) {
    ToggleableSwitchRow(
        checked = checked,
        onCheckedChange = changed,
        label = label,
        enabled = enabled,
    )
}

@Composable internal fun AdminChoice(label: String, selected: String, options: List<Pair<String, String>>, changed: (String) -> Unit, enabled: Boolean = true) {
    val haptics = rememberUiHaptics()
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.find { it.first == selected }?.second ?: selected.ifBlank { "请选择" }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { haptics.tick(); expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(
                "$label · $selectedLabel",
                Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ExpandChevron(expanded = expanded)
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    trailingIcon = if (id == selected) ({ Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) }) else null,
                    onClick = { haptics.tick(); expanded = false; changed(id) },
                )
            }
        }
    }
}

@Composable internal fun AdminAction(
    label: String,
    enabled: Boolean = true,
    confirm: String? = null,
    tone: AdminActionTone = AdminActionTone.Secondary,
    action: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    var asking by remember(label) { mutableStateOf(false) }
    val buttonModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    val trigger: () -> Unit = {
        if (confirm == null) {
            if (tone == AdminActionTone.Primary) haptics.confirm() else haptics.tick()
            action()
        } else {
            if (tone == AdminActionTone.Destructive) haptics.reject() else haptics.tick()
            asking = true
        }
    }
    when (tone) {
        AdminActionTone.Primary -> Button(onClick = trigger, enabled = enabled, modifier = buttonModifier) { Text(label) }
        AdminActionTone.Secondary -> OutlinedButton(onClick = trigger, enabled = enabled, modifier = buttonModifier) { Text(label) }
        AdminActionTone.Destructive -> OutlinedButton(
            onClick = trigger,
            enabled = enabled,
            modifier = buttonModifier,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
            border = BorderStroke(1.dp, if (enabled) scheme.error.copy(alpha = 0.48f) else scheme.outlineVariant.copy(alpha = 0.35f)),
        ) { Text(label) }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(label) },
        text = { Text(confirm.orEmpty()) },
        confirmButton = {
            TextButton(
                onClick = { haptics.confirm(); asking = false; if (enabled) action() },
                enabled = enabled,
                colors = if (tone == AdminActionTone.Destructive) ButtonDefaults.textButtonColors(contentColor = scheme.error) else ButtonDefaults.textButtonColors(),
            ) { Text("确认") }
        },
        dismissButton = { TextButton({ asking = false }) { Text("取消") } },
    )
}

@Composable internal fun AdminFacts(value: JSONObject, fields: List<Pair<String, String>>) {
    val scheme = MaterialTheme.colorScheme
    fields.forEach { (key, label) ->
        val v = value.opt(key)
        if (v != null && v !== JSONObject.NULL && v !is JSONObject && v !is JSONArray) {
            val text = v.toString()
            if (text.length > 26 || '\n' in text) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.weight(0.42f))
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface, modifier = Modifier.weight(0.58f))
                }
            }
        }
    }
}

@Composable internal fun AdminEmptyState(message: String) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Inbox, null, Modifier.size(26.dp), tint = scheme.onSurfaceVariant)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable internal fun AdminPaginationBar(
    page: Int,
    total: Int,
    hasMore: Boolean,
    busy: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("第 $page 页 · 共 $total 条", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { haptics.tick(); onPrev() },
                enabled = !busy && page > 1,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text("上一页") }
            OutlinedButton(
                onClick = { haptics.tick(); onNext() },
                enabled = !busy && hasMore,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text("下一页") }
        }
    }
}

internal val commonFacts = listOf("name" to "名称", "nick" to "昵称", "id" to "编号", "at" to "时间", "state" to "状态", "status" to "处理状态", "message" to "说明", "text" to "内容", "eventId" to "事件", "level" to "级别")
internal fun JSONObject.putNullable(key: String, value: String) = put(key, value.ifBlank { null } ?: JSONObject.NULL)
