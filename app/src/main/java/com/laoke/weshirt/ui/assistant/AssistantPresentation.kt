package com.laoke.weshirt.ui.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.laoke.weshirt.ui.NativeMarkdown
import com.laoke.weshirt.ui.UiMotion

@Composable
internal fun AssistantTitle() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        AssistantRobot(Modifier.size(34.dp))
        Text("洗衣助手", style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun AssistantRobot(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.testTag("assistant-robot")) {
        val u = size.minDimension / 40f
        fun at(x: Float, y: Float) = Offset(x * u, y * u)
        val face = colors.onPrimaryContainer
        drawRoundRect(colors.primaryContainer, cornerRadius = CornerRadius(13f * u))
        drawLine(face, at(20f, 9f), at(20f, 14f), 1.7f * u, StrokeCap.Round)
        drawCircle(colors.primary, 2.4f * u, at(20f, 7.8f))
        drawRoundRect(colors.surface, at(8f, 13f), Size(24f * u, 18f * u), CornerRadius(6f * u))
        drawRoundRect(face, at(8f, 13f), Size(24f * u, 18f * u), CornerRadius(6f * u), style = Stroke(1.7f * u))
        drawCircle(face, 1.7f * u, at(15.2f, 20f))
        drawCircle(face, 1.7f * u, at(24.8f, 20f))
        val smile = Path().apply {
            moveTo(17f * u, 24.4f * u)
            quadraticTo(20f * u, 28f * u, 23f * u, 24.4f * u)
        }
        drawPath(smile, face, style = Stroke(1.4f * u, cap = StrokeCap.Round))
    }
}

private val welcomeQuestions = listOf("今天想问点啥？", "有什么我能帮你？", "今天想聊点什么？")

@Composable
internal fun AssistantWelcome(nick: String?, modifier: Modifier = Modifier) {
    val question = rememberSaveable { welcomeQuestions.random() }
    var visible by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible,
            enter = fadeIn(tween(UiMotion.StandardMs, easing = UiMotion.StandardEasing)) +
                slideInVertically(tween(UiMotion.StandardMs, easing = UiMotion.StandardEasing)) { it / 10 },
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp).testTag("assistant-intro"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    nick?.trim()?.takeIf(String::isNotEmpty)?.let { "$it，你好！" } ?: "你好！",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    question,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun AssistantMessage(mine: Boolean, content: String, modifier: Modifier = Modifier,
                              streaming: Boolean = false,
                              footer: @Composable ColumnScope.() -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    if (mine) {
        BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
            Surface(
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                color = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
                modifier = Modifier.widthIn(max = maxWidth * 0.86f),
            ) {
                Text(content, Modifier.padding(horizontal = 16.dp, vertical = 11.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
    } else {
        Column(modifier.fillMaxWidth().padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistantRobot(Modifier.size(26.dp))
                Text("洗衣助手", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
            NativeMarkdown(content, assistantReply = true, streaming = streaming)
            footer()
        }
    }
}
