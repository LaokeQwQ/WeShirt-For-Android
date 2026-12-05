package com.laoke.weshirt.ui

import androidx.compose.animation.core.Spring
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.laoke.weshirt.data.LaundryTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class ThemeAndMotionTest {
    private fun contrastRatio(first: Color, second: Color): Float {
        val l1 = first.luminance()
        val l2 = second.luminance()
        return (max(l1, l2) + 0.05f) / (min(l1, l2) + 0.05f)
    }

    @Test fun staticThemesPreserveWidgetContractAndTonalSurfaceHierarchy() {
        val seeds = mapOf(
            "blue" to Color(0xFF2965D9),
            "green" to Color(0xFF28765D),
            "purple" to Color(0xFF7452B0),
        )
        for ((palette, seed) in seeds) {
            val light = buildWeShirtStaticColorScheme(dark = false, palette = palette)
            assertEquals(seed, light.primary)
            assertEquals(Color(0xFFF6F8FD), light.background)
            assertTrue(light.surfaceContainerLowest.luminance() > light.surfaceContainerLow.luminance())
            assertTrue(light.surfaceContainerLow.luminance() > light.surfaceContainer.luminance())
            assertTrue(light.surfaceContainer.luminance() > light.surfaceContainerHigh.luminance())
            assertTrue(light.surfaceContainerHigh.luminance() > light.surfaceContainerHighest.luminance())
            assertTrue("Light warning container contrast", contrastRatio(light.onTertiaryContainer, light.tertiaryContainer) >= 4.5f)
            assertTrue("Light warning accent on surface", contrastRatio(light.tertiary, light.surface) >= 4.5f)

            val dark = buildWeShirtStaticColorScheme(dark = true, palette = palette)
            assertEquals(lerp(seed, Color.White, .55f), dark.primary)
            assertEquals(Color(0xFF10141C), dark.background)
            assertTrue(dark.surfaceContainerLowest.luminance() < dark.surfaceContainerLow.luminance())
            assertTrue(dark.surfaceContainerLow.luminance() < dark.surfaceContainer.luminance())
            assertTrue(dark.surfaceContainer.luminance() < dark.surfaceContainerHigh.luminance())
            assertTrue(dark.surfaceContainerHigh.luminance() < dark.surfaceContainerHighest.luminance())
            assertTrue("Dark warning container contrast", contrastRatio(dark.onTertiaryContainer, dark.tertiaryContainer) >= 4.5f)
            assertTrue("Dark warning accent on surface", contrastRatio(dark.tertiary, dark.surface) >= 4.5f)
        }
    }

    @Test fun warningColorHelpersKeepAccessibleContrastInBothAppearances() {
        assertTrue(contrastRatio(onWarningContainerColor(false), warningContainerColor(false)) >= 4.5f)
        assertTrue(contrastRatio(onWarningContainerColor(true), warningContainerColor(true)) >= 4.5f)
        assertTrue(contrastRatio(warningAccentColor(false), Color(0xFFFDFBFF)) >= 4.5f)
        assertTrue(contrastRatio(warningAccentColor(true), Color(0xFF171D29)) >= 4.5f)
    }

    @Test fun motionTokensStayFiniteSnappyAndNonBouncy() {
        assertTrue(UiMotion.FastMs in 100..200)
        assertTrue(UiMotion.StandardMs in (UiMotion.FastMs + 1)..260)
        assertTrue(UiMotion.TransitionMs in (UiMotion.StandardMs + 1)..300)
        assertEquals(Spring.DampingRatioNoBouncy, UiMotion.snappySpring<Float>().dampingRatio, 0.0001f)
    }

    @Test fun laundryTaskProgressRespectsServerClockBoundsAndUnknownDuration() {
        val now = 10_000_000L
        val base = LaundryTask("t", "m", "洗衣机", "washer", endAt = now + 15 * 60_000L, done = false, "", false, false, false)
        assertNull(laundryTaskProgress(base, now))
        assertNull(laundryTaskProgress(base.copy(endAt = null, startAt = now - 60_000L), now))

        val half = base.copy(startAt = now - 15 * 60_000L)
        assertEquals(0.5f, laundryTaskProgress(half, now)!!, 0.001f)

        val skewed = base.copy(startAt = now - 15 * 60_000L, clockOffsetMs = 6 * 60_000L)
        assertEquals(0.7f, laundryTaskProgress(skewed, now)!!, 0.001f)

        val fromMinutes = base.copy(minutes = 30)
        assertEquals(0.5f, laundryTaskProgress(fromMinutes, now)!!, 0.001f)

        val early = base.copy(startAt = now + 60_000L)
        assertEquals(0.02f, laundryTaskProgress(early, now)!!, 0.001f)

        assertEquals(1f, laundryTaskProgress(base.copy(done = true), now)!!, 0.001f)
        assertEquals(1f, laundryTaskProgress(base.copy(completionConfirmed = true), now)!!, 0.001f)
    }
}
