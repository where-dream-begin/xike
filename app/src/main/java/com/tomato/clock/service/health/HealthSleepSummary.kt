package com.tomato.clock.service.health

import com.tomato.clock.data.db.SleepLogEntity

/**
 * 0.4.11：健康页「今日睡眠」汇总——不是只取最近一次睡眠，而是把结束于今天的全部睡眠段（含昨夜跨零点）加起来。
 */
data class SleepDaySummary(
    val totalMinutes: Long = 0,
    val sessionCount: Int = 0,
    val firstSleepAt: Long? = null,
    val lastWakeAt: Long? = null,
    val ongoing: Boolean = false
)

object HealthSleepSummary {
    fun summarize(logs: List<SleepLogEntity>, dayStart: Long, now: Long): SleepDaySummary {
        val closed = logs.filter { it.wakeAt != null && it.wakeAt!! >= dayStart && it.sleepAt <= now }
        val open = logs.firstOrNull { it.wakeAt == null && it.sleepAt <= now && (it.sleepAt >= dayStart || it.sleepAt < dayStart) }
        val closedMinutes = closed.sumOf { ((it.wakeAt!! - it.sleepAt) / 60_000L).coerceAtLeast(0) }
        val ongoingMinutes = open?.let { ((now - it.sleepAt) / 60_000L).coerceAtLeast(0) } ?: 0
        return SleepDaySummary(
            totalMinutes = closedMinutes + ongoingMinutes,
            sessionCount = closed.size + if (open != null) 1 else 0,
            firstSleepAt = (closed.minByOrNull { it.sleepAt }?.sleepAt ?: open?.sleepAt),
            lastWakeAt = (closed.maxByOrNull { it.wakeAt ?: it.sleepAt }?.wakeAt ?: open?.let { now }),
            ongoing = open != null
        )
    }
}
