package com.laoke.weshirt.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Shared finite motion specs; never introduces infinite animations or overrides system duration scale. */
internal object UiMotion {
    const val FastMs = 150
    const val StandardMs = 220
    const val TransitionMs = 260
    val StandardEasing: Easing = FastOutSlowInEasing

    fun <T> snappySpring(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    fun expandTransition(): EnterTransition =
        fadeIn(tween(StandardMs, easing = StandardEasing)) +
            expandVertically(tween(StandardMs, easing = StandardEasing))

    fun collapseTransition(): ExitTransition =
        fadeOut(tween(FastMs, easing = StandardEasing)) +
            shrinkVertically(tween(FastMs, easing = StandardEasing))

    fun bannerEnter(): EnterTransition =
        fadeIn(tween(StandardMs, easing = StandardEasing)) +
            expandVertically(tween(StandardMs, easing = StandardEasing), expandFrom = Alignment.Top)

    fun bannerExit(): ExitTransition =
        fadeOut(tween(FastMs, easing = StandardEasing)) +
            shrinkVertically(tween(FastMs, easing = StandardEasing), shrinkTowards = Alignment.Top)

    fun stepTransition(forward: Boolean): ContentTransform {
        val direction = if (forward) 1 else -1
        return (fadeIn(tween(TransitionMs, easing = StandardEasing)) +
            slideInHorizontally(tween(TransitionMs, easing = StandardEasing)) { width -> direction * (width / 8) }) togetherWith
            (fadeOut(tween(FastMs, easing = StandardEasing)) +
                slideOutHorizontally(tween(FastMs, easing = StandardEasing)) { width -> -direction * (width / 10) })
    }

    fun pageTransition(): ContentTransform =
        fadeIn(tween(StandardMs, easing = StandardEasing)) togetherWith
            fadeOut(tween(FastMs, easing = StandardEasing))
}

internal fun Modifier.smoothContentSize(): Modifier =
    animateContentSize(animationSpec = UiMotion.snappySpring())

@Composable internal fun AnimatedSectionVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = UiMotion.expandTransition(),
        exit = UiMotion.collapseTransition(),
        content = content,
    )
}

@Composable internal fun ExpandChevron(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(UiMotion.StandardMs, easing = UiMotion.StandardEasing),
        label = "expandChevron",
    )
    Icon(
        imageVector = Icons.Outlined.ExpandMore,
        contentDescription = null,
        tint = tint,
        modifier = modifier.rotate(rotation),
    )
}

/** Exposes a single toggleable semantics node on the outer row so full-row taps and UI tests stay consistent. */
@Composable internal fun ToggleableCheckRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    secondary: String? = null,
) {
    val haptics = rememberUiHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { next ->
                    haptics.tick()
                    onCheckedChange(next)
                },
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
            if (!secondary.isNullOrBlank()) {
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable internal fun ToggleableSwitchRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    subtitle: String? = null,
) {
    val haptics = rememberUiHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = { next ->
                    haptics.tick()
                    onCheckedChange(next)
                },
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

internal class UiHaptics(private val view: View) {
    fun tick() {
        perform(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun confirm() {
        perform(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
            else HapticFeedbackConstants.CONTEXT_CLICK,
        )
    }

    fun reject() {
        perform(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.REJECT
            else HapticFeedbackConstants.LONG_PRESS,
        )
    }

    fun longPress() {
        perform(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun perform(constant: Int) {
        runCatching { view.performHapticFeedback(constant) }
    }
}

@Composable internal fun rememberUiHaptics(): UiHaptics {
    val view = LocalView.current
    return remember(view) { UiHaptics(view) }
}
