package com.tomato.clock.domain.dashboard

import com.tomato.clock.data.db.BudgetEntryEntity
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.SleepLogEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.4.11：看板范围函数（按任意起止范围） */
class DashboardRangeTest {
    private val d = 1_800_000_000_000L
    private val day = 86_400_000L

    @Test fun focusBarsRangeOnlyCountsDaysInRange() {
        val sessions = listOf(
            PomodoroSessionEntity(id = 1, todoId = null, startedAt = d, endedAt = d + 25 * 60_000L, plannedMinutes = 25, completed = true),
            PomodoroSessionEntity(id = 2, todoId = null, startedAt = d - day, endedAt = d - day + 30 * 60_000L, plannedMinutes = 25, completed = true),
            PomodoroSessionEntity(id = 3, todoId = null, startedAt = d + 60_000L, endedAt = d + 60_000L + 10 * 60_000L, plannedMinutes = 25, completed = false)
        )
        val bars = DashboardAggregator.focusBarsRange(sessions, d, d + day)
        assertEquals(1, bars.size)
        assertEquals(25, bars[0].minutes)
    }

    @Test fun expenseInRangeScopesCorrectly() {
        val entries = listOf(
            BudgetEntryEntity(id = 1, amountCents = 1000, isExpense = true, category = "餐饮", note = "", spentAt = d),
            BudgetEntryEntity(id = 2, amountCents = 2000, isExpense = true, category = "餐饮", note = "", spentAt = d - day),
            BudgetEntryEntity(id = 3, amountCents = 500, isExpense = false, category = "工资", note = "", spentAt = d)
        )
        assertEquals(1000L, DashboardAggregator.expenseInRange(entries, d, d + day))
        assertEquals(3000L, DashboardAggregator.expenseInRange(entries, d - day, d + day))
    }

    @Test fun sleepLineRangeScopesByStartAndLimit() {
        val logs = listOf(
            SleepLogEntity(id = 1, sleepAt = d, wakeAt = d + 7 * 3_600_000L, quality = 3),
            SleepLogEntity(id = 2, sleepAt = d - day, wakeAt = d - day + 6 * 3_600_000L, quality = 3)
        )
        val week = DashboardAggregator.sleepLineRange(logs, d, d + day)
        assertEquals(1, week.size)
        assertEquals(d, week[0].dayStartMillis)
        assertEquals(7.0, week[0].hours, 0.001)
        val month = DashboardAggregator.sleepLineRange(logs, d - day, d + day)
        assertEquals(2, month.size)
    }
}
