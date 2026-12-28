package com.tomato.clock.ui.screens.lecture

import com.tomato.clock.domain.lecture.CropBox
import org.junit.Assert.assertEquals
import org.junit.Test

class LectureCropDragTest {

    @Test
    fun dragBottomRightCornerGrowsToImageEdgeAndStops() {
        val moved = applyCropDrag(CropBox(0.2f, 0.2f, 0.6f, 0.6f), CropDrag.BOTTOM_RIGHT, 1f, 1f)
        assertEquals(0.2f, moved.left, 0.0001f)
        assertEquals(0.2f, moved.top, 0.0001f)
        assertEquals(1f, moved.right, 0.0001f)
        assertEquals(1f, moved.bottom, 0.0001f)
    }

    @Test
    fun dragLeftEdgeCannotCrossRightMinusMinimumSpan() {
        val moved = applyCropDrag(CropBox(0.2f, 0.2f, 0.6f, 0.6f), CropDrag.LEFT, 0.9f, 0f)
        assertEquals(0.6f - CropBox.MIN_SPAN, moved.left, 0.0001f)
        assertEquals(0.6f, moved.right, 0.0001f)
    }

    @Test
    fun dragTopEdgeCannotCrossTopBoundary() {
        val moved = applyCropDrag(CropBox(0.2f, 0.3f, 0.8f, 0.7f), CropDrag.TOP, 0f, -1f)
        assertEquals(0f, moved.top, 0.0001f)
        assertEquals(0.7f, moved.bottom, 0.0001f)
        assertEquals(0.7f, moved.height, 0.0001f)
    }

    @Test
    fun moveKeepsSizeAndStaysInsideImage() {
        val moved = applyCropDrag(CropBox(0.1f, 0.1f, 0.5f, 0.5f), CropDrag.MOVE, 1f, -1f)
        assertEquals(0.6f, moved.left, 0.0001f)
        assertEquals(0f, moved.top, 0.0001f)
        assertEquals(1f, moved.right, 0.0001f)
        assertEquals(0.4f, moved.bottom, 0.0001f)
        assertEquals(0.4f, moved.width, 0.0001f)
        assertEquals(0.4f, moved.height, 0.0001f)
    }
}
