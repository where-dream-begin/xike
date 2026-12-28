package com.tomato.clock.service.reminder

enum class AlarmStrategy { EXACT, WINDOW }

object ReminderPolicy {
    /**
     * 000 §9.1 ②④：canExact=false 时降级 setWindow（±10 分钟窗口）。
     * 调用方负责计算 canExact：SDK < 31 恒为 true；SDK >= 31 取 alarmManager.canScheduleExactAlarms()
     */
    fun chooseStrategy(canScheduleExactAlarms: Boolean): AlarmStrategy =
        if (canScheduleExactAlarms) AlarmStrategy.EXACT else AlarmStrategy.WINDOW

    /** 需求 #2：提醒时刻 = 待办 startTime（规定时间）；过去的时刻返回 null（不排程） */
    fun triggerAtMillis(startTimeMillis: Long, nowMillis: Long): Long? =
        if (startTimeMillis > nowMillis) startTimeMillis else null
}

sealed interface ReminderScheduleResult {
    data class Scheduled(val strategy: AlarmStrategy) : ReminderScheduleResult
    data object RejectedPermission : ReminderScheduleResult   // SecurityException 兜底，调用方仅记日志
}
