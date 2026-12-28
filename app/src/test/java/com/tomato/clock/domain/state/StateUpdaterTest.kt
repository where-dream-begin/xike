package com.tomato.clock.domain.state

import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar

/** 022 T6 StateUpdaterTest（规则、幂等、事件发射） */
class StateUpdaterTest {

    private val now = 1_768_642_800_000L
    private lateinit var users: FakeUserStateRepository
    private lateinit var todos: FakeTodoRepository
    private lateinit var pomodoro: FakeStatePomodoroRepository
    private lateinit var updater: StateUpdater

    @Before fun setUp() {
        users = FakeUserStateRepository()
        todos = FakeTodoRepository()
        pomodoro = FakeStatePomodoroRepository()
        updater = StateUpdater(users, todos, pomodoro) { now }
    }

    private fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun at(dayStart: Long, hour: Int, minute: Int = 0): Long =
        dayStart + hour * 3_600_000L + minute * 60_000L

    private fun todo(id: Long, subject: String, completedAt: Long?) = TodoEntity(
        id = id, title = "任务$id", subject = subject, detail = "", priority = 2,
        estimatedMinutes = 25, startTime = null, status = if (completedAt != null) 2 else 0,
        aiGenerated = false, sortWeight = 0.0, createdAt = now - 9 * DAY_MS,
        updatedAt = completedAt ?: now, completedAt = completedAt
    )

    private fun session(id: Long, startedAt: Long, planned: Int, completed: Boolean, actual: Int) =
        PomodoroSessionEntity(
            id = id, todoId = null, startedAt = startedAt,
            endedAt = startedAt + actual * 60_000L, plannedMinutes = planned, completed = completed
        )

    @Test fun ensureInitialized_writesEmptyProfileOnce() = runTest {
        updater.ensureInitialized()
        val saved = users.saved
        assertNotNull(saved)
        assertEquals(now, saved!!.updatedAt)
        val p = users.parsed()
        assertEquals(1, p.version)
        assertEquals(now, p.updatedAt)
        assertEquals(0, p.goalState.active)
        assertTrue(p.performance.weakPoints.isEmpty())
        users.saves.clear()
        // 0.4.10：每次启动都按事实源重建一次（空数据时内容不变，但会落库一次）
        updater.ensureInitialized()
        assertEquals(1, users.saves.size)
        val again = users.parsed()
        assertEquals(0, again.goalState.active)
        assertTrue(again.performance.weakPoints.isEmpty())
        assertTrue(again.todoState.overdue.isEmpty())
        assertTrue(again.ability.tooHard.isEmpty())
    }

    @Test fun todoCompleted_updatesDone7dAndStrongBySubject() = runTest {
        val ds = startOfDay(now)
        todos.seed(listOf(
            todo(1, "数学", at(ds, 10)), todo(2, "数学", at(ds, 11)),
            todo(3, "英语", at(ds, 12)), todo(4, "物理", now - 8 * DAY_MS)
        ))
        updater.onEvent(StateEvent.TodoCompleted(1, "数学", now))
        val p = users.parsed()
        assertEquals(3, p.todoState.done7d)
        assertEquals(listOf("数学", "英语"), p.performance.strongPoints)
        assertEquals(now, p.updatedAt)
    }

    @Test fun todoCompleted_replayIsIdempotent() = runTest {
        val ds = startOfDay(now)
        todos.seed(listOf(todo(1, "数学", at(ds, 10)), todo(2, "英语", at(ds, 11))))
        val e = StateEvent.TodoCompleted(1, "数学", now)
        updater.onEvent(e); val first = users.parsed()
        updater.onEvent(e); val second = users.parsed()
        assertEquals(first, second)
        assertEquals(2, second.todoState.done7d)
        assertEquals(2, second.performance.strongPoints.size)
    }

    @Test fun focusEnded_rollsSevenDayFocusStats() = runTest {
        val ds = startOfDay(now)
        pomodoro.seed(listOf(
            session(1, at(ds, 9), 25, true, 25),
            session(2, at(ds, 10), 25, false, 15),
            session(3, at(ds, 8), 20, true, 20),
            session(4, at(ds - 3 * DAY_MS, 9), 25, true, 25)
        ))
        updater.onEvent(StateEvent.FocusEnded(null, 25, 25, false, now))
        val f = users.parsed().focus
        assertEquals(85 / 7, f.dailyAvgMinutes)
        assertEquals(0.75, f.completionRate, 1e-9)
        assertEquals(85.0 / 95.0, f.planVsActual, 1e-9)
        assertEquals(listOf("09-11"), f.peakHours)
    }

    @Test fun focusEnded_noSessionsLeavesStateUntouched() = runTest {
        updater.ensureInitialized()
        val before = users.parsed()
        updater.onEvent(StateEvent.FocusEnded(null, 25, 25, false, now))
        val after = users.parsed()
        assertEquals(before.focus, after.focus)
    }

    @Test fun chatCompressed_unionsWeakPointsDistinct() = runTest {
        updater.onEvent(StateEvent.ChatCompressed(listOf("指针运算", "长难句", "指针运算"), 50, now))
        updater.onEvent(StateEvent.ChatCompressed(listOf(" 长难句 ", "  ", "虚拟语气"), 60, now + 1))
        assertEquals(listOf("指针运算", "长难句", "虚拟语气"), users.parsed().performance.weakPoints)
    }

    @Test fun commandResult_failureAppendsDedupAndSuccessIgnored() = runTest {
        val e = StateEvent.CommandResult("pkg install nodejs", false, 1200, now)
        updater.onEvent(e); updater.onEvent(e)
        val limits = users.parsed().constraints.deviceLimits
        assertEquals(1, limits.size)
        assertTrue(limits[0].startsWith("命令失败：pkg install nodejs"))
        updater.onEvent(StateEvent.CommandResult("pwd", true, 12, now + 1))
        assertEquals(1, users.parsed().constraints.deviceLimits.size)
    }

    @Test fun dailyReview_overwritesPerformanceAndConstraints() = runTest {
        updater.onEvent(StateEvent.ChatCompressed(listOf("旧薄弱点"), 10, now))
        val summary = "{\"weakPoints\":[\"长难句\"],\"strongPoints\":[\"词汇\"]," +
            "\"sleepHours\":6.8,\"budgetMonthCents\":10800,\"deviceLimits\":[\"termux启动X失败\"]}"
        updater.onEvent(StateEvent.DailyReview(summary, now + 5))
        val p = users.parsed()
        assertEquals(listOf("长难句"), p.performance.weakPoints)
        assertEquals(listOf("词汇"), p.performance.strongPoints)
        assertEquals(6.8, p.constraints.sleepHours, 1e-9)
        assertEquals(10800L, p.constraints.budgetMonthCents)
        assertEquals(listOf("termux启动X失败"), p.constraints.deviceLimits)
        assertEquals(now + 5, p.updatedAt)
    }

    @Test fun dailyReview_invalidJsonDoesNotCrashOrCorrupt() = runTest {
        updater.onEvent(StateEvent.ChatCompressed(listOf("指针运算"), 10, now))
        val before = users.parsed()
        updater.onEvent(StateEvent.DailyReview("{not json", now + 1))
        val after = users.parsed()
        assertEquals(before.performance, after.performance)
        assertEquals(before.constraints, after.constraints)
    }

    @Test fun suggestSplit_isEmittedWithoutPersisting() = runTest {
        val received = async(start = CoroutineStart.UNDISPATCHED) { updater.suggestEvents.first() }
        updater.onEvent(StateEvent.SuggestSplit(7L, "颗粒度过大", now))
        val e = received.await()
        assertEquals(7L, e.todoId)
        assertEquals("颗粒度过大", e.reason)
        assertTrue(users.saves.isEmpty())
    }

    companion object { private const val DAY_MS = 86_400_000L }
}
