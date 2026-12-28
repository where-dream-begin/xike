package com.tomato.clock.domain.goal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 掌握度时间衰减单测：半衰期、边界与单调性 */
class MasteryDecayTest {

    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    @Test
    fun `刚复习过的知识点不衰减`() {
        assertEquals(60, MasteryDecay.effective(60, now - 60_000L, now))
        assertEquals(60, MasteryDecay.effective(60, now, now))
    }

    @Test
    fun `经过一个半衰期约剩一半`() {
        val halfLife = MasteryDecay.halfLifeDays(60)   // 7 + 15 = 22 天
        val days = halfLife.toLong()
        val value = MasteryDecay.effective(60, now - days * day, now)
        assertTrue("期望约 30，实际 $value", value in 28..32)
    }

    @Test
    fun `时间越久有效掌握度越低且不为负`() {
        val a = MasteryDecay.effective(80, now - 10 * day, now)
        val b = MasteryDecay.effective(80, now - 40 * day, now)
        val c = MasteryDecay.effective(80, now - 400 * day, now)
        assertTrue(a > b)
        assertTrue(b >= c)
        assertTrue(c >= 0)
    }

    @Test
    fun `未知复习时间按不衰减处理`() {
        assertEquals(70, MasteryDecay.effective(70, 0L, now))
    }

    @Test
    fun `掌握度越高半衰期越长`() {
        assertTrue(MasteryDecay.halfLifeDays(90) > MasteryDecay.halfLifeDays(40))
        assertTrue(MasteryDecay.halfLifeDays(100) <= 45.0)
    }

    @Test
    fun `衰减超过阈值才标记为已衰减`() {
        assertTrue(MasteryDecay.isDecayed(60, 50))
        assertTrue(!MasteryDecay.isDecayed(60, 59))
    }
}
