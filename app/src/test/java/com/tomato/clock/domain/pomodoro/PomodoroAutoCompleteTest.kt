package com.tomato.clock.domain.pomodoro

import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.domain.state.FakeUserStateRepository
import com.tomato.clock.domain.state.StateEvent
import com.tomato.clock.domain.state.StateUpdater
import com.tomato.clock.domain.todo.FakeSettingsRepository
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 023 T4：专注自然结束自动完成待办 + FocusEnded 事件回写（开/关/放弃） */
@OptIn(ExperimentalCoroutinesApi::class)
class PomodoroAutoCompleteTest {

    private class FakeClock(var now: Long) : PomodoroClock {
        override fun nowMillis(): Long = now
    }

    /** 内存版会话仓库：start 落一条未结束会话，finish 回填 endedAt/completed，供 StateUpdater 范围查询 */
    private class RecordingPomodoroRepository : PomodoroRepository {
        val sessions = mutableListOf<PomodoroSessionEntity>()
        val finishCalls = mutableListOf<Triple<Long, Long, Boolean>>()
        private var nextId = 1L
        override fun observeSessions(): Flow<List<PomodoroSessionEntity>> = flowOf(sessions.toList())
        override fun observeSessionsInRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>> =
            flowOf(sessions.filter { it.startedAt in dayStart until dayEnd })
        override suspend fun get(id: Long): PomodoroSessionEntity? = sessions.firstOrNull { it.id == id }
        override suspend fun getOngoing(): PomodoroSessionEntity? = sessions.firstOrNull { it.endedAt == null }
        override suspend fun start(todoId: Long?, plannedMinutes: Int, startedAt: Long): Long {
            val id = nextId++
            sessions.add(PomodoroSessionEntity(id = id, todoId = todoId, startedAt = startedAt, endedAt = null, plannedMinutes = plannedMinutes, completed = false))
            return id
        }
        override suspend fun finish(id: Long, endedAt: Long, completed: Boolean) {
            finishCalls.add(Triple(id, endedAt, completed))
            val i = sessions.indexOfFirst { it.id == id }
            if (i >= 0) sessions[i] = sessions[i].copy(endedAt = endedAt, completed = completed)
        }
        override suspend fun closeStaleSessions() = Unit
    }

    private val start = 1_800_000_000_000L
    private val focusMs = 25 * 60_000L
    private lateinit var clock: FakeClock
    private lateinit var repo: RecordingPomodoroRepository
    private lateinit var settings: FakeSettingsRepository
    private lateinit var todos: FakeTodoRepository
    private lateinit var users: FakeUserStateRepository
    private lateinit var updater: StateUpdater
    private lateinit var events: MutableList<StateEvent>
    private lateinit var vm: PomodoroViewModel

    private fun todo(id: Long = 1L, status: Int = 0, subject: String = "英语") = TodoEntity(
        id = id, title = "背单词", subject = subject, detail = "", priority = 2,
        estimatedMinutes = 25, startTime = null, status = status,
        aiGenerated = false, sortWeight = 0.0, createdAt = start - 86_400_000L,
        updatedAt = start, completedAt = if (status == 2) start - 3_600_000L else null
    )

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        clock = FakeClock(start)
        repo = RecordingPomodoroRepository()
        settings = FakeSettingsRepository()
        todos = FakeTodoRepository()
        users = FakeUserStateRepository()
        updater = StateUpdater(users, todos, repo) { clock.now }
        events = mutableListOf()
        todos.seed(listOf(todo()))
        vm = newVm()
    }

    @After fun tearDown() { Dispatchers.resetMain() }

    private fun newVm(): PomodoroViewModel = PomodoroViewModel(
        pomodoroRepository = repo,
        settingsRepository = settings,
        engine = PomodoroEngine(clock),
        stateUpdater = updater,
        todoRepository = todos,
        eventSink = { events.add(it) }
    )

    private fun finishFocus() {
        clock.now = start + focusMs
        vm.onTick()
    }

    @Test fun toggleOn_naturalFinish_completesTodoAndEmitsEvents() = runTest {
        vm.startFocus(todoId = 1L)
        finishFocus()

        assertEquals(PomodoroPhase.BREAK, vm.uiState.value.phase)
        val t = todos.get(1L)!!
        assertEquals(2, t.status)
        assertEquals(start + focusMs, t.completedAt)
        // 007 会话语义不变：completed=true
        assertEquals(listOf(Triple(1L, start + focusMs, true)), repo.finishCalls)
        // 先 FocusEnded 后 TodoCompleted
        assertEquals(2, events.size)
        val fe = events[0] as StateEvent.FocusEnded
        assertFalse(fe.abandoned)
        assertEquals(1L, fe.todoId)
        assertEquals(25, fe.plannedMinutes)
        assertEquals(25, fe.actualMinutes)
        val tc = events[1] as StateEvent.TodoCompleted
        assertEquals(1L, tc.todoId)
        assertEquals("英语", tc.subject)
        // 022 画像被两条事件更新
        val p = users.parsed()
        assertEquals(1, p.todoState.done7d)
        assertEquals(1.0, p.focus.completionRate, 0.0001)
        assertEquals(1.0, p.focus.planVsActual, 0.0001)
        assertEquals(arrayListOf("英语"), p.performance.strongPoints)
    }

    @Test fun toggleOff_naturalFinish_leavesTodoOpenButStillEmitsFocusEnded() = runTest {
        settings.preset(AppSettings(focusAutoCompleteTodo = false))
        vm.startFocus(todoId = 1L)
        finishFocus()

        val t = todos.get(1L)!!
        assertEquals(0, t.status)
        assertNull(t.completedAt)
        assertEquals(1, events.size)
        assertTrue(events[0] is StateEvent.FocusEnded)
        // FocusEnded 仍回写画像 focus 段
        assertEquals(1.0, users.parsed().focus.completionRate, 0.0001)
        assertEquals(0, users.parsed().todoState.done7d)
    }

    @Test fun giveUp_doesNotAutoComplete_butEmitsAbandonedFocusEnded() = runTest {
        vm.startFocus(todoId = 1L)
        clock.now = start + 5 * 60_000L
        vm.giveUp()

        val t = todos.get(1L)!!
        assertEquals(0, t.status)
        assertNull(t.completedAt)
        assertEquals(1, events.size)
        val fe = events[0] as StateEvent.FocusEnded
        assertTrue(fe.abandoned)
        assertEquals(5, fe.actualMinutes)
        assertEquals(25, fe.plannedMinutes)
        assertEquals(listOf(Triple(1L, start + 5 * 60_000L, false)), repo.finishCalls)
        val p = users.parsed()
        assertEquals(0.0, p.focus.completionRate, 0.0001)
        assertEquals(0.2, p.focus.planVsActual, 0.0001)
    }

    @Test fun freeFocus_withoutTodo_emitsFocusEndedOnly() = runTest {
        vm.startFocus()
        finishFocus()

        assertEquals(PomodoroPhase.BREAK, vm.uiState.value.phase)
        assertEquals(1, events.size)
        val fe = events[0] as StateEvent.FocusEnded
        assertNull(fe.todoId)
        assertFalse(fe.abandoned)
        assertEquals(0, todos.get(1L)!!.status)
        assertEquals(1, repo.finishCalls.size)
    }

    @Test fun naturalFinish_alreadyCompletedTodo_noDuplicateTodoCompleted() = runTest {
        todos.seed(listOf(todo(status = 2)))
        val before = todos.get(1L)!!.completedAt
        vm.startFocus(todoId = 1L)
        finishFocus()

        assertEquals(before, todos.get(1L)!!.completedAt)
        assertEquals(1, events.size)
        assertTrue(events[0] is StateEvent.FocusEnded)
        // 022 画像不重复累计：0.4.10 起 done7d 按事实源滚动计数——窗口内确实完成过 1 条（种子数据 1 小时前完成），
        // 且重建是「计数」而不是「+1」，重复事件不会把同一条累加两次
        assertEquals(1, users.parsed().todoState.done7d)
    }

    @Test fun autoComplete_missingTodo_doesNotCrash() = runTest {
        todos.seed(emptyList())
        vm.startFocus(todoId = 99L)
        finishFocus()

        assertEquals(PomodoroPhase.BREAK, vm.uiState.value.phase)
        assertEquals(1, events.size)
        assertTrue(events[0] is StateEvent.FocusEnded)
        assertNotNull(repo.finishCalls.first())
    }

    @Test fun toggleOn_completedAtIsPhaseEndAt_evenIfTickLate() = runTest {
        vm.startFocus(todoId = 1L)
        // 迟到的 tick（自然到点后 10 分钟才被驱动）也以 phaseEndAt 为 completedAt
        clock.now = start + focusMs + 10 * 60_000L
        vm.onTick()

        assertEquals(start + focusMs, todos.get(1L)!!.completedAt)
        val tc = events.filterIsInstance<StateEvent.TodoCompleted>().single()
        assertEquals(start + focusMs, tc.at)
    }
}
