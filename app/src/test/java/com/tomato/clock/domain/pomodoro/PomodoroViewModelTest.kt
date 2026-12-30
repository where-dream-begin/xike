package com.tomato.clock.domain.pomodoro

import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PomodoroViewModelTest {

    private class FakeClock(var now: Long) : PomodoroClock {
        override fun nowMillis(): Long = now
    }

    private class FakePomodoroRepository : PomodoroRepository {
        val startCalls = mutableListOf<Triple<Long?, Int, Long>>()
        val finishCalls = mutableListOf<Triple<Long, Long, Boolean>>()
        val plannedUpdates = mutableListOf<Pair<Long, Int>>()
        var closeStaleCalls = 0

        override fun observeSessions(): Flow<List<PomodoroSessionEntity>> = flowOf(emptyList())
        override fun observeSessionsInRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>> =
            flowOf(emptyList())
        override suspend fun get(id: Long): PomodoroSessionEntity? = null
        override suspend fun getOngoing(): PomodoroSessionEntity? = null
        override suspend fun start(todoId: Long?, plannedMinutes: Int, startedAt: Long): Long {
            startCalls += Triple(todoId, plannedMinutes, startedAt)
            return 77L
        }
        override suspend fun finish(id: Long, endedAt: Long, completed: Boolean) {
            finishCalls += Triple(id, endedAt, completed)
        }
        override suspend fun closeStaleSessions() {
            closeStaleCalls++
        }
        override suspend fun updatePlannedMinutes(id: Long, minutes: Int) {
            plannedUpdates += id to minutes
        }
    }

    private class FakeSettingsRepository(
        private val snapshot: AppSettings = AppSettings()
    ) : SettingsRepository {
        override val settings: Flow<AppSettings> = flowOf(snapshot)
        override val aiApiKey: Flow<String?> = flowOf(null)
        override suspend fun currentSnapshot(): AppSettings = snapshot
        override suspend fun saveAiConfig(baseUrl: String, modelName: String, apiKey: String) = Unit
        override suspend fun updateApiKey(apiKey: String) = Unit
        override suspend fun clearAiConfig() = Unit
        override suspend fun setAiEnabled(enabled: Boolean) = Unit
        override suspend fun setPomodoroDurations(focusMinutes: Int, breakMinutes: Int) = Unit
        override suspend fun setDailySummary(auto: Boolean, time: String, fallbackTime: String) = Unit
        override suspend fun setReminderEnabled(enabled: Boolean) = Unit
        override suspend fun setFocusOptions(confirmSeconds: Int, capsuleEnabled: Boolean) = Unit
        override suspend fun markOnboardingDone() = Unit
        override suspend fun markBackupExported(atMillis: Long) = Unit
        override suspend fun setTodoSortMode(mode: Int) = Unit
        override suspend fun setBudgetAlertDate(date: String) = Unit
        override suspend fun setFocusAutoCompleteTodo(enabled: Boolean) = Unit
        override suspend fun setHealthConnectEnabled(enabled: Boolean) = Unit
        override suspend fun setHealthAutoAnalyze(enabled: Boolean) = Unit
        override suspend fun setHealthLastAnalyzedDate(date: String) = Unit
        override suspend fun setHealthLastWakeCheck(atMillis: Long) = Unit
        override val webSearchApiKey: Flow<String?> = flowOf(null)
        override suspend fun saveWebSearchConfig(provider: String, apiKey: String) = Unit
        override val ocrApiKey: Flow<String?> = flowOf(null)
    }

    private lateinit var repo: FakePomodoroRepository
    private lateinit var settings: FakeSettingsRepository
    private lateinit var clock: FakeClock
    private lateinit var engine: PomodoroEngine
    private lateinit var vm: PomodoroViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        repo = FakePomodoroRepository()
        settings = FakeSettingsRepository()
        clock = FakeClock(1_000_000L)
        engine = PomodoroEngine(clock)
        vm = PomodoroViewModel(repo, settings, engine)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun startFocus_persistsSession() = runTest {
        vm.startFocus()

        assertEquals(listOf(Triple(null, 25, 1_000_000L)), repo.startCalls)
        val state = vm.uiState.value
        assertEquals(PomodoroPhase.FOCUS, state.phase)
        assertEquals(77L, state.sessionDbId)
        assertEquals(1_000_000L + 25 * 60_000L, state.phaseEndAt)
    }

    @Test
    fun giveUp_marksIncomplete() = runTest {
        vm.startFocus()
        clock.now = 1_000_000L + 60_000L
        vm.giveUp()

        assertEquals(listOf(Triple(77L, 1_000_000L + 60_000L, false)), repo.finishCalls)
        assertEquals(PomodoroPhase.IDLE, vm.uiState.value.phase)

        // IDLE 时 giveUp 无效果：不产生任何新的 finish 调用，状态不变
        vm.giveUp()
        assertEquals(1, repo.finishCalls.size)
        assertEquals(PomodoroPhase.IDLE, vm.uiState.value.phase)
    }

    @Test
    fun onTick_focusFinished_startsBreakAndCounts() = runTest {
        vm.startFocus()
        val endAt = 1_000_000L + 25 * 60_000L
        clock.now = endAt - 1
        vm.onTick()
        // 未到点不推进
        assertEquals(PomodoroPhase.FOCUS, vm.uiState.value.phase)
        assertEquals(0, repo.finishCalls.size)

        clock.now = endAt
        vm.onTick()

        assertEquals(listOf(Triple(77L, endAt, true)), repo.finishCalls)
        val state = vm.uiState.value
        assertEquals(PomodoroPhase.BREAK, state.phase)
        assertEquals(1, state.focusCountToday)
        assertEquals(endAt + 5 * 60_000L, state.phaseEndAt)
    }

    @Test
    fun onTick_breakFinished_backToIdle() = runTest {
        vm.startFocus()
        val focusEnd = 1_000_000L + 25 * 60_000L
        clock.now = focusEnd
        vm.onTick()
        assertEquals(PomodoroPhase.BREAK, vm.uiState.value.phase)

        val breakEnd = focusEnd + 5 * 60_000L
        clock.now = breakEnd - 1
        vm.onTick()
        assertEquals(PomodoroPhase.BREAK, vm.uiState.value.phase)

        clock.now = breakEnd
        vm.onTick()
        val state = vm.uiState.value
        assertEquals(PomodoroPhase.IDLE, state.phase)
        assertEquals(1, state.focusCountToday)
        // 放弃/完成之外，BREAK 结束不写库
        assertEquals(1, repo.finishCalls.size)
    }

    @Test
    fun closeStale_calledOnInit() = runTest {
        assertEquals(1, repo.closeStaleCalls)
        // 额外构造一次，验证每次 ViewModel 创建都会清理
        PomodoroViewModel(repo, settings, engine)
        assertEquals(2, repo.closeStaleCalls)
        // 终态字段：IDLE 下 sessionDbId / todoId 均为 null
        assertNull(vm.uiState.value.sessionDbId)
        assertNull(vm.uiState.value.todoId)
    }

    @Test
    fun formatRemaining_idleShowsFocusMinutes() = runTest {
        // §1 冷启动待机显示 25:00（来自设置默认值，非 UI 硬编码）
        assertEquals("25:00", vm.formatRemaining())
        // 进行中显示剩余：开始后立刻为 25:00，推进 10 分钟后为 15:00
        vm.startFocus()
        assertEquals("25:00", vm.formatRemaining())
        clock.now = 1_000_000L + 10 * 60_000L
        assertEquals("15:00", vm.formatRemaining())
    }

    @Test
    fun startFocus_withTodoUsesTodoEstimatedMinutes() = runTest {
        val todos = FakeTodoRepository().apply {
            seed(listOf(todoEntity(1L, 90)))
        }
        val todoVm = PomodoroViewModel(repo, settings, engine, todoRepository = todos)
        todoVm.startFocus(todoId = 1L)
        assertEquals(listOf(Triple(1L, 90, 1_000_000L)), repo.startCalls)
        assertEquals(1_000_000L + 90 * 60_000L, todoVm.uiState.value.phaseEndAt)
    }

    @Test
    fun oneOffDurationOverridesSettingsForFreeFocusOnly() = runTest {
        vm.selectOneOffFocusMinutes(60)
        assertEquals("60:00", vm.formatRemaining())
        vm.startFocus()
        assertEquals(listOf(Triple(null, 60, 1_000_000L)), repo.startCalls)
        assertEquals(1_000_000L + 60 * 60_000L, vm.uiState.value.phaseEndAt)
        // 下一轮回到设置默认，不会偷偷把 60 分钟变成新默认
        clock.now = 1_000_000L + 60 * 60_000L + 10
        vm.onTick() // FOCUS 完成 → BREAK
        clock.now += 5 * 60_000L
        vm.onTick() // BREAK 完成 → IDLE
        assertEquals("25:00", vm.formatRemaining())
    }

    @Test
    fun updateCurrentFocusMinutes_recalculatesEndAndPersistsPlannedMinutes() = runTest {
        vm.startFocus()
        clock.now = 1_000_000L + 10 * 60_000L
        vm.updateCurrentFocusMinutes(60)
        assertEquals(1_000_000L + 60 * 60_000L, vm.uiState.value.phaseEndAt)
        assertEquals(listOf(77L to 60), repo.plannedUpdates)
    }

    private fun todoEntity(id: Long, minutes: Int) = TodoEntity(
        id = id, title = "t$id", subject = "", detail = "", priority = 2,
        estimatedMinutes = minutes, startTime = null, status = 0, aiGenerated = false,
        sortWeight = 0.0, createdAt = 0L, updatedAt = 0L, completedAt = null
    )

    private fun cycleTodo(id: Long, index: Int, minutes: Int, total: Int = 4, rest: Int = 10) = TodoEntity(
        id = id, title = "循环待办 · 第${index}/${total}轮", subject = "数学", detail = "", priority = 1,
        estimatedMinutes = minutes, startTime = null, status = 0, aiGenerated = true,
        sortWeight = 0.0, createdAt = 0L, updatedAt = 0L, completedAt = null,
        cycleGroupId = 1L, cycleIndex = index, cycleTotal = total, cycleBreakMinutes = rest
    )

    @Test
    fun cycleRunsAllFourFocusBreakRoundsWithoutTrailingBreak() = runTest {
        val todos = FakeTodoRepository().apply {
            seed(listOf(cycleTodo(1, 1, 50), cycleTodo(2, 2, 50), cycleTodo(3, 3, 50), cycleTodo(4, 4, 20)))
        }
        val cycleVm = PomodoroViewModel(repo, settings, engine, todoRepository = todos)
        cycleVm.startFocus(todoId = 1L)
        val mins = listOf(50, 50, 50, 20)
        for (i in 0..3) {
            val focus = cycleVm.uiState.value
            assertEquals(PomodoroPhase.FOCUS, focus.phase)
            assertEquals((i + 1).toLong(), focus.todoId)
            assertEquals(i + 1, focus.cycleIndex)
            assertEquals(4, focus.cycleTotal)
            assertEquals(mins[i], ((focus.phaseEndAt - focus.phaseStartAt) / 60_000L).toInt())
            clock.now = focus.phaseEndAt
            cycleVm.onTick()
            assertEquals(2, todos.get(i + 1L)!!.status)
            if (i < 3) {
                val rest = cycleVm.uiState.value
                assertEquals(PomodoroPhase.BREAK, rest.phase)
                assertEquals((i + 2).toLong(), rest.todoId)
                assertEquals(i + 2, rest.cycleIndex)
                assertEquals(10, ((rest.phaseEndAt - rest.phaseStartAt) / 60_000L).toInt())
                clock.now = rest.phaseEndAt
                cycleVm.onTick()
                assertEquals(PomodoroPhase.FOCUS, cycleVm.uiState.value.phase)
            } else {
                assertEquals(PomodoroPhase.IDLE, cycleVm.uiState.value.phase)
                assertEquals(4, cycleVm.uiState.value.focusCountToday)
            }
        }
        assertEquals(listOf(1L, 2L, 3L, 4L), repo.startCalls.map { it.first })
        assertEquals(mins, repo.startCalls.map { it.second })
        assertEquals(4, repo.finishCalls.size)
        assertTrue(repo.finishCalls.all { it.third })
        assertTrue(todos.observeTodosValue().all { it.status == 2 })
    }

    @Test
    fun exitingDuringCycleBreakKeepsCompletedCountAndRemainingRoundsResumeNormally() = runTest {
        val todos = FakeTodoRepository().apply {
            seed(listOf(cycleTodo(1, 1, 50), cycleTodo(2, 2, 50), cycleTodo(3, 3, 50), cycleTodo(4, 4, 20)))
        }
        val cycleVm = PomodoroViewModel(repo, settings, engine, todoRepository = todos)
        cycleVm.startFocus(todoId = 1L)
        clock.now = cycleVm.uiState.value.phaseEndAt
        cycleVm.onTick()
        assertEquals(PomodoroPhase.BREAK, cycleVm.uiState.value.phase)
        assertEquals(2, todos.get(1L)!!.status)
        cycleVm.giveUp() // 休息时间退出循环：不放弃已完成的第 1 轮
        assertEquals(PomodoroPhase.IDLE, cycleVm.uiState.value.phase)
        assertEquals(1, cycleVm.uiState.value.focusCountToday)
        val all = todos.observeTodosValue()
        assertEquals(1, all.count { it.status == 2 })
        assertEquals(3, all.count { it.status == 0 })
        assertEquals(1, repo.startCalls.size)
        // 剩余的第 2 轮仍是独立短待办；从它开始会继续自动衔接第 3 轮。
        cycleVm.startFocus(todoId = 2L)
        clock.now = cycleVm.uiState.value.phaseEndAt
        cycleVm.onTick()
        assertEquals(2, todos.get(2L)!!.status)
        assertEquals(PomodoroPhase.BREAK, cycleVm.uiState.value.phase)
        assertEquals(3L, cycleVm.uiState.value.todoId)
        assertNull(todos.get(3L)!!.completedAt)
    }

    @Test
    fun finishFocusEarly_underOneMinuteIsNotCounted() = runTest {
        val events = mutableListOf<com.tomato.clock.domain.state.StateEvent>()
        val earlyVm = PomodoroViewModel(repo, settings, engine, eventSink = { events += it })
        earlyVm.startFocus()
        clock.now = 1_000_000L + 59_999L
        earlyVm.finishFocusEarly()

        assertEquals(0, repo.finishCalls.size)
        assertEquals(0, events.size)
        assertEquals(PomodoroPhase.IDLE, earlyVm.uiState.value.phase)
        assertEquals(0, earlyVm.uiState.value.focusCountToday)
    }

    @Test
    fun finishFocusEarly_overOneMinuteIsCountedAsCompletedFocus() = runTest {
        val events = mutableListOf<com.tomato.clock.domain.state.StateEvent>()
        val earlyVm = PomodoroViewModel(repo, settings, engine, eventSink = { events += it })
        earlyVm.startFocus()
        clock.now = 1_000_000L + 3 * 60_000L
        earlyVm.finishFocusEarly()

        assertEquals(listOf(Triple(77L, 1_000_000L + 3 * 60_000L, true)), repo.finishCalls)
        val ended = events.filterIsInstance<com.tomato.clock.domain.state.StateEvent.FocusEnded>()
        assertEquals(1, ended.size)
        assertEquals(3, ended.first().actualMinutes)
        assertEquals(false, ended.first().abandoned)
        assertEquals(PomodoroPhase.IDLE, earlyVm.uiState.value.phase)
        assertEquals(1, earlyVm.uiState.value.focusCountToday)
    }

    @Test
    fun focusCompletedWithTodo_triggersReviewAfterTodoCompleted() = runTest {
        val todoRepo = FakeTodoRepository()
        val todoId = todoRepo.add("写课程设计代码", "专业课", "", 1, 30, null, false, 0.0, 1_000L)
        val triggered = mutableListOf<Long>()
        val vmWithTodo = PomodoroViewModel(
            pomodoroRepository = repo,
            settingsRepository = FakeSettingsRepository(AppSettings(focusAutoCompleteTodo = true)),
            engine = engine,
            todoRepository = todoRepo,
            onReviewTriggered = { triggered += it }
        )
        vmWithTodo.startFocus(todoId = todoId)
        // 绑定待办时按待办预估时长（30 分钟）计时
        clock.now = 1_000_000L + 30 * 60_000L
        vmWithTodo.onTick()
        // 待办计时自然结束 → 自动完成待办 + 触发 AI 教练复盘（修复此前不显示复盘）
        assertEquals(2, todoRepo.get(todoId)?.status)
        assertEquals(listOf(todoId), triggered)
    }

    @Test
    fun earlyFinishOnlyAllowedInNonStrictModeAndRequiresOneMinute() {
        assertTrue(PomodoroFinishRules.earlyFinishAllowed(strictModeEnabled = false))
        assertFalse(PomodoroFinishRules.earlyFinishAllowed(strictModeEnabled = true))
        assertTrue(PomodoroFinishRules.countsAsFocus(60_000L))
        assertFalse(PomodoroFinishRules.countsAsFocus(59_999L))
    }

    private suspend fun FakeTodoRepository.observeTodosValue(): List<TodoEntity> = observeTodos().first()
}
