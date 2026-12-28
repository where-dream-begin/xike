package com.tomato.clock.domain.dashboard

import com.tomato.clock.data.db.BudgetEntryEntity
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.SleepLogEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 015 T5：聚合纯函数单测（spec §6 用例要求 ≥7） */
class DashboardAggregatorTest {

    private val todayStart = 1_700_000_000_000L
    private val day = 86_400_000L

    private fun session(startedAt: Long, endedAt: Long?, completed: Boolean) =
        PomodoroSessionEntity(
            id = 0, todoId = null, startedAt = startedAt, endedAt = endedAt,
            plannedMinutes = 25, completed = completed
        )

    private fun sleep(sleepAt: Long, wakeAt: Long?) =
        SleepLogEntity(id = 0, sleepAt = sleepAt, wakeAt = wakeAt, quality = 3)

    private fun entry(amountCents: Long, isExpense: Boolean, category: String, spentAt: Long) =
        BudgetEntryEntity(
            id = 0, amountCents = amountCents, isExpense = isExpense,
            category = category, note = "", spentAt = spentAt
        )

    @Test
    fun focusBars7_alwaysSevenDays() {
        val bars = DashboardAggregator.focusBars7(emptyList(), todayStart)
        assertEquals(7, bars.size)
        assertEquals(todayStart - 6 * day, bars.first().dayStartMillis)
        assertEquals(todayStart, bars.last().dayStartMillis)
        assertTrue(bars.all { it.minutes == 0 })
    }

    @Test
    fun focusBars7_completedOnly() {
        val sessions = listOf(
            session(todayStart + 3_600_000, todayStart + 3_600_000 + 50 * 60_000, completed = true),
            session(todayStart + 7_200_000, todayStart + 7_200_000 + 30 * 60_000, completed = false)
        )
        val bars = DashboardAggregator.focusBars7(sessions, todayStart)
        assertEquals(50, bars.last().minutes)
        assertEquals(0, bars.first().minutes)
    }

    @Test
    fun focusBars7_dayBoundaries() {
        val sessions = listOf(
            session(todayStart, todayStart + 10 * 60_000, completed = true),
            session(todayStart - 1, todayStart - 1 + 10 * 60_000, completed = true)
        )
        val bars = DashboardAggregator.focusBars7(sessions, todayStart)
        assertEquals(10, bars[6].minutes)  // startedAt 恰为今日 0 点 → 今日
        assertEquals(10, bars[5].minutes)  // 早 1ms → 昨日
    }

    @Test
    fun sleepLine7_skipsMissingDays() {
        val logs = listOf(
            sleep(todayStart - 2 * day + 1_000, todayStart - 2 * day + 8 * 3_600_000),
            sleep(todayStart - 4 * day, todayStart - 4 * day + 7 * 3_600_000),
            sleep(todayStart, todayStart + 6 * 3_600_000),
            sleep(todayStart - day, null)  // 打开记录（未起床）不计
        )
        val line = DashboardAggregator.sleepLine7(logs, todayStart)
        assertEquals(3, line.size)
        assertTrue(line.none { it.dayStartMillis == todayStart - day })
        assertEquals(todayStart - 4 * day, line.first().dayStartMillis)
        assertEquals(7.0, line.first().hours, 0.001)
        assertEquals(8.0, line[1].hours, 0.001)
        assertEquals(6.0, line.last().hours, 0.001)
    }

    @Test
    fun budgetBars_sortedAndMerged() {
        val entries = listOf(
            entry(3000, true, "餐饮", todayStart),
            entry(2000, true, "餐饮", todayStart),
            entry(1000, true, "交通", todayStart),
            entry(500, true, "", todayStart),
            entry(9999, false, "工资", todayStart)
        )
        val bars = DashboardAggregator.budgetBars(entries, todayStart, todayStart + day)
        assertEquals(3, bars.size)
        assertEquals("餐饮", bars[0].category)
        assertEquals(5000L, bars[0].amountCents)
        assertEquals("交通", bars[1].category)
        assertEquals("未分类", bars[2].category)
    }

    @Test
    fun weekPomodoroCount_boundary() {
        val sessions = listOf(
            session(todayStart, null, completed = true),
            session(todayStart - 6 * day, null, completed = true),
            session(todayStart - 7 * day, null, completed = true),
            session(todayStart - 2 * day, null, completed = false)
        )
        assertEquals(2, DashboardAggregator.weekPomodoroCount(sessions, todayStart))
    }

    @Test
    fun monthExpense_excludesIncomeAndRange() {
        val monthStart = todayStart
        val monthEnd = todayStart + 30 * day
        val entries = listOf(
            entry(1000, true, "餐饮", monthStart),
            entry(2000, true, "餐饮", monthEnd - 1),
            entry(500, true, "餐饮", monthEnd),
            entry(400, false, "收入", monthStart),
            entry(300, true, "餐饮", monthStart - 1)
        )
        assertEquals(3000L, DashboardAggregator.monthExpense(entries, monthStart, monthEnd))
    }

    // —— 墨刻看板：三率 / 学科排行 / 月范围（UI 改版新增聚合） ——

    private fun todo(id: Long, subject: String, status: Int = 2, createdAt: Long = todayStart) =
        com.tomato.clock.data.db.TodoEntity(
            id = id, title = "t$id", subject = subject, detail = "", priority = 2,
            estimatedMinutes = 30, startTime = null, status = status, aiGenerated = false,
            sortWeight = 0.0, createdAt = createdAt, updatedAt = createdAt,
            completedAt = if (status == 2) createdAt else null
        )

    private fun sessionOf(todoId: Long?, startedAt: Long, completed: Boolean, minutes: Int = 25) =
        PomodoroSessionEntity(
            id = 0, todoId = todoId, startedAt = startedAt,
            endedAt = startedAt + minutes * 60_000L, plannedMinutes = minutes, completed = completed
        )

    @Test
    fun focusRangeMinutes_onlyCompletedInRange() {
        val sessions = listOf(
            sessionOf(null, todayStart, true, 25),
            sessionOf(null, todayStart + day, true, 50),
            sessionOf(null, todayStart + 2 * day, false, 25)
        )
        assertEquals(75, DashboardAggregator.focusRangeMinutes(sessions, todayStart, todayStart + 2 * day))
        assertEquals(2, DashboardAggregator.pomodoroCountInRange(sessions, todayStart, todayStart + 2 * day))
    }

    @Test
    fun monthFocusBuckets_onlyUntilToday() {
        val monthStart = todayStart
        val sessions = listOf(
            sessionOf(null, monthStart + 1_000, true, 25),
            sessionOf(null, monthStart + 8 * day, true, 50),
            sessionOf(null, monthStart + 20 * day, true, 50)
        )
        val buckets = DashboardAggregator.monthFocusBuckets(sessions, monthStart, monthStart + 10 * day)
        assertEquals(2, buckets.size)
        assertEquals(25, buckets[0].minutes)
        assertEquals(50, buckets[1].minutes)
        assertEquals(monthStart + 7 * day, buckets[1].dayStartMillis)
    }

    @Test
    fun subjectRanking_groupsBySubjectAndSorts() {
        val todos = listOf(todo(1, "数学"), todo(2, ""), todo(3, "英语"))
        val sessions = listOf(
            sessionOf(1, todayStart, true, 25),
            sessionOf(2, todayStart, true, 40),
            sessionOf(null, todayStart, true, 15),
            sessionOf(99, todayStart, true, 10),
            sessionOf(3, todayStart, false, 25)
        )
        val rank = DashboardAggregator.subjectRanking(sessions, todos, todayStart, todayStart + day)
        assertEquals(listOf("未分类", "数学", "自由专注"), rank.map { it.subject })
        assertEquals(50, rank[0].minutes)  // todo2(subject空) + todo99(不存在) 都归未分类
        assertEquals(2, rank[0].pomodoros)
        assertEquals(25, rank[1].minutes)
        assertEquals(15, rank[2].minutes)
    }

    @Test
    fun completionRates_math() {
        val sessions = listOf(
            sessionOf(null, todayStart, true),
            sessionOf(null, todayStart, true),
            sessionOf(null, todayStart, false)
        )
        assertEquals(66, DashboardAggregator.pomodoroCompletionRate(sessions, todayStart, todayStart + day))
        assertEquals(0, DashboardAggregator.pomodoroCompletionRate(emptyList(), todayStart, todayStart + day))
        val todos = listOf(todo(1, "a", 2), todo(2, "a", 0))
        assertEquals(50, DashboardAggregator.todoCompletionRate(todos, todayStart, todayStart + day))
        assertEquals(0, DashboardAggregator.todoCompletionRate(emptyList(), todayStart, todayStart + day))
    }

    @Test
    fun sleepGoalRate_countsClosedInGoalBand() {
        val logs = listOf(
            sleep(todayStart, todayStart + 8 * 3_600_000L),
            sleep(todayStart + day, todayStart + day + 6 * 3_600_000L),
            sleep(todayStart + 2 * day, null)
        )
        assertEquals(50, DashboardAggregator.sleepGoalRate(logs, todayStart, todayStart + 3 * day))
        assertEquals(0, DashboardAggregator.sleepGoalRate(emptyList(), todayStart, todayStart + day))
    }
}