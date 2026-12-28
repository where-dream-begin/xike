package com.tomato.clock.domain.pomodoro

import org.junit.Assert.assertEquals
import org.junit.Test

class TodoFocusPolicyTest {

    @Test
    fun idle_startsFocusForTappedTodo() {
        assertEquals(TodoFocusAction.START, TodoFocusPolicy.action(PomodoroPhase.IDLE, null, 42L))
        assertEquals(TodoFocusAction.START, TodoFocusPolicy.action(PomodoroPhase.IDLE, 7L, 42L))
    }

    @Test
    fun sameTodoDuringFocus_continuesExistingSession() {
        assertEquals(TodoFocusAction.CONTINUE, TodoFocusPolicy.action(PomodoroPhase.FOCUS, 42L, 42L))
    }

    @Test
    fun otherTodoDuringFocusOrBreak_doesNotHijackTimer() {
        assertEquals(TodoFocusAction.BUSY, TodoFocusPolicy.action(PomodoroPhase.FOCUS, 7L, 42L))
        assertEquals(TodoFocusAction.BUSY, TodoFocusPolicy.action(PomodoroPhase.FOCUS, null, 42L))
        assertEquals(TodoFocusAction.BUSY, TodoFocusPolicy.action(PomodoroPhase.BREAK, null, 42L))
    }
}
