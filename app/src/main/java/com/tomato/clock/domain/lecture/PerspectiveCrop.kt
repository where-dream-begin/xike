package com.tomato.clock.domain.lecture

/**
 * 0.4.26：四角透视矫正框（归一化 0..1，顺序固定：左上、右上、右下、左下）。
 * 手机斜拍试卷/书页时，只做矩形裁剪无法消除透视与弯折，这里允许四点自由拖拽后用透视变换拉正。
 */
data class PerspectiveCorners(
    val tlX: Float = 0f, val tlY: Float = 0f,
    val trX: Float = 1f, val trY: Float = 0f,
    val brX: Float = 1f, val brY: Float = 1f,
    val blX: Float = 0f, val blY: Float = 1f
) {
    /** 8 个 float：tl、tr、br、bl（可直接喂给 Matrix.setPolyToPoly）。 */
    fun toPoints(): FloatArray = floatArrayOf(tlX, tlY, trX, trY, brX, brY, blX, blY)

    fun withPoint(index: Int, x: Float, y: Float): PerspectiveCorners = when (index) {
        0 -> copy(tlX = x, tlY = y)
        1 -> copy(trX = x, trY = y)
        2 -> copy(brX = x, brY = y)
        else -> copy(blX = x, blY = y)
    }

    companion object {
        val FULL = PerspectiveCorners()
        fun fromBox(box: CropBox): PerspectiveCorners = PerspectiveCorners(
            tlX = box.left, tlY = box.top,
            trX = box.right, trY = box.top,
            brX = box.right, brY = box.bottom,
            blX = box.left, blY = box.bottom
        )
    }
}

/** 四角透视矫正的纯规则（不依赖 Android / Compose，便于单测）。 */
object PerspectiveCrop {
    private const val MIN_SPAN = 0.06f
    private const val MAX_SIDE = 4096

    /** 拖动第 [index] 个角：限制在 [0,1] 内，并与相邻角保持最小间距，避免拖成退化的线/自交。 */
    fun drag(corners: PerspectiveCorners, index: Int, dx: Float, dy: Float): PerspectiveCorners {
        val p = corners.toPoints()
        val i = index.coerceIn(0, 3)
        var x = (p[i * 2] + dx).coerceIn(0f, 1f)
        var y = (p[i * 2 + 1] + dy).coerceIn(0f, 1f)
        val leftLimit: Float
        val rightLimit: Float
        val topLimit: Float
        val bottomLimit: Float
        when (i) {
            // 每个角只约束与它水平相邻 / 垂直相邻的两个角，保证四边形不退化成线
            0 -> {
                leftLimit = 0f; rightLimit = p[2] - MIN_SPAN
                topLimit = 0f; bottomLimit = p[7] - MIN_SPAN
            }
            1 -> {
                leftLimit = p[0] + MIN_SPAN; rightLimit = 1f
                topLimit = 0f; bottomLimit = p[5] - MIN_SPAN
            }
            2 -> {
                leftLimit = p[6] + MIN_SPAN; rightLimit = 1f
                topLimit = p[3] + MIN_SPAN; bottomLimit = 1f
            }
            else -> {
                leftLimit = 0f; rightLimit = p[4] - MIN_SPAN
                topLimit = p[1] + MIN_SPAN; bottomLimit = 1f
            }
        }
        x = if (leftLimit <= rightLimit) x.coerceIn(leftLimit, rightLimit) else (leftLimit + rightLimit) / 2f
        y = if (topLimit <= bottomLimit) y.coerceIn(topLimit, bottomLimit) else (topLimit + bottomLimit) / 2f
        return corners.withPoint(i, x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
    }

    /**
     * 透视矫正后的输出尺寸：按四边形上下边宽与左右边高的较大值估算，保持接近原始比例，
     * 长边限制到 [maxSide]（默认 2048），公式小字与上下标能保住细节。
     */
    fun outputSize(
        corners: PerspectiveCorners,
        sourceWidth: Int,
        sourceHeight: Int,
        maxSide: Int = 2048
    ): Pair<Int, Int> {
        val w = sourceWidth.coerceAtLeast(1).toFloat()
        val h = sourceHeight.coerceAtLeast(1).toFloat()
        val tlX = corners.tlX * w; val tlY = corners.tlY * h
        val trX = corners.trX * w; val trY = corners.trY * h
        val brX = corners.brX * w; val brY = corners.brY * h
        val blX = corners.blX * w; val blY = corners.blY * h
        val width = maxOf(distance(tlX, tlY, trX, trY), distance(blX, blY, brX, brY))
        val height = maxOf(distance(tlX, tlY, blX, blY), distance(trX, trY, brX, brY))
        val limit = maxSide.coerceIn(64, MAX_SIDE).toFloat()
        val scale = if (maxOf(width, height) > limit) limit / maxOf(width, height) else 1f
        return (width * scale).toInt().coerceAtLeast(32) to (height * scale).toInt().coerceAtLeast(32)
    }

    /** 四边形是否可用：面积足够且为凸四边形（凹/自交会让透视矩阵退化）。 */
    fun isUsable(corners: PerspectiveCorners): Boolean {
        val p = corners.toPoints()
        var area = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            area += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1]
        }
        if (kotlin.math.abs(area) / 2f < 0.004f) return false
        // 相邻边叉积同号 = 凸
        var sign = 0
        for (i in 0 until 4) {
            val a = i * 2
            val b = ((i + 1) % 4) * 2
            val c = ((i + 2) % 4) * 2
            val cross = (p[b] - p[a]) * (p[c + 1] - p[b + 1]) - (p[b + 1] - p[a + 1]) * (p[c] - p[b])
            val s = if (cross > 0f) 1 else if (cross < 0f) -1 else 0
            if (s == 0) return false
            if (sign == 0) sign = s else if (sign != s) return false
        }
        return true
    }

    private fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}
