package com.tomato.clock.domain.state

import com.tomato.clock.data.db.BudgetEntryEntity
import com.tomato.clock.data.db.GoalEntity
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.SleepLogEntity
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.BudgetRepository
import com.tomato.clock.data.repository.GoalRepository
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.10：六维画像实时重建器——所有死字段（目标风险 / 逾期 / 反复跳过 / 偏难偏易 / 睡眠 / 月支出）都能从事实源推导出来 */
class UserStateModelerTest {

    private val now = 1_768_642_800_000L
    private val day = 86_400_000L

    private fun todo(
        id: Long, title: String = "t$id", subject: String = "", status: Int = 0,
        completedAt: Long? = null, deadlineAt: Long? = null
    ) = TodoEntity(
        id = id, title = title, subject = subject, detail = "", priority = 2,
        estimatedMinutes = 25, startTime = null, status = status,
        aiGenerated = false, sortWeight = 0.0, createdAt = now - 30 * day,
        updatedAt = now, completedAt = completedAt, deadlineAt = deadlineAt
    )

    private fun session(
        id: Long, todoId: Long?, startedAt: Long, planned: Int, completed: Boolean, actualMin: Int
    ) = PomodoroSessionEntity(
        id = id, todoId = todoId, startedAt = startedAt,
        endedAt = startedAt + actualMin * 60_000L, plannedMinutes = planned, completed = completed
    )

    private fun goal(id: Long, title: String, deadlineAt: Long?, status: Int = 0) = GoalEntity(
        id = id, title = title, description = "", deadlineAt = deadlineAt,
        priority = 2, status = status, createdAt = now - 10 * day, updatedAt = now
    )

    private class FakeGoals(private val list: List<GoalEntity>) : GoalRepository {
        override fun observeAll(): Flow<List<GoalEntity>> = flowOf(list)
        override suspend fun get(id: Long): GoalEntity? = list.firstOrNull { it.id == id }
        override suspend fun add(title: String, description: String, deadlineAt: Long?, priority: Int, now: Long) = 1L
        override suspend fun changeStatus(id: Long, status: Int, now: Long) = Unit
        override suspend fun remove(id: Long) = Unit
        override suspend fun createWithTodos(goal: GoalEntity, todos: List<TodoEntity>) = 1L
    }

    private class FakeSleep(private val logs: List<SleepLogEntity>) : SleepRepository {
        override fun observeRecent(limit: Int): Flow<List<SleepLogEntity>> = flowOf(logs.take(limit))
        override suspend fun punchSleep(sleepAt: Long) = 1L
        override suspend fun punchWake(wakeAt: Long, quality: Int) = true
        override suspend fun getOpenLog(): SleepLogEntity? = null
        override suspend fun upsertExternal(sleepAt: Long, wakeAt: Long, quality: Int) = true
    }

    private class FakeBudget(private val entries: List<BudgetEntryEntity>) : BudgetRepository {
        override fun observeEntries(start: Long, end: Long): Flow<List<BudgetEntryEntity>> =
            flowOf(entries.filter { it.spentAt in start until end })
        override suspend fun sumByType(isExpense: Boolean, start: Long, end: Long) =
            entries.filter { it.isExpense == isExpense && it.spentAt in start until end }.sumOf { it.amountCents }
        override suspend fun addEntry(amountCents: Long, isExpense: Boolean, category: String, note: String, spentAt: Long) = 1L
        override suspend fun updateEntry(entry: BudgetEntryEntity) = Unit
        override suspend fun removeEntry(id: Long) = Unit
        override suspend fun setMonthlyLimit(month: String, monthlyLimitCents: Long, createdAt: Long) = Unit
        override suspend fun getMonthlyPlan(month: String) = null
        override fun observeAllPlans(): Flow<List<com.tomato.clock.data.db.BudgetPlanEntity>> = flowOf(emptyList())
    }

    @Test fun build_goalStateCountsActiveAndFlagsRiskWithinThreeDays() = runTest {
        val goals = FakeGoals(listOf(
            goal(1, "两周过级", now + 2 * day),
            goal(2, "长期目标", now + 90 * day),
            goal(3, "已完成目标", now + day, status = 1)
        ))
        val out = UserStateModeler.build(
            UserStateJson.empty(), FakeTodoRepository(), FakeStatePomodoroRepository(),
            goalRepository = goals, now = now
        )
        assertEquals(2, out.goalState.active)
        assertEquals(2, out.goalState.nearestDeadlineDays)
        assertEquals(listOf("两周过级"), out.goalState.atRisk)
    }

    @Test fun build_findsOverdueAndRepeatedSkipTodos() = runTest {
        val todos = FakeTodoRepository().apply {
            seed(listOf(
                todo(1, "已逾期", deadlineAt = now - 1000),
                todo(2, "还没到期", deadlineAt = now + day),
                todo(3, "放弃两次"),
                todo(4, "只放弃一次")
            ))
        }
        val pomo = FakeStatePomodoroRepository().apply {
            seed(listOf(
                session(1, 3, now - 3 * day, 25, false, 5),
                session(2, 3, now - 2 * day, 25, false, 5),
                session(3, 4, now - 2 * day, 25, false, 5)
            ))
        }
        val out = UserStateModeler.build(UserStateJson.empty(), todos, pomo, now = now)
        assertEquals(listOf("已逾期"), out.todoState.overdue)
        assertEquals(listOf("放弃两次"), out.todoState.repeatedSkip)
    }

    @Test fun build_derivesTooHardAndTooEasyFromRatios() = runTest {
        val todos = FakeTodoRepository().apply { seed(listOf(todo(1, "总是超时"), todo(2, "轻松拿下"))) }
        val pomo = FakeStatePomodoroRepository().apply {
            seed(listOf(
                session(1, 1, now - day, 25, true, 60),   // 实际 60 / 计划 25 = 2.4 → 偏难
                session(2, 2, now - day, 25, true, 8)     // 8 / 25 = 0.32 → 偏易
            ))
        }
        val out = UserStateModeler.build(UserStateJson.empty(), todos, pomo, now = now)
        assertEquals(listOf("总是超时"), out.ability.tooHard)
        assertEquals(listOf("轻松拿下"), out.ability.tooEasy)
    }

    @Test fun build_fillsSleepHoursAndMonthExpenseFromSources() = runTest {
        val sleep = FakeSleep(listOf(
            SleepLogEntity(sleepAt = now - 8 * 3_600_000L, wakeAt = now - 3_600_000L, quality = 3)
        ))
        val budget = FakeBudget(listOf(
            BudgetEntryEntity(amountCents = 1234, isExpense = true, category = "餐饮", note = "午饭", spentAt = now),
            BudgetEntryEntity(amountCents = 500, isExpense = false, category = "其他", note = "红包", spentAt = now)
        ))
        val out = UserStateModeler.build(
            UserStateJson.empty(), FakeTodoRepository(), FakeStatePomodoroRepository(),
            sleepRepository = sleep, budgetRepository = budget, now = now
        )
        assertEquals(7.0, out.constraints.sleepHours, 1e-9)
        assertEquals(1234L, out.constraints.budgetMonthCents)
    }

    @Test fun build_keepsWeakPointsUnionsStrongAndRollingFocus() = runTest {
        val base = UserStateJson(
            performance = PerformanceStateJson(weakPoints = listOf("指针运算"), strongPoints = listOf("历史"))
        )
        val todos = FakeTodoRepository().apply {
            seed(listOf(
                todo(5, "数学题", subject = "数学", status = 2, completedAt = now - day),
                todo(6, "数学卷", subject = "数学", status = 2, completedAt = now - 2 * day),
                todo(7, "英语词", subject = "英语", status = 2, completedAt = now - 3 * day)
            ))
        }
        val pomo = FakeStatePomodoroRepository().apply {
            seed(listOf(
                session(1, null, now - day, 25, true, 25),
                session(2, null, now - 2 * day, 25, false, 10),
                session(3, null, now - 30 * day, 25, true, 25)   // 窗口外，不计
            ))
        }
        val out = UserStateModeler.build(base, todos, pomo, now = now)
        assertEquals(listOf("指针运算"), out.performance.weakPoints)
        assertTrue(out.performance.strongPoints.containsAll(listOf("历史", "数学", "英语")))
        assertEquals(3, out.todoState.done7d)
        // 窗口内 2 个会话：实际 35 分钟 → 日均 5；完成 1/2
        assertEquals(35 / 7, out.focus.dailyAvgMinutes)
        assertEquals(0.5, out.focus.completionRate, 1e-9)
        assertTrue(out.focus.peakHours.isNotEmpty())
    }

    @Test fun build_withoutOptionalReposKeepsBaseGoalAndConstraints() = runTest {
        val base = UserStateJson(
            goalState = GoalStateJson(active = 3, nearestDeadlineDays = 5, atRisk = listOf("旧目标")),
            constraints = ConstraintsStateJson(sleepHours = 6.5, budgetMonthCents = 999)
        )
        val out = UserStateModeler.build(
            base, FakeTodoRepository(), FakeStatePomodoroRepository(), now = now
        )
        assertEquals(base.goalState, out.goalState)
        assertEquals(6.5, out.constraints.sleepHours, 1e-9)
        assertEquals(999L, out.constraints.budgetMonthCents)
        // 没有会话 → 专注滚动窗口归零（最近 7 天语义）
        assertEquals(0, out.focus.dailyAvgMinutes)
        assertTrue(out.ability.tooHard.isEmpty())
    }
}
