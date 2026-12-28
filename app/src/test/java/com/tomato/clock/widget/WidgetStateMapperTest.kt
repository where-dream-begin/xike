package com.tomato.clock.widget

import com.tomato.clock.domain.pomodoro.PomodoroPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 019 T6：Glance 状态映射纯函数单测（spec §6 用例要求 ≥7） */
class WidgetStateMapperTest {

    private fun state(
        count: Int = 0,
        phase: PomodoroPhase = PomodoroPhase.IDLE,
        remaining: Long = 0L,
        at: Long = 0L
    ) = WidgetUiState(count, phase, remaining, at)

    @Test
    fun statusLineIdle() {
        assertEquals("点击开始番茄", WidgetStateMapper.statusLine(state()))
    }

    @Test
    fun statusLineFocus() {
        val s = state(phase = PomodoroPhase.FOCUS, remaining = 25 * 60_000L)
        assertEquals("专注中 25:00", WidgetStateMapper.statusLine(s))
    }

    @Test
    fun formatRemainingClamp() {
        assertEquals("00:00", WidgetStateMapper.formatRemaining(0L))
        assertEquals("00:00", WidgetStateMapper.formatRemaining(-500L))
        assertEquals("99:59", WidgetStateMapper.formatRemaining(100 * 60_000L))
        assertEquals("00:59", WidgetStateMapper.formatRemaining(59_999L))
    }

    @Test
    fun shouldRefreshPhaseChange() {
        assertTrue(
            WidgetStateMapper.shouldRefresh(
                state(phase = PomodoroPhase.IDLE),
                state(phase = PomodoroPhase.FOCUS, remaining = 1500_000L)
            )
        )
    }

    @Test
    fun shouldRefreshIdleNoChange() {
        assertFalse(
            WidgetStateMapper.shouldRefresh(state(count = 2), state(count = 2))
        )
    }

    @Test
    fun shouldRefreshCountChange() {
        assertTrue(
            WidgetStateMapper.shouldRefresh(state(count = 3), state(count = 4))
        )
    }

    @Test
    fun shouldRefreshTicking() {
        // FOCUS 剩余差 ≥1s → true
        assertTrue(
            WidgetStateMapper.shouldRefresh(
                state(phase = PomodoroPhase.FOCUS, remaining = 1000L),
                state(phase = PomodoroPhase.FOCUS, remaining = 0L)
            )
        )
        // <1s → false
        assertFalse(
            WidgetStateMapper.shouldRefresh(
                state(phase = PomodoroPhase.FOCUS, remaining = 1000L),
                state(phase = PomodoroPhase.FOCUS, remaining = 500L)
            )
        )
    }

    @Test
    fun nullOldAlwaysRefreshes() {
        assertTrue(WidgetStateMapper.shouldRefresh(null, state()))
    }
}
