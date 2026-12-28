package com.tomato.clock.domain.goal

import com.tomato.clock.domain.goal.MasteryFeedback.AnswerResult
import com.tomato.clock.domain.goal.MasteryFeedback.SelfReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 v9：自评降权 + 客观信号校准 */
class MasteryFeedbackTest {

    @Test
    fun selfReportIsDowngraded() {
        assertEquals(4, SelfReport.PROFICIENT.masteryDelta)
        assertEquals(1, SelfReport.AVERAGE.masteryDelta)
        assertEquals(-3, SelfReport.WEAK.masteryDelta)
        // 旧版「熟练」是 +6，新版权重必须更小，避免自评膨胀
        assertTrue(SelfReport.PROFICIENT.masteryDelta < 6)
    }

    @Test
    fun correctAnswerOutweighsWrong() {
        val good = MasteryFeedback.fromSelfTest(SelfReport.AVERAGE, AnswerResult.CORRECT)
        val bad = MasteryFeedback.fromSelfTest(SelfReport.AVERAGE, AnswerResult.WRONG)
        assertTrue(good > bad)
        assertEquals(4, good)
        assertEquals(-1, bad)
    }

    @Test
    fun skippedAnswerKeepsSelfReportOnly() {
        assertEquals(1, MasteryFeedback.fromSelfTest(SelfReport.AVERAGE, AnswerResult.SKIPPED))
    }

    @Test
    fun focusDeviationPenalizesOvertime() {
        assertEquals(-2, MasteryFeedback.focusDeviationDelta(50, 25))   // 2 倍超时
        assertEquals(1, MasteryFeedback.focusDeviationDelta(10, 25))    // 明显提前
        assertEquals(0, MasteryFeedback.focusDeviationDelta(25, 25))    // 吻合
        assertEquals(0, MasteryFeedback.focusDeviationDelta(10, 0))     // 无预估不判断
    }

    @Test
    fun combineClampsExtremeFeedback() {
        assertEquals(8, MasteryFeedback.combine(6, 6))
        assertEquals(-8, MasteryFeedback.combine(-6, -6))
    }

    @Test
    fun selfReportPlusOvertimeCanCancel() {
        // 自评熟练（+4），但实际耗时 2 倍（-2）→ 净 +2，而不是 +4
        assertEquals(2, MasteryFeedback.fromFocus(SelfReport.PROFICIENT, 50, 25))
    }

    @Test
    fun focusMinutesUsesClosedSessionsAndPlannedForOpenOnes() {
        val sessions = listOf(
            Triple(0L, 25 * 60_000L, 25),          // 闭环 25 分钟
            Triple(0L, null, 30)                   // 未闭环按计划 30 分钟
        )
        assertEquals(55, MasteryFeedback.focusMinutes(sessions, 1_000L))
    }
}
