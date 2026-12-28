package com.tomato.clock.domain.pomodoro

import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.domain.todo.FakeSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** 023 T2「稍后」：冷却 +30min，纯内存态在 VM 中（切页签/切阶段不丢），不碰引擎状态机 */
@OptIn(ExperimentalCoroutinesApi::class)
class PomodoroSnoozeTest {

    private class FakeClock(var now: Long) : PomodoroClock {
        override fun nowMillis(): Long = now
    }

    private class FakeRepo : PomodoroRepository {
        override fun observeSessions(): Flow<List<PomodoroSessionEntity>> = flowOf(emptyList())
        override fun observeSessionsInRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>> = flowOf(emptyList())
        override suspend fun get(id: Long): PomodoroSessionEntity? = null
        override suspend fun getOngoing(): PomodoroSessionEntity? = null
        override suspend fun start(todoId: Long?, plannedMinutes: Int, startedAt: Long): Long = 1L
        override suspend fun finish(id: Long, endedAt: Long, completed: Boolean) = Unit
        override suspend fun closeStaleSessions() = Unit
    }

    private lateinit var clock: FakeClock
    private lateinit var vm: PomodoroViewModel

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        clock = FakeClock(1_800_000_000_000L)
        vm = PomodoroViewModel(FakeRepo(), FakeSettingsRepository(), PomodoroEngine(clock))
    }

    @After fun tearDown() { Dispatchers.resetMain() }

    @Test fun initialSnoozeUntilIsZero() = runTest {
        assertEquals(0L, vm.snoozeUntil.value)
    }

    @Test fun snoozeSetsThirtyMinutesFromNow() = runTest {
        vm.snoozeRecommendation()
        assertEquals(clock.now + 30 * 60_000L, vm.snoozeUntil.value)
        assertEquals(1_800_000_000_000L + 1_800_000L, vm.snoozeUntil.value)
    }

    @Test fun snoozeUsesExplicitNowArgument() = runTest {
        vm.snoozeRecommendation(now = 5_000_000L)
        assertEquals(5_000_000L + 1_800_000L, vm.snoozeUntil.value)
    }

    @Test fun snoozeSurvivesStartingAndGivingUpFocus() = runTest {
        vm.snoozeRecommendation()
        val until = vm.snoozeUntil.value
        vm.startFocus()
        assertEquals(PomodoroPhase.FOCUS, vm.uiState.value.phase)
        assertEquals(until, vm.snoozeUntil.value)
        vm.giveUp()
        assertEquals(PomodoroPhase.IDLE, vm.uiState.value.phase)
        assertEquals(until, vm.snoozeUntil.value)
    }

    @Test fun secondSnoozeExtendsFromNewNow() = runTest {
        vm.snoozeRecommendation()
        clock.now += 10 * 60_000L
        vm.snoozeRecommendation()
        assertEquals(clock.now + 30 * 60_000L, vm.snoozeUntil.value)
    }

    @Test fun snoozeDoesNotChangeFocusPhaseOrCount() = runTest {
        vm.startFocus()
        val before = vm.uiState.value
        vm.snoozeRecommendation()
        assertEquals(before, vm.uiState.value)
        assertEquals(PomodoroPhase.FOCUS, vm.uiState.value.phase)
    }
}
