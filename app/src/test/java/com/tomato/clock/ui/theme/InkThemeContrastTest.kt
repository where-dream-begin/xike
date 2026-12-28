package com.tomato.clock.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** 夜读深色对比度守门：正文 ≥ 7:1（AAA），次要文字 / 语义小字 ≥ 4.5:1（AA）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InkThemeContrastTest {

    private fun contrast(fg: Color, bg: Color): Double {
        val lighter = max(fg.luminance(), bg.luminance()).toDouble()
        val darker = min(fg.luminance(), bg.luminance()).toDouble()
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun assertMin(label: String, fg: Color, bg: Color, min: Double) {
        val ratio = contrast(fg, bg)
        assertTrue(String.format(Locale.US, "%s 对比度 %.2f < %.1f", label, ratio, min), ratio >= min)
    }

    @Test fun darkBodyTextIsAAA() {
        assertMin("onBackground/background", InkDark.onBackground, InkDark.background, 7.0)
        assertMin("onSurface/surface", InkDark.onSurface, InkDark.surface, 7.0)
        assertMin("onPrimaryContainer/primaryContainer", InkDark.onPrimaryContainer, InkDark.primaryContainer, 7.0)
    }

    @Test fun darkSecondaryTextIsAA() {
        assertMin("onSurfaceVariant/background", InkDark.onSurfaceVariant, InkDark.background, 4.5)
        assertMin("onSurfaceVariant/surface", InkDark.onSurfaceVariant, InkDark.surface, 4.5)
        assertMin("onSurfaceVariant/surfaceVariant", InkDark.onSurfaceVariant, InkDark.surfaceVariant, 4.5)
    }

    @Test fun darkActionsAndStatusRolesAreAA() {
        assertMin("onPrimary/primary", InkDark.onPrimary, InkDark.primary, 4.5)
        assertMin("onSecondary/secondary", InkDark.onSecondary, InkDark.secondary, 4.5)
        assertMin("onTertiary/tertiary", InkDark.onTertiary, InkDark.tertiary, 4.5)
        assertMin("onError/error", InkDark.onError, InkDark.error, 4.5)
        assertMin("onErrorContainer/errorContainer", InkDark.onErrorContainer, InkDark.errorContainer, 4.5)
        assertMin("secondary/background", InkDark.secondary, InkDark.background, 4.5)
        assertMin("tertiary/background", InkDark.tertiary, InkDark.background, 4.5)
        assertMin("error/background", InkDark.error, InkDark.background, 4.5)
    }

    @Test fun darkTagsAndNoticesAreAA() {
        val soft = listOf(
            "Accent" to (InkDarkExtra.accent to InkDarkExtra.accentSoft),
            "Success" to (InkDarkExtra.success to InkDarkExtra.successSoft),
            "Warning" to (InkDarkExtra.warning to InkDarkExtra.warningSoft),
            "Danger" to (InkDarkExtra.danger to InkDarkExtra.dangerSoft),
            "Info" to (InkDarkExtra.info to InkDarkExtra.infoSoft),
        )
        soft.forEach { (name, colors) ->
            assertMin("$name/soft", colors.first, colors.second, 4.5)
            assertMin("$name on background", colors.first, InkDark.background, 4.5)
            assertMin("notice body on $name soft", InkDark.onSurface, colors.second, 7.0)
        }
    }
}
