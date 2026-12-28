package com.tomato.clock.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * 液态玻璃（AI 对话专用）令牌：与墨刻夜读 / 暖白纸同一血缘。
 * 半透明面板叠在 [LiquidGlassBackdrop] 的暖色光晕上，顶缘一道细高光。
 * 注意：面板色带 alpha，对比度按实际叠在背景上的颜色计算（见 LiquidGlassContrastTest）。
 */
@Immutable
data class GlassPalette(
    val isDark: Boolean,
    val panelTop: Color,
    val panelBottom: Color,
    val strongTop: Color,
    val strongBottom: Color,
    /** 对话输入舱折射玻璃：比 strong 更暗 / 更透，让背后模糊的对话内容透出；对比度按最亮气泡合成验 */
    val refractionTop: Color,
    val refractionBottom: Color,
    val edgeTop: Color,
    val edgeBottom: Color,
    val chipFill: Color,
    val chipBorder: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val accentTop: Color,
    val accentBottom: Color,
    val onAccent: Color,
    val userTop: Color,
    val userBottom: Color,
    val userInk: Color,
    val glowA: Color,
    val glowB: Color,
    val glowC: Color,
    val codeFill: Color,
    val scrim: Color,
)

internal val GlassDark = GlassPalette(
    isDark = true,
    panelTop = Color(0xD13B372F),          // 半透明烟色玻璃：上缘稍亮
    panelBottom = Color(0xDB282620),
    strongTop = Color(0xE0433F35),         // 输入舱 / 主要卡片
    strongBottom = Color(0xE62C2923),
    refractionTop = Color(0xD1211E19),     // α .82：隔模糊背景，最亮用户气泡下 muted/accent 仍 ≥4.5
    refractionBottom = Color(0xDB1B1915),  // α .86
    edgeTop = Color(0x59F7E7CE),           // 顶缘一道受光细线
    edgeBottom = Color(0x14E3D4BA),
    chipFill = Color(0x14FFFFFF),
    chipBorder = Color(0x26FFF2D9),
    text = Color(0xFFE3DCCF),
    muted = Color(0xFFB3AA9A),
    accent = Color(0xFFD8A08A),
    accentTop = Color(0xFFE3A892),
    accentBottom = Color(0xFFCB8570),
    onAccent = Color(0xFF25130F),
    userTop = Color(0xFFD7CEBB),
    userBottom = Color(0xFFC7BBA5),
    userInk = Color(0xFF26231D),
    glowA = Color(0x42C5715A),              // 右上：褪火朱砂的柔光
    glowB = Color(0x2EBD9558),              // 左中：赭石暖光
    glowC = Color(0x24547E6A),              // 右下：一点松绿
    codeFill = Color(0x12FFFFFF),
    scrim = Color(0xB3000000),
)

internal val GlassLight = GlassPalette(
    isDark = false,
    panelTop = Color(0xD6FFFFFF),           // 奶白磨砂玻璃
    panelBottom = Color(0xA8FFF7E8),
    strongTop = Color(0xE6FFFFFF),
    strongBottom = Color(0xD1FAF1E0),
    refractionTop = Color(0xD9FFFFFF),        // α .85：折射玻璃（深色气泡下仍够亮）
    refractionBottom = Color(0xE6FAF1E0),     // α .90
    edgeTop = Color(0xCCFFFFFF),
    edgeBottom = Color(0x40A8936D),
    chipFill = Color(0x8CFFFFFF),
    chipBorder = Color(0x408F856F),
    text = Color(0xFF1B1915),
    muted = Color(0xFF5E5748),
    accent = Color(0xFFA93A24),
    accentTop = Color(0xFFBF4B33),
    accentBottom = Color(0xFFA92D17),
    onAccent = Color(0xFFFFF7EE),
    userTop = Color(0xFF2B2620),
    userBottom = Color(0xFF1B1915),
    userInk = Color(0xFFFBF8F2),
    glowA = Color(0x4DD68A6E),
    glowB = Color(0x4DDBB879),
    glowC = Color(0x406FA58D),
    codeFill = Color(0x101B1915),
    scrim = Color(0x661B1915),
)

/** 按当前 MaterialTheme 背景明暗取玻璃令牌（与 TomatoTheme 的 darkTheme 判定一致）。 */
@Composable
@ReadOnlyComposable
fun rememberGlassPalette(): GlassPalette =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) GlassDark else GlassLight
