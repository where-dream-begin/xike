package com.tomato.clock.service.schedule

import android.content.Context
import android.util.Log
import com.tomato.clock.service.health.HealthSyncScheduler
import com.tomato.clock.service.health.WakeCheckScheduler
import com.tomato.clock.service.reminder.SummaryAlarmReceiver
import com.tomato.clock.widget.WidgetUpdater

/**
 * 0.4.23 系统排程中枢（单一失效入口）。
 *
 * 所有会改变时间配置、开关状态或业务快照的入口（启动、备份恢复、设置页修改日界线/健康开关、
 * 未来新增功能）只调用这里，由中枢统一重新对齐：
 *  - 每日总结 / 07:00 兜底 / 日界线重排闹钟；
 *  - 起床检查与健康后台同步闹钟；
 *  - 桌面小组件周期排程 + 立即刷新。
 * 提醒待办闹钟仍由 ReminderCoordinator 观察 Room Flow 自动差量更新，不在此重复处理。
 */
object SystemScheduleHub {
    private const val TAG = "SystemScheduleHub"

    suspend fun resyncAll(context: Context, reason: String) {
        val app = context.applicationContext
        runCatching { SummaryAlarmReceiver.scheduleNext(app) }
            .onFailure { Log.w(TAG, "summary resync failed reason=$reason", it) }
        runCatching { WakeCheckScheduler.scheduleNext(app) }
            .onFailure { Log.w(TAG, "wake resync failed reason=$reason", it) }
        runCatching { HealthSyncScheduler.scheduleNext(app) }
            .onFailure { Log.w(TAG, "health resync failed reason=$reason", it) }
        runCatching { WidgetUpdater.schedulePeriodicRefresh(app) }
            .onFailure { Log.w(TAG, "widget periodic resync failed reason=$reason", it) }
        runCatching { WidgetUpdater.refreshIfChanged(app) }
            .onFailure { Log.w(TAG, "widget refresh failed reason=$reason", it) }
    }
}
