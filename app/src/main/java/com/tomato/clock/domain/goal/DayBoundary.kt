package com.tomato.clock.domain.goal

import java.util.Calendar
import java.util.Locale

/**
 * 2026-12-27 v9 「一天结束时间」日界线（纯函数，可单测）：
 * 固定的 00:00 重排假设了所有人 24 点前睡觉，晚睡用户正在做的任务会被挪走。
 * 这里把逻辑日定义为 [前一日 dayEndHour, 当日 dayEndHour)，重排只在逻辑日切换后发生。
 */
object DayBoundary {

    const val DAY_MS = 86_400_000L

    /** 当前时刻所属逻辑日的起点（如 dayEndHour=4，则 03:00 仍属于前一天 04:00 起的逻辑日） */
    fun logicalDayStart(now: Long, dayEndHour: Int): Long {
        val hour = dayEndHour.coerceIn(0, 23)
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        if (cal.get(Calendar.HOUR_OF_DAY) < hour) cal.add(Calendar.DAY_OF_YEAR, -1)
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /** 最近一个「已经结束」的逻辑日窗口 [start, end) */
    fun lastClosedDay(now: Long, dayEndHour: Int): Pair<Long, Long> {
        val start = logicalDayStart(now, dayEndHour) - DAY_MS
        return start to start + DAY_MS
    }

    /** 逻辑日标识（yyyy-MM-dd，取逻辑日起点日期） */
    fun dayKey(now: Long, dayEndHour: Int): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
            .format(java.util.Date(logicalDayStart(now, dayEndHour)))

    /** 下一次日界线时刻（用于闹钟兜底） */
    fun nextBoundary(now: Long, dayEndHour: Int): Long = logicalDayStart(now, dayEndHour) + DAY_MS
}
