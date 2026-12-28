package com.tomato.clock.domain.goal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** 2026-12-27 目标规划器纯函数单测：能力测评兜底 / 时长建议 / 每日上限 / 剩余重排 */
class GoalPlannerTest {

    private val day = 86_400_000L

    private fun baseDate(): Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 27, 9, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun `本地测评题难度严格递增且有五道`() {
        val qs = GoalPlanner.localQuestions("通过英语六级")
        assertEquals(5, qs.size)
        for (i in 1 until qs.size) assertTrue(qs[i].level > qs[i - 1].level)
    }

    @Test
    fun `本地评估分数在区间内且总时长下限三百`() {
        val answers = listOf(ProbeAnswer(1, "q1", "我大概了解一些基础概念并做过少量练习"))
        val a = GoalPlanner.localAssess(answers)
        assertTrue(a.currentScore in 20..80)
        assertEquals(100, a.targetScore)
        assertTrue(a.estimatedTotalMinutes >= 300)
    }

    @Test
    fun `每日分钟建议不超过240且为30的倍数`() {
        val now = baseDate()
        val daily = GoalPlanner.suggestDailyMinutes(1200, now, now + 4 * day)
        assertTrue(daily in 30..240)
        assertEquals(0, daily % 30)
    }

    @Test
    fun `建议截止日期不早于今天且按每日上限收敛`() {
        val now = baseDate()
        val deadline = GoalPlanner.suggestDeadline(600, 60, now)
        assertTrue(deadline >= GoalPlanner.startOfDay(now))
        val days = GoalPlanner.remainingDays(now, deadline)
        assertEquals(10, days)
    }

    @Test
    fun `每日上限归一后除单项超限外不超预算`() {
        val now = baseDate()
        val todos = (0 until 6).map {
            PlannedTodo(
                title = "任务$it", estimatedMinutes = 50,
                startAt = null, priority = 2, difficulty = 2
            )
        }
        val normalized = GoalPlanner.normalizeDailyCap(todos, 120, null, now)
        val perDay = normalized.groupBy { it.dayOffset }.mapValues { e -> e.value.sumOf { it.estimatedMinutes } }
        perDay.forEach { (_, minutes) -> assertTrue(minutes <= 120) }
        // 6 × 50 分钟 / 每天 120 → 至少 3 天
        assertTrue(normalized.maxOf { it.dayOffset } >= 2)
    }

    @Test
    fun `剩余重排从今天开始逐日填充且不超过每日预算`() {
        val now = baseDate()
        val remaining = listOf(1L to 40, 2L to 40, 3L to 40, 4L to 40)
        val map = GoalPlanner.replanRemaining(remaining, 80, null, now)
        assertEquals(4, map.size)
        val dayBase = GoalPlanner.startOfDay(now)
        assertEquals(dayBase, map[1L])
        assertEquals(dayBase + 40 * 60_000L, map[2L])
        assertEquals(dayBase + day, map[3L])
        assertEquals(dayBase + day + 40 * 60_000L, map[4L])
    }

    @Test
    fun `构建每日计划会聚合知识点`() {
        val now = baseDate()
        val todos = listOf(
            PlannedTodo("a", 30, now, 2, 2, knowledgePoint = "知识点A", dayOffset = 0),
            PlannedTodo("b", 20, now + 30_000, 2, 2, knowledgePoint = "知识点B", dayOffset = 0),
            PlannedTodo("c", 40, now + day, 2, 2, knowledgePoint = "知识点C", dayOffset = 1)
        )
        val days = GoalPlanner.buildDays(todos, 60)
        assertEquals(2, days.size)
        assertEquals(listOf("知识点A", "知识点B"), days[0].knowledgePoints)
        assertTrue(days[0].milestone.isNotBlank())
    }

    @Test
    fun `知识点名做归一化模糊匹配`() {
        val names = listOf("动态规划基础", "贪心算法")
        assertEquals("动态规划基础", GoalPlanner.matchKnowledgeName("动态规划 基础", names))
        assertEquals("贪心算法", GoalPlanner.matchKnowledgeName("贪心算法（进阶）", names))
        assertEquals(null, GoalPlanner.matchKnowledgeName("图论最短路", names))
    }

    @Test
    fun `归一化知识点会回写规范名称`() {
        val knowledge = listOf(KnowledgePoint("递归与回溯", 60))
        val todos = listOf(
            PlannedTodo("a", 30, null, 2, 2, knowledgePoint = "递归 回溯"),
            PlannedTodo("b", 30, null, 2, 2, knowledgePoint = "动态规划")
        )
        val out = GoalPlanner.normalizeKnowledgeNames(todos, knowledge)
        assertEquals("递归与回溯", out[0].knowledgePoint)
        assertEquals("动态规划", out[1].knowledgePoint)
    }
}
