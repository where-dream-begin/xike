package com.tomato.clock

import android.app.Application
import com.tomato.clock.di.AppContainer
import com.tomato.clock.di.AppContainerProvider
import com.tomato.clock.service.health.WakeCheckScheduler
import com.tomato.clock.service.reminder.ReminderCoordinator
import com.tomato.clock.service.reminder.ReminderScheduler
import com.tomato.clock.service.reminder.SummaryAlarmReceiver
import com.tomato.clock.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TomatoApplication : Application(), AppContainerProvider {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        ReminderCoordinator(
            todoRepository = container.pomodoroContainer.todoRepository,
            settingsRepository = container.settingsRepository,
            scheduler = ReminderScheduler(this),
            scope = appScope
        ).start()
        // 014 T7：启动即排程每日总结双闹钟 + 昨日补生成检查（一次入口）
        SummaryAlarmReceiver.scheduleNext(this)
        // 019 T5：30 分钟兜底刷新链启动 + 首次构建快照（复用 appScope，000 §8.2 禁 WorkManager）
        WidgetUpdater.schedulePeriodicRefresh(this)
        appScope.launch { WidgetUpdater.refreshIfChanged(this@TomatoApplication) }
        // 022：首次启动建空六维画像（已有画像则跳过；事件钩子只会增量写，不会自动建首行）
        appScope.launch { container.stateUpdater.ensureInitialized() }
        // 2026-12-26：Health Connect 起床识别排程（开关关闭时 scheduleNext 内部自动取消）
        WakeCheckScheduler.scheduleNext(this)
        // 2026-12-27：健康数据后台同步排程（每 30 分钟，开关关闭时自动取消）
        com.tomato.clock.service.health.HealthSyncScheduler.scheduleNext(this)
    }

    companion object {
        const val APP_NAME: String = "习刻"
    }
}
