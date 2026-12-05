package com.laoke.weshirt.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.laoke.weshirt.BuildConfig
import com.laoke.weshirt.platform.update.AppUpdateViewModel
import kotlin.math.roundToInt

@Composable
internal fun AppUpdatePanel(updates: AppUpdateViewModel, install: () -> Unit) {
    val state by updates.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    Column(Modifier.fillMaxWidth().smoothContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = scheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("当前版本 v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
                    val release = state.release
                    if (release != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (state.ignored) scheme.surfaceContainerHigh else scheme.primaryContainer,
                        ) {
                            Text(
                                "可更新至 v${release.versionName}${if (state.ignored) " · 已忽略" else ""}",
                                Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (state.ignored) scheme.onSurfaceVariant else scheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                state.status?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
        state.error?.let {
            Surface(shape = RoundedCornerShape(12.dp), color = scheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Text(it, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onErrorContainer)
            }
        }
        val release = state.release
        val progress = state.progress
        when {
            progress != null -> {
                val smoothProgress by animateFloatAsState(
                    targetValue = progress.coerceIn(0f, 1f),
                    animationSpec = tween(UiMotion.FastMs),
                    label = "update-download-progress",
                )
                if (state.verifying) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { smoothProgress }, modifier = Modifier.fillMaxWidth())
                Text(
                    if (state.verifying) "正在核对版本与应用签名…" else "正在下载更新 ${(progress * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!state.verifying) state.downloadDetails?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                Text("可切到后台继续下载；安装前仍需你的确认。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                OutlinedButton(
                    onClick = { haptics.tick(); updates.cancelDownload() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("取消下载") }
            }
            state.ready -> Button(
                onClick = { haptics.confirm(); install() },
                enabled = !state.checking,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("安装更新") }
            release != null && !state.checking -> Button(
                onClick = { haptics.confirm(); updates.download() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("下载更新") }
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(
                onClick = { haptics.tick(); updates.check() },
                enabled = !state.checking && progress == null,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(if (state.checking) "正在检查更新" else "检查更新")
            }
            if (release != null && !state.ignored && !state.checking && progress == null) {
                TextButton(
                    onClick = { haptics.tick(); updates.ignoreCurrentRelease() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("忽略此版本") }
            }
        }
    }
}
