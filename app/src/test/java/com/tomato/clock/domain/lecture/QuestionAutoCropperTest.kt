package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionAutoCropperTest {

    @Test
    fun uniformImageReturnsFullBox() {
        val lum = IntArray(100 * 80) { 240 }
        assertEquals(CropBox.FULL, QuestionAutoCropper.detect(lum, 100, 80))
    }

    @Test
    fun tinyOrMismatchedInputReturnsFullBox() {
        assertEquals(CropBox.FULL, QuestionAutoCropper.detect(IntArray(10), 1, 10))
        assertEquals(CropBox.FULL, QuestionAutoCropper.detect(IntArray(10), 10, 10))
    }

    @Test
    fun whitePaperWithDarkQuestionBlockDetectsContentWithPadding() {
        val w = 200
        val h = 200
        val lum = IntArray(w * h) { 245 }
        for (y in 60..130) for (x in 40..140) lum[y * w + x] = 20
        val box = QuestionAutoCropper.detect(lum, w, h)
        assertEquals(0.17f, box.left, 0.02f)
        assertEquals(0.27f, box.top, 0.02f)
        assertEquals(0.735f, box.right, 0.02f)
        assertEquals(0.685f, box.bottom, 0.02f)
        assertTrue(box.width < 0.75f && box.height < 0.6f)
    }

    @Test
    fun darkBackgroundWithBrightTextDetectsContent() {
        val w = 160
        val h = 120
        val lum = IntArray(w * h) { 12 }
        for (y in 40..80) for (x in 30..120) lum[y * w + x] = 230
        val box = QuestionAutoCropper.detect(lum, w, h)
        assertTrue(box.left in 0.1f..0.2f)
        assertTrue(box.right in 0.74f..0.82f)
        assertTrue(box.top in 0.25f..0.38f)
        assertTrue(box.bottom in 0.62f..0.78f)
    }

    @Test
    fun contentFillingAlmostWholeImageReturnsFullBox() {
        val lum = IntArray(100 * 100) { x -> if (x % 100 in 1..98) 20 else 245 }
        assertEquals(CropBox.FULL, QuestionAutoCropper.detect(lum, 100, 100))
    }

    @Test
    fun cropBoxClampedKeepsMinimumSpanAndBounds() {
        val tiny = CropBox(0.9f, 0.9f, 0.95f, 0.95f).clamped()
        assertEquals(CropBox.MIN_SPAN, tiny.width, 0.0001f)
        assertEquals(CropBox.MIN_SPAN, tiny.height, 0.0001f)
        assertTrue(tiny.right <= 1f && tiny.bottom <= 1f)
        val out = CropBox(-2f, -3f, 5f, 6f).clamped()
        assertEquals(CropBox.FULL, out)
    }
}
