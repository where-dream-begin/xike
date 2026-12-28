package com.tomato.clock.service.reminder

import com.tomato.clock.data.db.TodoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPlannerTest {
    private fun todo(
        id: Long, status: Int = 0, startAt: Long? = null, deadline: Long? = null, startReminder: Boolean = true
    ) = TodoEntity(
        id = id, title = "t$id", subject = "", detail = "", priority = 2, estimatedMinutes = 25,
        startTime = startAt, status = status, aiGenerated = false, sortWeight = 0.0,
        createdAt = 0L, updatedAt = 0L, completedAt = null,
        deadlineAt = deadline, startReminder = startReminder
    )

    @Test fun startAndDeadlineRemindersAreSeparateAndFutureOnly() {
        val now = 1_000_000L
        val plan = ReminderPlanner.plan(
            listOf(
                todo(1, startAt = now + 1000, deadline = now + 2000),
                todo(2, status = 2, startAt = now + 1000, deadline = now + 2000),
                todo(3, startAt = now - 5, deadline = now - 1),
                todo(4, startAt = now + 5000, startReminder = false, deadline = now + 6000)
            ), now
        )
        assertEquals(listOf(ReminderKind.START, ReminderKind.DEADLINE, ReminderKind.DEADLINE), plan.map { it.kind })
        assertEquals(listOf(1L, 1L, 4L), plan.map { it.todoId })
        assertEquals(listOf(now + 1000, now + 2000, now + 6000), plan.map { it.triggerAt })
    }

    @Test fun inactiveAndPastOnlyAreNotPlanned() {
        val now = 100L
        val plan = ReminderPlanner.plan(
            listOf(
                todo(1, status = 3, startAt = now + 1),
                todo(2, status = 4, deadline = now + 1),
                todo(3, status = 1, startAt = now + 2)
            ), now
        )
        assertTrue(plan.map { it.todoId } == listOf(3L))
        assertEquals(ReminderKind.START, plan.single().kind)
    }
}
