package com.tomato.clock.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.glance.appwidget.updateAll
import com.tomato.clock.di.AppContainerProvider
import com.tomato.clock.domain.pomodoro.PomodoroPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 小组件数据快照收集（纯读 DB + 进程内上次快照对比） */
object WidgetUpdater {

    @Volatile
    internal var lastSnapshot: WidgetUiState? = null

    data class Snapshot(
        val focusCountToday: Int,
        val phase: PomodoroPhase,
        val remainingMillis: Long,
        val stateUpdatedAt: Long
    )

    suspend fun collectSnapshot(context: Context): Snapshot {
        val container = (context.applicationContext as AppContainerProvider).container
        val now = System.currentTimeMillis()
        val dayStart = startOfDay(now)   // 0 点截断（019 §3.4 硬性要求③：替代 UTC 日界近似）
        val sessions = container.pomodoroContainer.pomodoroRepository
            .observeSessionsInRange(dayStart, now).first()
        val count = sessions.count { it.completed }
        val ongoing = container.pomodoroContainer.pomodoroRepository.getOngoing()
        val (phase, remaining) = if (ongoing != null && ongoing.endedAt == null) {
            val endAt = ongoing.startedAt + ongoing.plannedMinutes * 60_000L
            PomodoroPhase.FOCUS to (endAt - now).coerceAtLeast(0)
        } else {
            PomodoroPhase.IDLE to 0L
        }
        return Snapshot(count, phase, remaining, now)
    }

    /** 本地日历 0 点（与 011/015 startOfDay 同构） */
    private fun startOfDay(millis: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /** 刷新小组件（shouldRefresh 门禁） */
    suspend fun refreshIfChanged(context: Context) {
        val snapshot = collectSnapshot(context)
        val state = WidgetUiState(
            snapshot.focusCountToday, snapshot.phase,
            snapshot.remainingMillis, snapshot.stateUpdatedAt
        )
        if (WidgetStateMapper.shouldRefresh(lastSnapshot, state)) {
            lastSnapshot = state
            TomatoWidget.updateAll(context)
        }
    }

    const val REFRESH_INTERVAL_MILLIS = 30 * 60_000L   // 30 分钟兜底

    fun schedulePeriodicRefresh(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, WidgetRefreshReceiver::class.java)
            .setAction(WidgetRefreshReceiver.ACTION_REFRESH)
        val pi = PendingIntent.getBroadcast(
            context, 40_001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarm.setAndAllowWhileIdle(
            AlarmManager.RTC, System.currentTimeMillis() + REFRESH_INTERVAL_MILLIS, pi
        )
    }
}

class WidgetRefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // R2 补强 2：action 双重校验（配合 Manifest android:permission 签名级保护）
        if (intent.action != ACTION_REFRESH) return
        // 频率限制：同一 5 秒内重复触发直接忽略，防止恶意高频唤醒
        val now = SystemClock.elapsedRealtime()
        if (now - lastRefreshAt < 5_000) return
        lastRefreshAt = now
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                WidgetUpdater.refreshIfChanged(context)
                WidgetUpdater.schedulePeriodicRefresh(context)   // 滚动续排
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.tomato.clock.widget.ACTION_REFRESH"

        /** 进程级频率闸（elapsedRealtime 不受系统时间手动调整影响） */
        @Volatile
        private var lastRefreshAt = 0L
    }
}
