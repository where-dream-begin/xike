package com.tomato.clock.service.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderPolicyTest {

    @Test
    fun exactWhenAllowed() {
        assertEquals(AlarmStrategy.EXACT, ReminderPolicy.chooseStrategy(true))
    }

    @Test
    fun windowWhenDenied() {
        assertEquals(AlarmStrategy.WINDOW, ReminderPolicy.chooseStrategy(false))
    }

    @Test
    fun triggerAtFuture() {
        val now = 1_000_000L
        assertEquals(now + 60_000L, ReminderPolicy.triggerAtMillis(now + 60_000L, now))
    }

    @Test
    fun triggerAtPast() {
        val now = 1_000_000L
        assertNull(ReminderPolicy.triggerAtMillis(now - 1, now))
        // 边界：恰好等于 now 也不排程
        assertNull(ReminderPolicy.triggerAtMillis(now, now))
    }
}
