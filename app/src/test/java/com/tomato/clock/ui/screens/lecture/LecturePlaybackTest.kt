package com.tomato.clock.ui.screens.lecture

import com.tomato.clock.domain.lecture.LectureStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 讲题播放器的时间轴纯函数：时长估算 / 进度夹值 / 可视化可渲染判断 */
class LecturePlaybackTest {

    private fun step(seconds: Int, narration: String = "这是一段旁白") =
        LectureStep(title = "t", narration = narration, estimatedSeconds = seconds)

    @Test
    fun durationTakesLargerOfEstimateAndNarrationLength() {
        // 22 秒估算更大
        assertEquals(22_000L, lectureStepDurationMs(step(22, "先别急着算。")))
        // 长旁白按 190ms/字估算更大（100 字 = 19s，且至少 4s）
        assertEquals(19_000L, lectureStepDurationMs(step(4, "字".repeat(100))))
        // 上限 90 秒，下限 4 秒
        assertEquals(90_000L, lectureStepDurationMs(step(120, "字".repeat(100))))
        assertEquals(90_000L, lectureStepDurationMs(step(20, "字".repeat(1000))))
        assertEquals(4_000L, lectureStepDurationMs(step(1, "")))
    }

    @Test
    fun progressIsClampedAndSafeForZeroDuration() {
        assertEquals(0f, lectureProgress(0L, 10_000L))
        assertEquals(0.5f, lectureProgress(5_000L, 10_000L))
        assertEquals(1f, lectureProgress(12_000L, 10_000L))
        assertEquals(0f, lectureProgress(-100L, 10_000L))
        assertEquals(1f, lectureProgress(100L, 0L))
    }

    @Test
    fun renderableVisualsRejectMissingOrMalformedData() {
        assertFalse(canRenderLectureVisual(com.tomato.clock.domain.lecture.LectureVisual()))
        assertFalse(canRenderLectureVisual(com.tomato.clock.domain.lecture.LectureVisual(type = "graph", expression = "")))
        assertTrue(canRenderLectureVisual(com.tomato.clock.domain.lecture.LectureVisual(type = "graph", expression = "x^2")))
        assertFalse(canRenderLectureVisual(com.tomato.clock.domain.lecture.LectureVisual(type = "geometry")))
        assertFalse(canRenderLectureVisual(com.tomato.clock.domain.lecture.LectureVisual(type = "bars")))
        assertFalse(canRenderLectureVisual(com.tomato.clock.domain.lecture.LectureVisual(type = "unknown")))
    }
}
