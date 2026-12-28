package com.tomato.clock.domain.goal

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

/** 2026-12-27 v9：「一天结束时间」日界线 */
class DayBoundaryTest {

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun beforeBoundaryBelongsToPreviousLogicalDay() {
        val now = at(2026, 12, 27, 3, 0)
        val start = DayBoundary.logicalDayStart(now, 4)
        val cal = Calendar.getInstance().apply { timeInMillis = start }
        assertEquals(26, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(4, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun afterBoundaryStartsSameDay() {
        val now = at(2026, 12, 27, 12, 0)
        val cal = Calendar.getInstance().apply { timeInMillis = DayBoundary.logicalDayStart(now, 4) }
        assertEquals(27, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(4, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun zeroBoundaryBehavesLikeMidnight() {
        val now = at(2026, 12, 27, 0, 30)
        val cal = Calendar.getInstance().apply { timeInMillis = DayBoundary.logicalDayStart(now, 0) }
        assertEquals(27, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun lastClosedDayIsExactlyOneDayWindow() {
        val now = at(2026, 12, 27, 12, 0)
        val (start, end) = DayBoundary.lastClosedDay(now, 4)
        assertEquals(DayBoundary.DAY_MS, end - start)
        val cal = Calendar.getInstance().apply { timeInMillis = start }
        assertEquals(26, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(4, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun dayKeyFollowsLogicalDay() {
        assertEquals("2026-12-27", DayBoundary.dayKey(at(2026, 12, 27, 12, 0), 4))
        assertEquals("2026-12-26", DayBoundary.dayKey(at(2026, 12, 27, 3, 0), 4))
    }

    @Test
    fun nextBoundaryIsLogicalDayStartPlusOneDay() {
        val now = at(2026, 12, 27, 12, 0)
        val next = DayBoundary.nextBoundary(now, 4)
        assertEquals(DayBoundary.logicalDayStart(now, 4) + DayBoundary.DAY_MS, next)
    }
}
