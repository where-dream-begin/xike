package com.tomato.clock.domain.goal

import com.tomato.clock.data.datastore.SettingsRepository

/**
 * 2026-12-27 v9 跨日重排锚点：
 * 固定的 00:00 重排假设了作息——晚睡用户 23:50 还在学，零点一过任务就被挪走。
 * 现在改为「用户当天首次打开 App 时，若已跨过设定的日界线且该日尚未重排，才执行」，
 * 日界线默认 04:00，可在设置里调整；闹钟仅作兜底。
 */
class PlanRolloverRunner(
    private val settingsRepository: SettingsRepository,
    private val feedbackRunner: DailyPlanFeedbackRunner
) {

    /** @return true = 本次执行了跨日重排 */
    suspend fun runIfDue(now: Long): Boolean {
        val s = settingsRepository.currentSnapshot()
        val key = DayBoundary.dayKey(now, s.dayEndHour)
        if (s.planFeedbackDay == key) return false
        val (start, end) = DayBoundary.lastClosedDay(now, s.dayEndHour)
        // 先落去重键，避免重排耗时期间被重复触发
        settingsRepository.setPlanFeedbackDay(key)
        runCatching { feedbackRunner.run(start, end, end, now) }
        return true
    }
}
