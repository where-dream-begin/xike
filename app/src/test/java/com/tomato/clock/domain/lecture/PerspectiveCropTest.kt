package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.26：四角透视矫正的纯规则（拖拽限制、输出尺寸、凸四边形校验）。 */
class PerspectiveCropTest {

    @Test
    fun dragKeepsCornerInsideImageAndAwayFromNeighbors() {
        val start = PerspectiveCorners.fromBox(CropBox(0.1f, 0.1f, 0.9f, 0.9f))
        // 左上角往右下猛拖：不能越过其余三个角
        val moved = PerspectiveCrop.drag(start, 0, 1.5f, 1.5f)
        assertTrue(moved.tlX > start.tlX)
        assertTrue(moved.tlY > start.tlY)
        assertTrue(moved.tlX < moved.trX)
        assertTrue(moved.tlY < moved.blY)
        // 往左上猛拖：不能出界
        val lean = PerspectiveCrop.drag(start, 0, -5f, -5f)
        assertEquals(0f, lean.tlX, 0.0001f)
        assertEquals(0f, lean.tlY, 0.0001f)
    }

    @Test
    fun outputSizeHonoursMaxSideAndAspect() {
        val quad = PerspectiveCorners.fromBox(CropBox(0.25f, 0.25f, 0.75f, 0.75f))
        val (w, h) = PerspectiveCrop.outputSize(quad, sourceWidth = 4000, sourceHeight = 3000, maxSide = 2048)
        // 只有 2000×1500，未超过上限，不放大
        assertEquals(2000, w)
        assertEquals(1500, h)

        // 整图 4000×3000 超过上限：长边压到 2048 并保持比例
        val full = PerspectiveCrop.outputSize(PerspectiveCorners.FULL, 4000, 3000, 2048)
        assertEquals(2048, maxOf(full.first, full.second))
        assertTrue(kotlin.math.abs(full.first.toFloat() / full.second - 4f / 3f) < 0.02f)

        val small = PerspectiveCrop.outputSize(PerspectiveCorners.FULL, 800, 600, 2048)
        assertEquals(800 to 600, small)
    }

    @Test
    fun rejectsDegenerateOrConvexViolatingQuad() {
        assertFalse(PerspectiveCrop.isUsable(PerspectiveCorners(0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f)))
        // 蝴蝶形自交（左上→右下→右上→左下）
        assertFalse(PerspectiveCrop.isUsable(PerspectiveCorners(0f, 0f, 1f, 1f, 1f, 0f, 0f, 1f)))
        assertTrue(PerspectiveCrop.isUsable(PerspectiveCorners.FULL))
        // 轻微倾斜的合法四边形
        assertTrue(PerspectiveCrop.isUsable(PerspectiveCorners(0.12f, 0.10f, 0.92f, 0.16f, 0.88f, 0.90f, 0.08f, 0.84f)))
    }
}
