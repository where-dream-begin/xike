package com.tomato.clock.service.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tomato.clock.di.AppContainerProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 重启后重新排程全部未完成待办提醒（M4 出口条件：重启手机后提醒仍生效） */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // 0.4.18：应用覆盖安装后会清空已注册的闹钟，ACTION_MY_PACKAGE_REPLACED 时同样重排提醒
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pendingResult = goAsync()   // 10 秒窗口内完成 DB 读取 + 排程
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val container = (context.applicationContext as AppContainerProvider).container
                // 2026-12-27：健康同步与起床检查的重启后重排（开关关闭时内部自动取消）
                com.tomato.clock.service.health.HealthSyncScheduler.scheduleNext(context)
                com.tomato.clock.service.health.WakeCheckScheduler.scheduleNext(context)
                if (!container.settingsRepository.currentSnapshot().reminderEnabled) return@launch
                val scheduler = ReminderScheduler(context)
                val now = System.currentTimeMillis()
                val repo = container.pomodoroContainer.todoRepository
                ReminderPlanner.plan(repo.getByStatus(0) + repo.getByStatus(1), now).forEach { r ->
                    if (r.kind == ReminderKind.DEADLINE) scheduler.scheduleDeadline(r.todoId, r.title, r.triggerAt)
                    else scheduler.scheduleTodo(r.todoId, r.title, r.triggerAt)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
