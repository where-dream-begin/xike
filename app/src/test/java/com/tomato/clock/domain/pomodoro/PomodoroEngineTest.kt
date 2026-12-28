package com.tomato.clock.domain.pomodoro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PomodoroEngineTest {

    private class FakeClock(var now: Long) : PomodoroClock {
        override fun nowMillis(): Long = now
    }

    @Test
    fun startFocus_endAtEqualsNowPlus25min() {
        val clock = FakeClock(1_000_000L)
        val engine = PomodoroEngine(clock)
        val state = engine.startFocus(25, null, sessionDbId = 42)
        assertEquals(PomodoroPhase.FOCUS, state.phase)
        assertEquals(42L, state.sessionDbId)
        assertNull(state.todoId)
        assertEquals(1_000_000L, state.phaseStartAt)
        assertEquals(1_000_000L + 25 * 60_000L, state.phaseEndAt)
    }

    @Test
    fun remainingMillis_midway() {
        val clock = FakeClock(0L)
        val engine = PomodoroEngine(clock)
        val state = engine.startFocus(25, null, 1)
        clock.now = 10 * 60_000L
        assertEquals(15 * 60_000L, engine.remainingMillis(state))
        // 超时后不出现负数
        clock.now = 30 * 60_000L
        assertEquals(0L, engine.remainingMillis(state))
        // IDLE 恒为 0
        assertEquals(0L, engine.remainingMillis(PomodoroUiState()))
    }

    @Test
    fun isPhaseFinished_boundary() {
        val clock = FakeClock(0L)
        val engine = PomodoroEngine(clock)
        val state = engine.startFocus(25, null, 1)
        clock.now = state.phaseEndAt - 1
        assertFalse(engine.isPhaseFinished(state))
        clock.now = state.phaseEndAt
        assertTrue(engine.isPhaseFinished(state))
        // IDLE 恒 false
        clock.now = Long.MAX_VALUE
        assertFalse(engine.isPhaseFinished(PomodoroUiState()))
    }

    @Test
    fun formatCountdown_clamp() {
        val engine = PomodoroEngine(FakeClock(0L))
        assertEquals("00:00", engine.formatCountdown(0L))
        assertEquals("00:00", engine.formatCountdown(-12_345L))
        assertEquals("99:59", engine.formatCountdown((99 * 60 + 59) * 1000L + 1))
        assertEquals("25:00", engine.formatCountdown(25 * 60_000L))
        assertEquals("05:00", engine.formatCountdown(5 * 60_000L))
    }

    @Test
    fun startBreak_countsFocus() {
        val engine = PomodoroEngine(FakeClock(0L))
        val state = engine.startBreak(5, 3)
        assertEquals(PomodoroPhase.BREAK, state.phase)
        assertEquals(3, state.focusCountToday)
        assertEquals(0L, state.phaseStartAt)
        assertEquals(5 * 60_000L, state.phaseEndAt)
        assertNull(state.sessionDbId)
    }
}
