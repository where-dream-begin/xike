package com.tomato.clock.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ColorMatrixColorFilter
import androidx.compose.ui.graphics.Paint

/**
 * 0.4.47：本应用内护眼效果——全屏灰度（饱和度 0）+ 降亮度 + 可选轻微降对比度。
 * 用 saveLayer + ColorMatrixColorFilter 覆盖整个 Compose 根布局，兼容 API 26+。
 * 只影响本应用窗口；其他应用由 EyeCareAccessibilityService 的悬浮灰层处理。
 */
@Composable
fun Modifier.eyeCareGrayscale(enabled: Boolean, reduceContrast: Boolean): Modifier {
    if (!enabled) return this
    val matrix = remember(reduceContrast) { eyeCareColorMatrix(reduceContrast) }
    return this.drawWithContent {
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
        drawContent()
        drawContext.canvas.restore()
    }
}

/**
 * 灰度 + 降亮度矩阵：
 *  - 亮度权重 0.299 / 0.587 / 0.114 得到灰度值；
 *  - dim = 0.88（整体压暗约 12%）；
 *  - 降低对比度时围绕中点 128 压缩到 0.85 倍。
 */
fun eyeCareColorMatrix(reduceContrast: Boolean): ColorMatrix {
    val contrast = if (reduceContrast) 0.85f else 1.0f
    val dim = 0.88f
    val scale = contrast * dim
    val offset = 128f * (1f - contrast) * dim
    return ColorMatrix(
        floatArrayOf(
            0.299f * scale, 0.587f * scale, 0.114f * scale, 0f, offset,
            0.299f * scale, 0.587f * scale, 0.114f * scale, 0f, offset,
            0.299f * scale, 0.587f * scale, 0.114f * scale, 0f, offset,
            0f, 0f, 0f, 1f, 0f
        )
    )
}
