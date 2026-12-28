package com.tomato.clock.domain.analyze

import com.tomato.clock.data.db.BudgetEntryEntity
import com.tomato.clock.data.db.BudgetPlanEntity
import com.tomato.clock.data.db.CmdAuditEntity
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.SleepLogEntity
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.BudgetRepository
import com.tomato.clock.data.repository.CmdAuditRepository
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.domain.state.FakeStatePomodoroRepository
import com.tomato.clock.domain.state.FakeUserStateRepository
import com.tomato.clock.domain.state.UserStateJson
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** 025 T1：ReviewFactsLoader 只读聚合（015 聚合 + 010 睡眠 + 016 预算 + 022 四问 + 024 审计） */
class ReviewFactsLoaderTest {

    private class FakeSleep(private val logs: List<SleepLogEntity>) : SleepRepository {
        override suspend fun punchSleep(sleepAt: Long): Long = 0L
        override suspend fun punchWake(wakeAt: Long, quality: Int): Boolean = false
        override suspend fun getOpenLog(): SleepLogEntity? = null
        override fun observeRecent(limit: Int): Flow<List<SleepLogEntity>> = flowOf(logs)
        override suspend fun upsertExternal(sleepAt: Long, wakeAt: Long, quality: Int): Boolean = true
    }

    private class FakeBudget(private val expense: Long, private val limit: Long) : BudgetRepository {
        override fun observeEntries(start: Long, end: Long): Flow<List<BudgetEntryEntity>> = flowOf(emptyList())
        override suspend fun sumByType(isExpense: Boolean, start: Long, end: Long): Long = if (isExpense) expense else 0L
        override suspend fun addEntry(amountCents: Long, isExpense: Boolean, category: String, note: String, spentAt: Long): Long = 0L
        override suspend fun updateEntry(entry: BudgetEntryEntity) = Unit
        override suspend fun removeEntry(id: Long) = Unit
        override suspend fun setMonthlyLimit(month: String, monthlyLimitCents: Long, createdAt: Long) = Unit
        override suspend fun getMonthlyPlan(month: String): BudgetPlanEntity? = BudgetPlanEntity(month = month, monthlyLimitCents = limit, createdAt = 0L)
        override fun observeAllPlans(): Flow<List<BudgetPlanEntity>> = flowOf(emptyList())
    }

    private class FakeAudit(private val rows: List<CmdAuditEntity>) : CmdAuditRepository {
        override fun observeRecent(limit: Int): Flow<List<CmdAuditEntity>> = flowOf(rows)
        override suspend fun record(command: String, riskLevel: Int, executed: Boolean, success: Boolean?, durationMs: Long?, now: Long): Long = 0L
    }

    private fun at(hour: Int, minute: Int = 0): Long = Calendar.getInstance().apply {
        set(2026, 11, 26, hour, minute, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun todo(id: Long, title: String, status: Int, completedAt: Long? = null, startTime: Long? = null, goalId: Long? = null) =
        TodoEntity(
            id = id, title = title, subject = "数学", detail = "", priority = 2,
            estimatedMinutes = 25, startTime = startTime, status = status,
            aiGenerated = false, sortWeight = 0.0, createdAt = 1L, updatedAt = 1L,
            completedAt = completedAt, goalId = goalId, parentId = null, progressPercent = 0
        )

    @Test fun collectAggregatesAllFiveSources() = runBlocking {
        val now = at(12)
        val todos = FakeTodoRepository().apply {
            seed(listOf(
                todo(1, "已完成", 2, completedAt = at(10)),
                todo(2, "逾期未做", 0, startTime = now - 3_600_000L, goalId = 42L),
                todo(3, "稍后做", 0, startTime = now + 3_600_000L)
            ))
        }
        val pomo = FakeStatePomodoroRepository().apply {
            seed(listOf(
                PomodoroSessionEntity(id = 1, todoId = 1, startedAt = at(9), endedAt = at(9, 25), plannedMinutes = 25, completed = true),
                PomodoroSessionEntity(id = 2, todoId = 2, startedAt = at(10), endedAt = at(10, 5), plannedMinutes = 25, completed = false)
            ))
        }
        val users = FakeUserStateRepository().apply {
            save(UserStateJson(performance = com.tomato.clock.domain.state.PerformanceStateJson(weakPoints = listOf("线代"), strongPoints = listOf("英语")),
                constraints = com.tomato.clock.domain.state.ConstraintsStateJson(deviceLimits = listOf("命令失败：termux-toast"))).toJson(), now)
        }
        val sleep = FakeSleep(listOf(SleepLogEntity(id = 1, sleepAt = at(0) - 86_400_000L, wakeAt = at(0) - 86_400_000L + 27_000_000L, quality = 4)))
        val audit = FakeAudit(listOf(
            CmdAuditEntity(id = 1, command = "curl x", riskLevel = 2, executed = true, success = false, durationMs = 100L, createdAt = now),
            CmdAuditEntity(id = 2, command = "ls", riskLevel = 0, executed = true, success = true, durationMs = 5L, createdAt = now)
        ))
        val facts = ReviewFactsLoader(todos, pomo, sleep, FakeBudget(12_345L, 50_000L), users, audit).collect(now)
        assertEquals("2026-12-26", facts.date)
        assertEquals(1, facts.todoCompleted)
        assertEquals(25, facts.focusMinutes)
        assertEquals(2, facts.pomodoroTotal)
        assertEquals(1, facts.pomodoroCompleted)
        assertEquals(50, facts.pomodoroRate)
        assertEquals(7.5, facts.sleepHours!!, 0.001)
        assertEquals(12_345L, facts.monthExpenseCents)
        assertEquals(50_000L, facts.monthBudgetLimitCents)
        assertEquals(listOf("线代"), facts.weakPoints)
        assertEquals(listOf("英语"), facts.strongPoints)
        assertTrue(facts.deviceLimits.contains("命令失败：termux-toast"))
        assertTrue(facts.deviceLimits.any { it.contains("命令失败：curl x") })
        assertTrue(facts.fourQuestions.whereAmI.isNotBlank())
        assertEquals(2, facts.todos.size)
        assertTrue(facts.todos[0].overdue)
        assertEquals(2L, facts.todos[0].id)
        assertEquals(42L, facts.todos[0].goalId)
        assertEquals(false, facts.todos[1].overdue)
    }
}
