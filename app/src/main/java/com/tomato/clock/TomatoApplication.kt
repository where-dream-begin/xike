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
        // 0.4.47：AI JSON 失败样本日志（任务/模型/错误类型/原始输出）
        com.tomato.clock.ai.AiJsonLog.init(this)
        ReminderCoordinator(
            todoRepository = container.pomodoroContainer.todoRepository,
            settingsRepository = container.settingsRepository,
            scheduler = ReminderScheduler(this),
            scope = appScope
        ).start()
        // 0.4.23：启动时统一交给排程中枢对齐总结闹钟/健康排程/小组件（一次入口，避免各处散落同步）
        appScope.launch { com.tomato.clock.service.schedule.SystemScheduleHub.resyncAll(this@TomatoApplication, "startup") }
        // 022：首次启动建空六维画像（已有画像则跳过；事件钩子只会增量写，不会自动建首行）
        appScope.launch { container.stateUpdater.ensureInitialized() }
        // 0.4.23：每日一次自动检查更新（大陆镜像优先，发现新版本发通知）
        appScope.launch { com.tomato.clock.service.update.UpdateCheckRunner.runIfDue(this@TomatoApplication) }
    }

    companion object {
        const val APP_NAME: String = "习刻"
    }
}
