package com.tomato.clock.domain.analyze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 011 T7：本地规则分类纯函数单测（spec §6 用例要求 ≥7） */
class StatusClassifierTest {

    @Test
    fun highEfficiency() {
        val (label, score) = StatusClassifier.classify(4, 150, 0, 480)
        assertEquals("高效专注", label)
        assertEquals(100, score)  // 45 + 35 + 20 = 100 钳制后 ≤100
    }

    @Test
    fun stableProgress() {
        val (label, _) = StatusClassifier.classify(2, 80, 0, null)
        assertEquals("稳定推进", label)
    }

    @Test
    fun fluctuating() {
        val (label, _) = StatusClassifier.classify(1, 40, 0, null)
        assertEquals("状态波动", label)
    }

    @Test
    fun exhausted() {
        val (label, _) = StatusClassifier.classify(0, 50, 0, null)
        assertEquals("疲惫低效", label)
    }

    @Test
    fun observe() {
        val (label, score) = StatusClassifier.classify(0, 0, 0, null)
        assertEquals("待观察", label)
        assertEquals(0, score)
    }

    @Test
    fun sleepScoring() {
        assertEquals(0, StatusClassifier.scoreOf(0, 0, null))
        assertEquals(20, StatusClassifier.scoreOf(0, 0, 420))
        assertEquals(5, StatusClassifier.scoreOf(0, 0, 300))
    }

    @Test
    fun scoreClamped() {
        val (_, score) = StatusClassifier.classify(99, 999, 0, 480)
        assertTrue(score <= 100)
        assertEquals(100, score)
    }
}
