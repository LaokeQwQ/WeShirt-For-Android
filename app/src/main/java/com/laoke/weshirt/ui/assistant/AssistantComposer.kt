package com.laoke.weshirt.ui.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.laoke.weshirt.ui.AnimatedSectionVisibility
import com.laoke.weshirt.ui.UiMotion
import com.laoke.weshirt.ui.rememberUiHaptics
import com.laoke.weshirt.ui.smoothContentSize
import com.laoke.weshirt.ui.user.UserFeatureSession

@Composable
internal fun AssistantComposer(
    input: String,
    onInput: (String) -> Unit,
    photo: AssistantPhoto?,
    onPhoto: (AssistantPhoto?) -> Unit,
    deepThinkingAvailable: Boolean,
    deepThink: Boolean,
    onDeepThink: () -> Unit,
    canSend: Boolean,
    streaming: Boolean,
    onSend: () -> Unit,
    safetyNotice: String?,
    session: UserFeatureSession,
    conversationId: String,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    val controlsEnabled = !session.busy && !streaming
    val activeNotice = safetyNotice ?: session.error
    Column(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(
            visible = activeNotice != null,
            enter = UiMotion.bannerEnter(),
            exit = UiMotion.bannerExit(),
        ) {
            if (activeNotice != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.errorContainer,
                    border = BorderStroke(1.dp, colors.error.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.WarningAmber, null, Modifier.size(18.dp), tint = colors.onErrorContainer)
                        Text(activeNotice, style = MaterialTheme.typography.bodySmall, color = colors.onErrorContainer)
                    }
                }
            }
        }
        AssistantVoiceInput(session = session, enabled = controlsEnabled, onText = { recognized ->
            onInput(listOf(input.trimEnd(), recognized).filter(String::isNotBlank).joinToString(" ").take(MAX_QUESTION_LENGTH))
        }) { voiceButton, voiceFeedback ->
            Surface(
                modifier = Modifier.fillMaxWidth().smoothContentSize().testTag("assistant-composer"),
                shape = RoundedCornerShape(26.dp),
                color = colors.surfaceContainerHigh,
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f)),
            ) {
                Column {
                    AnimatedSectionVisibility(visible = photo != null) {
                        photo?.let {
                            Box(Modifier.padding(start = 10.dp, end = 10.dp, top = 10.dp)) {
                                AssistantPhotoPreview(it, enabled = controlsEnabled) { onPhoto(null) }
                            }
                        }
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { onInput(it.take(MAX_QUESTION_LENGTH)) },
                        enabled = controlsEnabled,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp)
                            .testTag("assistant-chat-input")
                            .semantics { contentDescription = "想问什么？" },
                        decorationBox = { editor ->
                            Box(Modifier.padding(vertical = 4.dp), contentAlignment = Alignment.CenterStart) {
                                if (input.isEmpty()) Text(
                                    "问问洗衣助手",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.onSurfaceVariant,
                                )
                                editor()
                            }
                        },
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AssistantPhotoInput(session, conversationId, enabled = controlsEnabled, onPhoto = onPhoto)
                        if (deepThinkingAvailable) {
                            FilterChip(
                                selected = deepThink,
                                onClick = { haptics.tick(); onDeepThink() },
                                enabled = controlsEnabled,
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.AutoAwesome,
                                        null,
                                        Modifier.size(16.dp),
                                        tint = if (deepThink) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                    )
                                },
                                label = { Text("深度思考", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        voiceButton()
                        AnimatedVisibility(
                            visible = input.isNotBlank() || photo != null,
                            enter = fadeIn(tween(UiMotion.FastMs)) + scaleIn(tween(UiMotion.FastMs), initialScale = 0.85f),
                            exit = fadeOut(tween(UiMotion.FastMs)) + scaleOut(tween(UiMotion.FastMs), targetScale = 0.85f),
                        ) {
                            FilledIconButton(
                                onClick = { haptics.confirm(); onSend() },
                                enabled = canSend,
                                modifier = Modifier.size(48.dp).testTag("assistant-chat-send"),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Send, "发送")
                            }
                        }
                    }
                    voiceFeedback()
                }
            }
        }
    }
}

private const val MAX_QUESTION_LENGTH = 1000
