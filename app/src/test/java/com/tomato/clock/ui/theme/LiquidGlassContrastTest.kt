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

/**
 * 液态玻璃对比度守门：半透明面板先按实际叠在背景上的颜色合成，再验文字。
 * 正文 / 主要文字 ≥ 7:1，次要 / 小字与按钮字 ≥ 4.5:1。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiquidGlassContrastTest {

    private fun contrast(fg: Color, bg: Color): Double {
        val lighter = max(fg.luminance(), bg.luminance()).toDouble()
        val darker = min(fg.luminance(), bg.luminance()).toDouble()
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun assertMin(label: String, fg: Color, bg: Color, min: Double) {
        val ratio = contrast(fg, bg)
        assertTrue(String.format(Locale.US, "%s 对比度 %.2f < %.1f", label, ratio, min), ratio >= min)
    }

    /** 把带 alpha 的前景色叠到不透明背景上，得到实际看到的颜色。 */
    private fun over(fg: Color, bg: Color): Color {
        val a = fg.alpha
        return Color(
            red = fg.red * a + bg.red * (1f - a),
            green = fg.green * a + bg.green * (1f - a),
            blue = fg.blue * a + bg.blue * (1f - a),
            alpha = 1f
        )
    }

    private fun checkSurfaces(p: GlassPalette, named: String) {
        val bg = if (p.isDark) InkDark.background else InkLight.background
        val surfaces = listOf(
            "panelTop" to p.panelTop,
            "panelBottom" to p.panelBottom,
            "strongTop" to p.strongTop,
            "strongBottom" to p.strongBottom
        )
        surfaces.forEach { (name, fill) ->
            val effective = over(fill, bg)
            assertMin("$named $name text", p.text, effective, 7.0)
            assertMin("$named $name muted", p.muted, effective, 4.5)
            assertMin("$named $name accent", p.accent, effective, 4.5)
        }
        assertMin("$named text/background", p.text, bg, 7.0)
        assertMin("$named muted/background", p.muted, bg, 4.5)
        assertMin("$named accent/background", p.accent, bg, 4.5)
        assertMin("$named onAccent/accentTop", p.onAccent, p.accentTop, 4.5)
        assertMin("$named onAccent/accentBottom", p.onAccent, p.accentBottom, 4.5)
        assertMin("$named userInk/userTop", p.userInk, p.userTop, 4.5)
        assertMin("$named userInk/userBottom", p.userInk, p.userBottom, 4.5)
    }

    @Test
    fun darkGlassSurfacesKeepTextReadable() {
        checkSurfaces(GlassDark, "dark")
        // 光晕最亮处（glowA 的中心色）也不能把正文/次要文字压到阈值以下
        val glow = over(GlassDark.glowA, InkDark.background)
        assertMin("dark glow text", GlassDark.text, glow, 7.0)
        assertMin("dark glow muted", GlassDark.muted, glow, 4.5)
    }

    @Test
    fun lightGlassSurfacesKeepTextReadable() {
        checkSurfaces(GlassLight, "light")
        val glow = over(GlassLight.glowA, InkLight.background)
        assertMin("light glow text", GlassLight.text, glow, 7.0)
        assertMin("light glow muted", GlassLight.muted, glow, 4.5)
    }

    @Test
    fun darkBadgesStayReadableOnTheLightestGlassEdge() {
        val strongEdge = over(GlassDark.strongTop, InkDark.background)
        val badgeBg = over(Color.Black.copy(alpha = 0.22f), strongEdge)
        listOf(
            "Accent" to InkDarkExtra.accent,
            "Info" to InkDarkExtra.info,
            "Warning" to InkDarkExtra.warning,
            "Success" to InkDarkExtra.success,
            "Danger" to InkDarkExtra.danger
        ).forEach { (name, tone) -> assertMin("dark badge $name", tone, badgeBg, 4.5) }
    }

    @Test
    fun activePillTextUsesReadableBodyInk() {
        val darkEdge = over(GlassDark.strongTop, InkDark.background)
        val darkActive = over(GlassDark.accent.copy(alpha = 0.16f), darkEdge)
        assertMin("dark active pill text", GlassDark.text, darkActive, 4.5)
        val lightEdge = over(GlassLight.strongBottom, InkLight.background)
        val lightActive = over(GlassLight.accent.copy(alpha = 0.16f), lightEdge)
        assertMin("light active pill text", GlassLight.text, lightActive, 4.5)
    }

    @Test
    fun glassTokensStayTranslucentWithOpaqueGlows() {
        assertTrue("深色面板应半透明", GlassDark.panelTop.alpha < 1f && GlassDark.strongTop.alpha < 1f)
        assertTrue("浅色面板应半透明", GlassLight.panelTop.alpha < 1f && GlassLight.strongTop.alpha < 1f)
        assertTrue("光晕中心色应自带 alpha", GlassDark.glowA.alpha > 0f && GlassDark.glowA.alpha < 1f)
        assertTrue("浅色光晕应更淡", GlassLight.glowA.alpha <= 0.35f)
    }

    /** 待办液态玻璃：优先级中（warning）与次要文字在顶缘最亮的玻璃面也需 ≥4.5:1。 */
    @Test
    fun todoGlassWarningAndMutedStayReadable() {
        listOf("dark" to GlassDark to InkDarkExtra, "light" to GlassLight to InkLightExtra).forEach { entry ->
            val (named, p) = entry.first
            val extra = entry.second
            val bg = if (p.isDark) InkDark.background else InkLight.background
            listOf("panelTop" to p.panelTop, "panelBottom" to p.panelBottom, "strongTop" to p.strongTop, "strongBottom" to p.strongBottom).forEach { (name, fill) ->
                val effective = over(fill, bg)
                assertMin("$named todo $name warning", extra.warning, effective, 4.5)
                assertMin("$named todo $name muted", p.muted, effective, 4.5)
            }
        }
    }

    /** 输入舱折射玻璃：背后是最亮用户气泡（模糊后）时，正文 / 次要 / 胶囊 / placeholder 仍达标。 */
    @Test
    fun refractiveComposerGlassStaysReadableOverWorstCaseBubble() {
        val darkSurfaces = listOf(
            over(GlassDark.refractionTop, Color(0xFFD7CEBB)),
            over(GlassDark.refractionBottom, Color(0xFFC7BBA5))
        )
        darkSurfaces.forEach { bg ->
            assertMin("dark refract text", GlassDark.text, bg, 7.0)
            assertMin("dark refract muted", GlassDark.muted, bg, 4.5)
            assertMin("dark refract accent", GlassDark.accent, bg, 4.5)
            assertMin("dark refract chip text", GlassDark.text, over(GlassDark.chipFill, bg), 4.5)
            assertMin("dark refract active text", GlassDark.text, over(GlassDark.accent.copy(alpha = 0.16f), bg), 4.5)
            assertMin("dark refract placeholder", over(GlassDark.text.copy(alpha = 0.88f), bg), bg, 4.5)
        }
        val lightSurfaces = listOf(
            over(GlassLight.refractionTop, Color(0xFF2B2620)),
            over(GlassLight.refractionBottom, Color(0xFF1B1915))
        )
        lightSurfaces.forEach { bg ->
            assertMin("light refract text", GlassLight.text, bg, 7.0)
            assertMin("light refract muted", GlassLight.muted, bg, 4.5)
            assertMin("light refract accent", GlassLight.accent, bg, 4.5)
            assertMin("light refract chip text", GlassLight.text, over(GlassLight.chipFill, bg), 4.5)
            assertMin("light refract active text", GlassLight.text, over(GlassLight.accent.copy(alpha = 0.16f), bg), 4.5)
            assertMin("light refract placeholder", over(GlassLight.text.copy(alpha = 0.88f), bg), bg, 4.5)
        }
    }
}
