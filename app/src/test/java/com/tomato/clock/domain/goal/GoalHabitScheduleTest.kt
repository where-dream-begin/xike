package com.tomato.clock.domain.goal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class GoalHabitScheduleTest {
    private fun dayStart(millis: Long): Long = Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private val now = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 28, 10, 0, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val day = dayStart(now)

    private fun todo(title: String, minutes: Int, dayOffset: Int = 0, startAt: Long? = null) = PlannedTodo(
        title = title, estimatedMinutes = minutes, startAt = startAt, priority = 2, difficulty = 1, dayOffset = dayOffset
    )

    private fun draft(todos: List<PlannedTodo>) = GoalPlanDraft(
        assessment = AbilityAssessment(currentScore = 0, targetScore = 80, summary = ""), dailyMinutes = 90, deadlineAt = null, days = emptyList(), todos = todos
    )

    @Test fun parsesAndFormatsClock() {
        assertEquals(7 * 60 + 5, GoalHabitSchedule.parseClock("7:05"))
        assertEquals(20 * 60, GoalHabitSchedule.parseClock("20：00"))
        assertNull(GoalHabitSchedule.parseClock("24:00"))
        assertNull(GoalHabitSchedule.parseClock("abc"))
        assertEquals("20:05", GoalHabitSchedule.formatClock(20 * 60 + 5))
    }

    @Test fun validatesHabitWindowCapacity() {
        assertNull(GoalHabitSchedule.validate(true, 20 * 60, 22 * 60, 90))
        assertNotNull(GoalHabitSchedule.validate(true, 22 * 60, 20 * 60, 90))
        assertNotNull(GoalHabitSchedule.validate(true, 20 * 60, 21 * 60, 90))
        assertNull(GoalHabitSchedule.validate(false, 0, 0, 90))
    }

    @Test fun withHabitSchedulesTasksInWindowSequentiallyAndSetsReminder() {
        val d = draft(listOf(
            todo("A", 30, 0),
            todo("B", 45, 0),
            todo("C", 30, 1)
        ))
        val out = GoalHabitSchedule.apply(d, true, 20 * 60, 22 * 60, now)
        val a = out.todos[0]; val b = out.todos[1]; val c = out.todos[2]
        assertEquals(day + 20 * 3_600_000L, a.startAt)
        assertEquals(day + 20 * 3_600_000L + 30 * 60_000L, b.startAt)
        assertEquals(day + 86_400_000L + 20 * 3_600_000L, c.startAt)
        assertTrue(a.startReminder && b.startReminder && c.startReminder)
        assertNull(a.deadlineAt); assertNull(b.deadlineAt); assertNull(c.deadlineAt)
    }

    @Test fun withoutHabitKeepsDayButDisablesStartReminderAndSets21Deadline() {
        val d = draft(listOf(
            todo("A", 30, 0, day + 9 * 3_600_000L),
            todo("B", 45, 0),
            todo("C", 30, 1)
        ))
        val out = GoalHabitSchedule.apply(d, false, 20 * 60, 22 * 60, now)
        val a = out.todos[0]; val b = out.todos[1]; val c = out.todos[2]
        assertEquals(day + 21 * 3_600_000L, a.deadlineAt)
        assertEquals(day + 21 * 3_600_000L, b.deadlineAt)
        assertEquals(day + 86_400_000L + 21 * 3_600_000L, c.deadlineAt)
        assertTrue(!a.startReminder && !b.startReminder && !c.startReminder)
        assertEquals(day + 86_400_000L, c.startAt)
    }
}
