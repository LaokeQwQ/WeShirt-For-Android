package com.laoke.weshirt.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val WeShirtShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable fun WeShirtTheme(appearance: String, palette: String, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val systemDark = isSystemInDarkTheme()
    val dark = isWeShirtDark(appearance, systemDark)
    val scheme = remember(context, configuration, appearance, palette, systemDark) {
        resolveWeShirtColorScheme(context, appearance, palette, systemDark)
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(view, dark) {
            val window = view.context.findActivity()?.window
            if (window != null) {
                runCatching {
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
            }
            onDispose {}
        }
    }
    MaterialTheme(colorScheme = scheme, shapes = WeShirtShapes, content = content)
}

internal fun normalizeAppearance(value: String?) = value?.takeIf { it in setOf("system", "light", "dark") } ?: "system"
internal fun normalizePalette(value: String?) = value?.takeIf { it in setOf("blue", "green", "purple", "dynamic") } ?: "blue"
internal fun isWeShirtDark(appearance: String?, systemDark: Boolean): Boolean = when (normalizeAppearance(appearance)) {
    "light" -> false
    "dark" -> true
    else -> systemDark
}

internal fun warningAccentColor(dark: Boolean): Color = if (dark) Color(0xFFF6B756) else Color(0xFFB45B09)
internal fun warningContainerColor(dark: Boolean): Color = if (dark) Color(0xFF563608) else Color(0xFFFFE7C7)
internal fun onWarningContainerColor(dark: Boolean): Color = if (dark) Color(0xFFFFE0B2) else Color(0xFF532700)

@Composable internal fun warningAccentColor(): Color = warningAccentColor(MaterialTheme.colorScheme.background.luminance() < 0.5f)
@Composable internal fun warningContainerColor(): Color = warningContainerColor(MaterialTheme.colorScheme.background.luminance() < 0.5f)
@Composable internal fun onWarningContainerColor(): Color = onWarningContainerColor(MaterialTheme.colorScheme.background.luminance() < 0.5f)

/** Both Compose and RemoteViews use this exact scheme, including Android's wallpaper palette. */
internal fun resolveWeShirtColorScheme(
    context: Context,
    appearance: String?,
    palette: String?,
    systemDark: Boolean = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES,
): ColorScheme {
    val dark = isWeShirtDark(appearance, systemDark)
    val selected = normalizePalette(palette)
    return if (selected == "dynamic" && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        buildWeShirtStaticColorScheme(dark, selected)
    }
}

internal fun buildWeShirtStaticColorScheme(dark: Boolean, palette: String?): ColorScheme {
    val selected = normalizePalette(palette)
    val seed = when (selected) {
        "green" -> Color(0xFF28765D)
        "purple" -> Color(0xFF7452B0)
        else -> Color(0xFF2965D9)
    }
    return if (dark) {
        val primary = lerp(seed, Color.White, .55f)
        val container = lerp(Color(0xFF10141C), seed, .42f)
        darkColorScheme(
            primary = primary,
            onPrimary = lerp(Color.Black, seed, .20f),
            primaryContainer = container,
            onPrimaryContainer = lerp(primary, Color.White, .38f),
            secondary = lerp(Color(0xFFB6C2D9), seed, .28f),
            onSecondary = Color(0xFF141B26),
            secondaryContainer = lerp(Color(0xFF171D29), seed, .25f),
            onSecondaryContainer = Color(0xFFEDF1F9),
            tertiary = warningAccentColor(dark = true),
            onTertiary = Color(0xFF3E2400),
            tertiaryContainer = warningContainerColor(dark = true),
            onTertiaryContainer = onWarningContainerColor(dark = true),
            background = Color(0xFF10141C),
            surface = Color(0xFF171D29),
            onSurface = Color(0xFFEAEFF8),
            surfaceVariant = lerp(Color(0xFF262E3F), seed, .08f),
            onSurfaceVariant = Color(0xFFB8C2D4),
            surfaceContainerLowest = Color(0xFF0C1017),
            surfaceContainerLow = lerp(Color(0xFF141923), seed, .04f),
            surfaceContainer = lerp(Color(0xFF19202D), seed, .06f),
            surfaceContainerHigh = lerp(Color(0xFF212938), seed, .08f),
            surfaceContainerHighest = lerp(Color(0xFF2A3345), seed, .10f),
            outline = Color(0xFF6B778D),
            outlineVariant = Color(0xFF333D50),
        )
    } else {
        val tinted = lerp(seed, Color.White, .85f)
        val ink = lerp(seed, Color.Black, .55f)
        lightColorScheme(
            primary = seed,
            onPrimary = Color.White,
            primaryContainer = tinted,
            onPrimaryContainer = ink,
            secondary = lerp(Color(0xFF4F5D75), seed, .25f),
            onSecondary = Color.White,
            secondaryContainer = lerp(seed, Color.White, .90f),
            onSecondaryContainer = ink,
            tertiary = warningAccentColor(dark = false),
            onTertiary = Color.White,
            tertiaryContainer = warningContainerColor(dark = false),
            onTertiaryContainer = onWarningContainerColor(dark = false),
            background = Color(0xFFF6F8FD),
            surface = Color(0xFFFDFBFF),
            onSurface = Color(0xFF171C26),
            surfaceVariant = lerp(Color(0xFFE7ECF5), seed, .06f),
            onSurfaceVariant = Color(0xFF4F596B),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = lerp(Color(0xFFF3F6FC), seed, .03f),
            surfaceContainer = lerp(Color(0xFFEDF1F9), seed, .04f),
            surfaceContainerHigh = lerp(Color(0xFFE6ECF6), seed, .06f),
            surfaceContainerHighest = lerp(Color(0xFFDFE6F2), seed, .08f),
            outline = Color(0xFF758095),
            outlineVariant = Color(0xFFD2DAE8),
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
