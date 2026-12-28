package com.tomato.clock.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* 墨刻 Inkwell 主题：design/inkwell/tokens.css 的 Compose 落地。
   暖白纸、近黑墨、一点朱砂；宋体标题、黑体控件；圆角几乎是方的。 */

internal val InkLight = lightColorScheme(
    primary = Color(0xFF1B1915),                 // 主色就是墨：主按钮、选中、当前页
    onPrimary = Color(0xFFFBF8F2),               // 墨底上的字
    primaryContainer = Color(0xFFE9E3D5),        // 墨的浅底：选中的选项
    onPrimaryContainer = Color(0xFF1B1915),
    secondary = Color(0xFFB3341C),               // 一点朱砂：点缀
    onSecondary = Color(0xFFFBF8F2),
    secondaryContainer = Color(0xFFF4E2DA),      // 朱砂浅底
    onSecondaryContainer = Color(0xFF7A2413),
    tertiary = Color(0xFF2E6B4A),                // 松绿
    onTertiary = Color(0xFFFBF8F2),
    error = Color(0xFFA0263F),                   // 胭脂：出错、删除
    onError = Color(0xFFFBF8F2),
    errorContainer = Color(0xFFF5E1E3),
    onErrorContainer = Color(0xFF7A1B2C),
    background = Color(0xFFF5F1E8),              // 暖白的纸
    onBackground = Color(0xFF1B1915),            // 墨
    surface = Color(0xFFFBF8F2),                 // 表面：输入框、弹窗、卡片
    onSurface = Color(0xFF1B1915),
    surfaceVariant = Color(0xFFECE6D9),          // 次表面：按语、表头、分段槽
    onSurfaceVariant = Color(0xFF67604F),        // 淡墨：次要文字
    outline = Color(0xFF8F856F),                 // 控件边
    outlineVariant = Color(0xFFDCD4C3),          // 细线分隔
    inverseSurface = Color(0xFF1B1915),
    inverseOnSurface = Color(0xFFF5F1E8),
    inversePrimary = Color(0xFFE57A5F),
    scrim = Color(0x851B1915),                   // 浮层遮罩 52%
    surfaceContainerLowest = Color(0xFFFFFDF9),
    surfaceContainerLow = Color(0xFFFBF8F2),
    surfaceContainer = Color(0xFFFBF8F2),
    surfaceContainerHigh = Color(0xFFECE6D9),
    surfaceContainerHighest = Color(0xFFECE6D9),
)

/* 夜读（深色）2026-12-26 调色：把原来的近黑 #141310 抬成暖炭灰，纸面与卡面拉开一档；
   米色字略收亮、朱砂/松绿/赭黄/胭脂都降饱和，仍然守住正文 ≥ 7:1、小字 ≥ 4.5:1。
   主按钮不再是刺眼的亮米白，而是磨砂月白 #D2C9B7；深色下字反成暖墨。 */
internal val InkDark = darkColorScheme(
    primary = Color(0xFFD2C9B7),                 // 月白：比旧 #E4DDCF 柔一档，深底上不刺眼
    onPrimary = Color(0xFF211E18),
    primaryContainer = Color(0xFF343029),
    onPrimaryContainer = Color(0xFFE5DED1),
    secondary = Color(0xFFD18D78),               // 褪火朱砂：降饱和的珊瑚色
    onSecondary = Color(0xFF2A1510),
    secondaryContainer = Color(0xFF3A2822),
    onSecondaryContainer = Color(0xFFEFD8CE),
    tertiary = Color(0xFF99B9A5),                // 松绿 / 鼠尾草绿
    onTertiary = Color(0xFF13251B),
    error = Color(0xFFE29AA5),                   // 胭脂：玫瑰灰，不再是荧光粉
    onError = Color(0xFF2B1216),
    errorContainer = Color(0xFF3A2429),
    onErrorContainer = Color(0xFFF2CBD1),
    background = Color(0xFF1B1A17),              // 暖炭灰，非纯黑
    onBackground = Color(0xFFE3DCCF),
    surface = Color(0xFF24221E),
    onSurface = Color(0xFFE3DCCF),
    surfaceVariant = Color(0xFF2E2B25),
    onSurfaceVariant = Color(0xFFB3AA9A),        // 淡墨提亮：对 surface 6.9:1
    outline = Color(0xFF80776A),
    outlineVariant = Color(0xFF3C3830),
    inverseSurface = Color(0xFFE3DCCF),
    inverseOnSurface = Color(0xFF1B1A17),
    inversePrimary = Color(0xFFA4503A),
    scrim = Color(0x9E000000),                   // 浮层遮罩仍 62%
    surfaceContainerLowest = Color(0xFF171612),
    surfaceContainerLow = Color(0xFF201E1A),
    surfaceContainer = Color(0xFF24221E),
    surfaceContainerHigh = Color(0xFF2E2B25),
    surfaceContainerHighest = Color(0xFF38342D),
)

/**
 * 墨刻补充语义色：M3 colorScheme 没有标签 / 告知条 / 预算条要用的那几档，
 * 由 TomatoTheme 统一通过 CompositionLocal 下发，深色时切换为夜读版本（不再用浅色纸面的色块）。
 */
@Immutable
data class InkExtraColors(
    val accent: Color,
    val accentSoft: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val warningFill: Color,
    val danger: Color,
    val dangerSoft: Color,
    val info: Color,
    val infoSoft: Color,
    val highlight: Color,
    val meterMid: Color,
    val meterPale: Color,
)

internal val InkLightExtra = InkExtraColors(
    accent = Color(0xFFB3341C),
    accentSoft = Color(0xFFF4E2DA),
    success = Color(0xFF2E6B4A),
    successSoft = Color(0xFFE3EDE3),
    warning = Color(0xFF8A5B10),
    warningSoft = Color(0xFFF4E9CF),
    warningFill = Color(0xFFC99A3A),
    danger = Color(0xFFA0263F),
    dangerSoft = Color(0xFFF5E1E3),
    info = Color(0xFF2F4F7A),
    infoSoft = Color(0xFFE2E8F0),
    highlight = Color(0xFFF2E3A6),
    meterMid = Color(0xFF4A443A),
    meterPale = Color(0xFFC5BBA8),
)

internal val InkDarkExtra = InkExtraColors(
    accent = Color(0xFFD18D78),
    accentSoft = Color(0xFF3A2822),
    success = Color(0xFF99B9A5),
    successSoft = Color(0xFF1F2D25),
    warning = Color(0xFFD5B17B),
    warningSoft = Color(0xFF322B1E),
    warningFill = Color(0xFFB18F58),             // 暗色预算条：降低黄铜色的亮度与饱和度
    danger = Color(0xFFE299A4),
    dangerSoft = Color(0xFF3A2429),
    info = Color(0xFF9CB4D0),
    infoSoft = Color(0xFF222B36),
    highlight = Color(0xFF4A422B),
    meterMid = Color(0xFFA8997F),
    meterPale = Color(0xFF7B7365),
)

internal val LocalInkExtra = staticCompositionLocalOf { InkLightExtra }

/* 字号阶梯 tokens.css：界面 15、正文 17、标题 20→64；标题与大数字用宋体，界面用黑体 */
private val InkTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 64.sp, lineHeight = 72.sp),
    displayMedium = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 48.sp, lineHeight = 56.sp),
    displaySmall = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 38.sp, lineHeight = 46.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 24.sp, letterSpacing = 0.2.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 28.sp, letterSpacing = 0.3.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 25.sp, letterSpacing = 0.3.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp),
)

/* 圆角：2026-12-26 UI 统一到液态玻璃，改为圆润弧角（对话/待办/看板同一套） */
private val InkShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/** 全局按钮形状：胶囊，与 GlassPillButton / GlassPrimaryButton 一致 */
val InkButtonShape = RoundedCornerShape(50)

@Composable
fun TomatoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalInkExtra provides if (darkTheme) InkDarkExtra else InkLightExtra) {
        MaterialTheme(
            colorScheme = if (darkTheme) InkDark else InkLight,
            typography = InkTypography,
            shapes = InkShapes,
            content = content
        )
    }
}
