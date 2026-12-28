package com.tomato.clock.domain.lecture

/**
 * 0.4.17：题目图片裁剪框，坐标是相对整图的 0..1 比例（left/top 左上，right/bottom 右下）。
 * 纯数据，UI 拖动、自动识别与最终裁剪都用同一套归一化坐标。
 */
data class CropBox(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    /** 收敛到 [0,1] 且保证宽高不小于 [MIN_SPAN]，避免裁出 0 像素或越界。 */
    fun clamped(): CropBox {
        var l = left.coerceIn(0f, 1f)
        var t = top.coerceIn(0f, 1f)
        var r = right.coerceIn(0f, 1f)
        var b = bottom.coerceIn(0f, 1f)
        if (r - l < MIN_SPAN) {
            val center = ((l + r) / 2f).coerceIn(MIN_SPAN / 2f, 1f - MIN_SPAN / 2f)
            l = center - MIN_SPAN / 2f
            r = center + MIN_SPAN / 2f
        }
        if (b - t < MIN_SPAN) {
            val center = ((t + b) / 2f).coerceIn(MIN_SPAN / 2f, 1f - MIN_SPAN / 2f)
            t = center - MIN_SPAN / 2f
            b = center + MIN_SPAN / 2f
        }
        return CropBox(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), r.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    companion object {
        const val MIN_SPAN = 0.08f
        val FULL = CropBox(0f, 0f, 1f, 1f)
    }
}

/**
 * 0.4.17：题目图片自动预裁框——从亮度网格里找「与背景亮度差异明显」的内容包围盒，
 * 再留一圈窄边距。纯函数不依赖 Android Bitmap，可单测；识别不到或内容铺满整图时退回整图。
 */
object QuestionAutoCropper {

    /**
     * @param luminance 按行存储的灰度值（0..255），长度至少 width*height
     * @param threshold 与背景亮度差超过该值视为内容（默认 26，能过滤纸面纹理与轻微阴影）
     * @param paddingRatio 内容框四周留白，按短边比例（默认 3%）
     */
    fun detect(
        luminance: IntArray,
        width: Int,
        height: Int,
        threshold: Int = 26,
        paddingRatio: Float = 0.03f
    ): CropBox {
        if (width < 2 || height < 2 || luminance.size < width * height) return CropBox.FULL
        val bg = dominantLuminance(luminance, width, height)
        val rowHits = IntArray(height)
        val colHits = IntArray(width)
        var totalHits = 0
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                if (kotlin.math.abs(luminance[rowOffset + x] - bg) > threshold) {
                    rowHits[y]++
                    colHits[x]++
                    totalHits++
                }
            }
        }
        if (totalHits == 0) return CropBox.FULL
        // 过滤零星噪点：一行 / 一列至少要有少量内容像素才算数，避免一个灰尘点把框撑满
        val minRowHits = maxOf(2, width / 120)
        val minColHits = maxOf(2, height / 120)
        var top = -1
        var bottom = -1
        for (y in 0 until height) {
            if (rowHits[y] >= minRowHits) {
                if (top < 0) top = y
                bottom = y
            }
        }
        var left = -1
        var right = -1
        for (x in 0 until width) {
            if (colHits[x] >= minColHits) {
                if (left < 0) left = x
                right = x
            }
        }
        if (top < 0 || left < 0 || bottom < 0 || right < 0) return CropBox.FULL
        // 内容几乎铺满整图：没有裁剪价值，直接给整图（少一层放大损失）
        val contentW = right - left + 1
        val contentH = bottom - top + 1
        if (contentW >= width * 0.94f && contentH >= height * 0.94f) return CropBox.FULL
        if (contentW * contentH < width * height * 0.01f) return CropBox.FULL
        val pad = (minOf(width, height) * paddingRatio.coerceIn(0f, 0.15f)).toInt().coerceAtLeast(1)
        val l = (left - pad).coerceAtLeast(0)
        val t = (top - pad).coerceAtLeast(0)
        val r = (right + 1 + pad).coerceAtMost(width)
        val b = (bottom + 1 + pad).coerceAtMost(height)
        return CropBox(l.toFloat() / width, t.toFloat() / height, r.toFloat() / width, b.toFloat() / height).clamped()
    }

    /** 背景亮度：对全图按 8 级分桶取众数（纸张/界面底色天然占多数像素）。 */
    private fun dominantLuminance(luminance: IntArray, width: Int, height: Int): Int {
        val buckets = IntArray(32)
        val step = maxOf(1, (width * height) / 40_000)
        var i = 0
        val total = width * height
        while (i < total) {
            val v = luminance[i].coerceIn(0, 255)
            buckets[v / 8]++
            i += step
        }
        var best = 0
        for (k in buckets.indices) if (buckets[k] > buckets[best]) best = k
        return best * 8 + 4
    }
}
