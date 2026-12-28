package com.tomato.clock.domain.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 022 T6 FourQuestionsTest（四问快照纯函数） */
class FourQuestionsTest {

    private val now = 1_768_642_800_000L
    private val day = 86_400_000L

    @Test fun withActiveGoalAndRisk_fillsAllFourAnswers() {
        val state = UserStateJson(
            goalState = GoalStateJson(active = 2, nearestDeadlineDays = 9, atRisk = listOf("二级C")),
            todoState = TodoStateJson(done7d = 12),
            performance = PerformanceStateJson(weakPoints = listOf("指针运算", "长难句"), strongPoints = listOf("词汇"))
        )
        val q = FourQuestions.build(state, nearestDeadlineAt = now + 9 * day, remainingTodos = 5, now = now)
        assertTrue(q.whereAmI.contains("正在推进 2 个目标"))
        assertTrue(q.whereAmI.contains("5 项待办"))
        assertTrue(q.whereAmI.contains("近7日已完成 12 项"))
        assertTrue(q.howFar.contains("还有 9 天"))
        assertTrue(q.howFar.contains("二级C"))
        assertTrue(q.nextAction.contains("二级C"))
        assertTrue(q.whatLearned.contains("薄弱点：指针运算、长难句。"))
        assertTrue(q.whatLearned.contains("强项：词汇。"))
    }

    @Test fun noGoalWithWeakPoint_guidesNextActionToWeakPoint() {
        val state = UserStateJson(performance = PerformanceStateJson(weakPoints = listOf("指针运算")))
        val q = FourQuestions.build(state, null, remainingTodos = 3, now = now)
        assertEquals("还没有设目标，但手上有 3 项待办。", q.whereAmI)
        assertEquals("暂时没有截止日期，剩下的 3 项待办可以自己排。", q.howFar)
        assertTrue(q.nextAction.contains("指针运算"))
        assertTrue(q.whatLearned.contains("指针运算"))
    }

    @Test fun emptyProfile_providesGentleFirstStep() {
        val q = FourQuestions.build(UserStateJson.empty(), null, remainingTodos = 0, now = now)
        assertEquals("目前没有进行中的目标，待办也已清空。", q.whereAmI)
        assertTrue(q.howFar.contains("暂时没有截止日期"))
        assertTrue(q.nextAction.contains("花 2 分钟"))
        assertTrue(q.whatLearned.contains("还没有足够的学习记录"))
    }

    @Test fun passedDeadline_clampsToZeroDaysAndFallsBack() {
        val q = FourQuestions.build(UserStateJson.empty(), now - 5 * day, remainingTodos = 2, now = now)
        assertEquals("离最近截止还有 0 天，剩 2 项待办。", q.howFar)
        assertTrue(q.nextAction.contains("挑 1 件小事"))
    }

    @Test fun nullDeadline_usesStateNearestDeadlineDays() {
        val state = UserStateJson(goalState = GoalStateJson(active = 1, nearestDeadlineDays = 4))
        val q = FourQuestions.build(state, null, remainingTodos = 4, now = now)
        assertTrue(q.whereAmI.contains("正在推进 1 个目标"))
        assertTrue(q.howFar.contains("还有 4 天"))
    }
}
