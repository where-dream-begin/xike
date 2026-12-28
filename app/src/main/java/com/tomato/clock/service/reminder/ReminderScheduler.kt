package com.tomato.clock.service.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

class ReminderScheduler(private val context: Context) {

    private val alarmManager: AlarmManager
        get() = context.getSystemService(AlarmManager::class.java)

    fun pendingIntent(todoId: Long, title: String): PendingIntent = buildPendingIntent(todoId, title, false)

    fun deadlinePendingIntent(todoId: Long, title: String): PendingIntent = buildPendingIntent(todoId, title, true)

    private fun buildPendingIntent(todoId: Long, title: String, deadline: Boolean): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = if (deadline) ReminderReceiver.ACTION_TODO_DEADLINE_REMINDER else ReminderReceiver.ACTION_TODO_REMINDER
            putExtra(ReminderReceiver.EXTRA_TODO_ID, todoId)
            putExtra(ReminderReceiver.EXTRA_TITLE, title)
        }
        // requestCode = todoId（自增主键为小整数；Long→Int 截断在实际数据规模下不会碰撞）
        // 截止提醒用独立 requestCode 偏移：同一待办的两个提醒不会互相覆盖/取消。
        val requestCode = if (deadline) (todoId % 1_000_000L).toInt() + DEADLINE_REQUEST_OFFSET else todoId.toInt()
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 000 §9.1 ②④ 标准流程：先查权限再选策略，禁止未检查直接 setExact */
    fun scheduleTodo(todoId: Long, title: String, triggerAtMillis: Long): ReminderScheduleResult {
        val canExact = if (Build.VERSION.SDK_INT >= 31) alarmManager.canScheduleExactAlarms() else true
        return scheduleWithStrategy(todoId, title, triggerAtMillis, ReminderPolicy.chooseStrategy(canExact))
    }

    fun scheduleDeadline(todoId: Long, title: String, triggerAtMillis: Long): ReminderScheduleResult {
        val canExact = if (Build.VERSION.SDK_INT >= 31) alarmManager.canScheduleExactAlarms() else true
        return scheduleWithStrategy(todoId, title, triggerAtMillis, ReminderPolicy.chooseStrategy(canExact), deadline = true)
    }

    fun scheduleWithStrategy(todoId: Long, title: String, triggerAtMillis: Long,
                             strategy: AlarmStrategy, deadline: Boolean = false): ReminderScheduleResult {
        val pi = if (deadline) deadlinePendingIntent(todoId, title) else pendingIntent(todoId, title)
        return try {
            when (strategy) {
                AlarmStrategy.EXACT ->
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
                AlarmStrategy.WINDOW ->
                    alarmManager.setWindow(AlarmManager.RTC_WAKEUP, triggerAtMillis, 10 * 60_000L, pi)
            }
            ReminderScheduleResult.Scheduled(strategy)
        } catch (e: SecurityException) {
            ReminderScheduleResult.RejectedPermission
        }
    }

    fun cancelStart(todoId: Long) {
        alarmManager.cancel(pendingIntent(todoId, ""))
    }

    fun cancelDeadline(todoId: Long) {
        alarmManager.cancel(deadlinePendingIntent(todoId, ""))
    }

    fun cancelTodo(todoId: Long) {
        cancelStart(todoId)
        cancelDeadline(todoId)
    }

    /** 014 每日总结双触发将复用（requestCode 独立偏移，避免与待办 requestCode 冲突） */
    fun scheduleDaily(requestCode: Int, triggerAtMillis: Long, intent: Intent) {
        val canExact = if (Build.VERSION.SDK_INT >= 31) alarmManager.canScheduleExactAlarms() else true
        val pi = PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // 0.4.18：权限检查与真正 setExact 之间仍可能被撤回/被 OEM 拒绝，不能把 SecurityException
        // 抛到应用启动或广播接收器的协程里直接崩进程；失败降级为非精确窗口闹钟。
        try {
            when (ReminderPolicy.chooseStrategy(canExact)) {
                AlarmStrategy.EXACT ->
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
                AlarmStrategy.WINDOW ->
                    alarmManager.setWindow(AlarmManager.RTC_WAKEUP, triggerAtMillis, 10 * 60_000L, pi)
            }
        } catch (_: SecurityException) {
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        }
    }

    companion object {
        const val DEADLINE_REQUEST_OFFSET = 1_000_000
    }
}
