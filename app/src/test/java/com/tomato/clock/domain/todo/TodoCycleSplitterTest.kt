package com.tomato.clock.domain.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoCycleSplitterTest {
    @Test
    fun hundredSeventyMinutesAtFiftyBecomesFourRoundsWithTwentyMinuteTail() {
        val plan = TodoCycleSplitter.plan(170, 50, 10).getOrThrow()
        assertEquals(listOf(50, 50, 50, 20), plan.chunks)
        assertEquals(4, plan.rounds)
        assertEquals(20, plan.lastRoundMinutes)
        assertEquals(170, plan.chunks.sum())
        assertTrue(TodoCycleSplitter.describe(plan).contains("50 + 50 + 50 + 20"))
    }

    @Test
    fun exactMultipleHasNoEmptyRoundAndBreakZeroIsAllowed() {
        val plan = TodoCycleSplitter.plan(100, 50, 0).getOrThrow()
        assertEquals(listOf(50, 50), plan.chunks)
        assertEquals(0, plan.breakMinutes)
    }

    @Test
    fun rejectsInputsThatCannotBecomeShortCycles() {
        assertTrue(TodoCycleSplitter.plan(50, 50, 10).exceptionOrNull()!!.message!!.contains("无需拆解"))
        assertTrue(TodoCycleSplitter.plan(70, 5, 10).exceptionOrNull()!!.message!!.contains("至少"))
        assertTrue(TodoCycleSplitter.plan(480, 10, 10).exceptionOrNull()!!.message!!.contains("超过最多"))
        assertTrue(TodoCycleSplitter.plan(100, 50, -1).isFailure)
        assertTrue(TodoCycleSplitter.plan(100, 50, 181).isFailure)
    }
}
