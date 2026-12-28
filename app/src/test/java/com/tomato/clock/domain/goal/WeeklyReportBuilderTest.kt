package com.tomato.clock.domain.goal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 v9：学习周报聚合 */
class WeeklyReportBuilderTest {

    private val day = 86_400_000L
    private val weekStart = 1_000_000_000_000L
    private val weekEnd = weekStart + 7 * day

    @Test
    fun completionRateUsesOnlyTasksInsideWeek() {
        val todos = listOf(
            WeeklyReportBuilder.TodoStat(2, 30, weekStart + day, weekStart + day + 45 * 60_000L),
            WeeklyReportBuilder.TodoStat(0, 30, weekStart + 2 * day, null),
            // 不在本周（上周）
            WeeklyReportBuilder.TodoStat(2, 60, weekStart - 3 * day, weekStart - 3 * day + 60 * 60_000L)
        )
        val stats = WeeklyReportBuilder.build(weekStart, weekEnd, todos, emptyList(), emptyList(), 2)
        assertEquals(2, stats.plannedCount)
        assertEquals(1, stats.doneCount)
        assertEquals(50, stats.completionRate)
        assertEquals(60, stats.estimatedMinutes)
        assertEquals(2, stats.replanCount)
    }

    @Test
    fun deviationIsActualMinusEstimated() {
        val todos = listOf(
            WeeklyReportBuilder.TodoStat(2, 30, weekStart, weekStart + 50 * 60_000L)
        )
        val stats = WeeklyReportBuilder.build(weekStart, weekEnd, todos, listOf(25, 25), emptyList(), 0)
        assertEquals(50, stats.actualMinutes)
        assertEquals(30, stats.estimatedMinutes)
        assertEquals(20, stats.deviationMinutes)
        assertEquals(50, stats.focusMinutes)
        assertEquals(2, stats.focusCount)
    }

    @Test
    fun weakPointsAreLowestEffectiveMastery() {
        val now = weekStart + day
        val points = listOf(
            WeeklyReportBuilder.PointStat("函数", 80, 75, now),
            WeeklyReportBuilder.PointStat("递归", 40, 20, now),
            WeeklyReportBuilder.PointStat("装饰器", 60, 30, now)
        )
        val stats = WeeklyReportBuilder.build(weekStart, weekEnd, emptyList(), emptyList(), points, 0)
        assertEquals(listOf("递归", "装饰器"), stats.weakPoints)
        assertEquals((75 + 20 + 30) / 3, stats.avgMastery)
        assertEquals(3, stats.reviewedCount)
    }

    @Test
    fun markdownContainsKeySections() {
        val stats = WeeklyReportBuilder.build(
            weekStart, weekEnd,
            listOf(WeeklyReportBuilder.TodoStat(2, 30, weekStart, weekStart + 20 * 60_000L)),
            listOf(20), emptyList(), 1
        )
        val md = WeeklyReportBuilder.toMarkdown(stats)
        assertTrue(md.contains("学习周报"))
        assertTrue(md.contains("完成率"))
        assertTrue(md.contains("知识点掌握度"))
        assertTrue(md.contains("计划调整"))
    }

    @Test
    fun emptyWeekDoesNotCrash() {
        val stats = WeeklyReportBuilder.build(weekStart, weekEnd, emptyList(), emptyList(), emptyList(), 0)
        assertEquals(0, stats.completionRate)
        assertTrue(WeeklyReportBuilder.toMarkdown(stats).isNotBlank())
    }
}
