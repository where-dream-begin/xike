package com.tomato.clock.domain.goal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 能力负反馈单测：完成率/耗时 → 能力分与时长修正 */
class AbilityFeedbackTest {

    @Test
    fun `全部按时完成且更快时能力分上调且时长缩短`() {
        val outcomes = listOf(
            TaskOutcome(60, 40, true),
            TaskOutcome(60, 45, true),
            TaskOutcome(30, 20, true)
        )
        val r = AbilityFeedback.evaluate(baseScore = 60, outcomes = outcomes)
        assertTrue(r.delta in 1..5)
        assertEquals(60 + r.delta, r.newScore)
        assertTrue(r.correctionFactor < 1f)
        assertTrue(AbilityFeedback.correctedMinutes(60, r.correctionFactor) < 60)
    }

    @Test
    fun `全部未完成且拖慢时能力分下调且时长放大`() {
        val outcomes = listOf(
            TaskOutcome(30, 60, false),
            TaskOutcome(40, 60, false)
        )
        val r = AbilityFeedback.evaluate(baseScore = 70, outcomes = outcomes)
        assertTrue(r.delta < 0)
        assertEquals(70 + r.delta, r.newScore)
        assertTrue(r.correctionFactor > 1f)
    }

    @Test
    fun `单日调整不超过正负五且分数钳制在0到100`() {
        val great = List(10) { TaskOutcome(60, 10, true) }
        val up = AbilityFeedback.evaluate(baseScore = 98, outcomes = great)
        assertTrue(up.delta <= 5)
        assertEquals(100, up.newScore)

        val bad = List(10) { TaskOutcome(10, 25, false) }
        val down = AbilityFeedback.evaluate(baseScore = 2, outcomes = bad)
        assertTrue(down.delta >= -5)
        assertEquals(0, down.newScore)
    }

    @Test
    fun `无任务时能力分不变`() {
        val r = AbilityFeedback.evaluate(baseScore = 55, outcomes = emptyList())
        assertEquals(55, r.newScore)
        assertEquals(0, r.delta)
        assertEquals(1f, r.correctionFactor)
    }

    @Test
    fun `修正分钟钳制在五到四百八`() {
        assertEquals(5, AbilityFeedback.correctedMinutes(1, 1f))
        assertEquals(480, AbilityFeedback.correctedMinutes(480, 2f))
        assertEquals(90, AbilityFeedback.correctedMinutes(60, 1.5f))
    }
}
