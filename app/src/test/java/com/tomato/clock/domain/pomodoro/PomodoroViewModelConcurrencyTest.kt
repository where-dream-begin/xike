package com.tomato.clock.domain.pomodoro

import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.repository.PomodoroRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 0.4.18 回归：Room 挂起期间 onTick 不能被下一个 tick 重入；双击开始不能创建两条会话。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PomodoroViewModelConcurrencyTest {

    private class FakeClock(var now: Long) : PomodoroClock {
        override fun nowMillis(): Long = now
    }

    private class GatedPomodoroRepository : PomodoroRepository {
        val startCalls = mutableListOf<Triple<Long?, Int, Long>>()
        val finishCalls = mutableListOf<Triple<Long, Long, Boolean>>()
        var startGate: CompletableDeferred<Unit>? = null
        var finishGate: CompletableDeferred<Unit>? = null

        override fun observeSessions(): Flow<List<PomodoroSessionEntity>> = flowOf(emptyList())
        override fun observeSessionsInRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>> =
            flowOf(emptyList())
        override suspend fun get(id: Long): PomodoroSessionEntity? = null
        override suspend fun getOngoing(): PomodoroSessionEntity? = null
        override suspend fun start(todoId: Long?, plannedMinutes: Int, startedAt: Long): Long {
            startCalls += Triple(todoId, plannedMinutes, startedAt)
            startGate?.await()
            return 77L
        }
        override suspend fun finish(id: Long, endedAt: Long, completed: Boolean) {
            finishCalls += Triple(id, endedAt, completed)
            finishGate?.await()
        }
        override suspend fun closeStaleSessions() = Unit
        override suspend fun updatePlannedMinutes(id: Long, minutes: Int) = Unit
    }

    private class FakeSettings : SettingsRepository {
        override val settings: Flow<AppSettings> = flowOf(AppSettings())
        override val aiApiKey: Flow<String?> = flowOf(null)
        override suspend fun currentSnapshot(): AppSettings = AppSettings()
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

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun doubleTickAtPhaseEndOnlyFinishesOnceAndEmitsOnce() = runTest(dispatcher) {
        val repo = GatedPomodoroRepository()
        val clock = FakeClock(1_000_000L)
        val vm = PomodoroViewModel(repo, FakeSettings(), PomodoroEngine(clock))
        vm.startFocus()
        advanceUntilIdle()
        assertEquals(PomodoroPhase.FOCUS, vm.uiState.value.phase)

        val endAt = 1_000_000L + 25 * 60_000L
        clock.now = endAt
        val gate = CompletableDeferred<Unit>()
        repo.finishGate = gate
        vm.onTick()
        vm.onTick()
        vm.onTick()
        runCurrent()
        assertEquals(1, repo.finishCalls.size)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, repo.finishCalls.size)
        assertEquals(PomodoroPhase.BREAK, vm.uiState.value.phase)
        assertEquals(1, vm.uiState.value.focusCountToday)
    }

    @Test
    fun foregroundSyncStartsOnFocusAndStopsOnBreak() = runTest(dispatcher) {
        val repo = GatedPomodoroRepository()
        val clock = FakeClock(1_000_000L)
        val events = mutableListOf<String>()
        val vm = PomodoroViewModel(
            pomodoroRepository = repo,
            settingsRepository = FakeSettings(),
            engine = PomodoroEngine(clock),
            startFocusForeground = { endAt, title, _ -> events += "start:$endAt:$title" },
            stopFocusForeground = { events += "stop" }
        )
        vm.startFocus()
        advanceUntilIdle()
        assertEquals(1, events.count { it.startsWith("start:") })
        assertTrue(events.any { it.startsWith("start:${1_000_000L + 25 * 60_000L}:") })

        events.clear()
        clock.now = 1_000_000L + 25 * 60_000L
        vm.onTick()
        advanceUntilIdle()
        assertEquals(PomodoroPhase.BREAK, vm.uiState.value.phase)
        assertTrue(events.contains("stop"))
    }

    @Test
    fun doubleTapStartOnlyCreatesOneSession() = runTest(dispatcher) {
        val repo = GatedPomodoroRepository()
        val clock = FakeClock(1_000_000L)
        val vm = PomodoroViewModel(repo, FakeSettings(), PomodoroEngine(clock))
        val gate = CompletableDeferred<Unit>()
        repo.startGate = gate
        vm.startFocus()
        vm.startFocus()
        vm.startFocus()
        runCurrent()
        assertEquals(1, repo.startCalls.size)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, repo.startCalls.size)
        assertEquals(PomodoroPhase.FOCUS, vm.uiState.value.phase)
    }
}
