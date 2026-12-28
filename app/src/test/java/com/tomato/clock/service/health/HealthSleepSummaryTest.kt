package com.tomato.clock.service.health

import com.tomato.clock.data.db.SleepLogEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** 0.4.11：今日睡眠=所有结束于今天的段合计（不再只取最近一段）。 */
class HealthSleepSummaryTest {
    private fun dayStart(): Long = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 28, 0, 0, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private fun log(sleepAt: Long, wakeAt: Long?) = SleepLogEntity(id = sleepAt, sleepAt = sleepAt, wakeAt = wakeAt, quality = 3)
    private val h = 3_600_000L
    private val m = 60_000L

    @Test fun sumsAllSleepEndingTodayIncludingLastNightCrossMidnight() {
        val d = dayStart(); val now = d + 17 * h
        val logs = listOf(
            log(d - 30 * m, d + 7 * h),          // 昨夜 23:30 → 今晨 07:00 = 450 分钟
            log(d + 13 * h, d + 14 * h + 20 * m), // 午睡 80 分钟
            log(d - 30 * h, d - 22 * h),          // 昨天的睡眠，不计
        )
        val s = HealthSleepSummary.summarize(logs, d, now)
        assertEquals(530L, s.totalMinutes)
        assertEquals(2, s.sessionCount)
        assertEquals(d - 30 * m, s.firstSleepAt)
        assertEquals(d + 14 * h + 20 * m, s.lastWakeAt)
        assertTrue(!s.ongoing)
    }

    @Test fun ongoingSleepCountsElapsedTimeAndOpenFlag() {
        val d = dayStart(); val now = d + 15 * h
        val s = HealthSleepSummary.summarize(listOf(log(d + 13 * h, null)), d, now)
        assertEquals(120L, s.totalMinutes)
        assertEquals(1, s.sessionCount)
        assertTrue(s.ongoing)
    }

    @Test fun emptyLogsGivesZero() {
        val s = HealthSleepSummary.summarize(emptyList(), dayStart(), dayStart() + 12 * h)
        assertEquals(0L, s.totalMinutes)
        assertEquals(0, s.sessionCount)
    }
}
