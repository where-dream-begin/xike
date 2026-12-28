package com.tomato.clock.service.health

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.di.AppContainerProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * 健康数据同步（2026-12-27）：
 * 读 Health Connect 的睡眠 / 步数 / 心率 / 活动消耗 → 写入快照存储（健康页卡片与健康 AI 共用）。
 * 睡眠同时落一条作息记录（幂等）。
 * 触发方式：健康页前台每 60s 轮询（[HealthSyncRunner.sync]）+ 后台 AlarmManager 每 30 分钟一次（本文件 Receiver）。
 */
class HealthSyncRunner(
    private val gateway: HealthConnectGateway,
    private val store: HealthSnapshotStore,
    private val sleepRepository: SleepRepository,
    private val now: () -> Long = { System.currentTimeMillis() }
) {

    suspend fun sync(): HealthSnapshot {
        val nowMs = now()
        val dayStart = startOfDay(nowMs)
        val previous = store.snapshot.first()
        if (gateway.availability() != HealthConnectGateway.Availability.Available) return previous
        val granted = gateway.grantedPermissions()
        if (granted.isEmpty()) return previous

        val sleep = gateway.readLatestSleep(nowMs)
        if (sleep != null && sleep.durationMinutes >= 60) {
            sleepRepository.upsertExternal(sleep.sleepAt, sleep.wakeAt, qualityOf(sleep.durationMinutes))
        }

        // 跨天后旧的步数 / 卡路里 / 心率不再沿用
        val sameDay = previous.updatedAt >= dayStart
        val heart = gateway.readTodayHeartRate(dayStart, nowMs)
        val snapshot = HealthSnapshot(
            steps = gateway.readTodaySteps(dayStart, nowMs) ?: previous.steps.takeIf { sameDay },
            caloriesKcal = gateway.readTodayCalories(dayStart, nowMs) ?: previous.caloriesKcal.takeIf { sameDay },
            heartAverage = heart?.average ?: previous.heartAverage.takeIf { sameDay },
            heartLatest = heart?.latest ?: previous.heartLatest.takeIf { sameDay },
            heartMax = heart?.max ?: previous.heartMax.takeIf { sameDay },
            sleepAt = sleep?.sleepAt ?: previous.sleepAt,
            wakeAt = sleep?.wakeAt ?: previous.wakeAt,
            updatedAt = nowMs
        )
        store.save(snapshot)
        return snapshot
    }

    private fun qualityOf(durationMinutes: Long): Int = when {
        durationMinutes >= 7 * 60 -> 5
        durationMinutes >= 6 * 60 -> 4
        durationMinutes >= 5 * 60 -> 3
        else -> 2
    }

    private fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}

/** 后台同步广播：健康同步开启时每 30 分钟读一次 Health Connect 并刷新快照 */
class HealthSyncReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SYNC) return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val container = (context.applicationContext as AppContainerProvider).container
                if (container.settingsRepository.currentSnapshot().healthConnectEnabled) {
                    runCatching { container.healthSyncRunner.sync() }
                }
            } finally {
                HealthSyncScheduler.scheduleNext(context)
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SYNC = "com.tomato.clock.action.HEALTH_SYNC"
    }
}

/** 健康同步排程：30 分钟一次（AlarmManager，项目禁用 WorkManager） */
object HealthSyncScheduler {

    private const val REQUEST_CODE = 45_002
    private const val INTERVAL_MS = 30 * 60_000L

    fun scheduleNext(context: Context) {
        val container = (context.applicationContext as AppContainerProvider).container
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, REQUEST_CODE,
            Intent(context, HealthSyncReceiver::class.java).setAction(HealthSyncReceiver.ACTION_SYNC),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            if (!container.settingsRepository.currentSnapshot().healthConnectEnabled) {
                alarm.cancel(pi)
                return@launch
            }
            val at = System.currentTimeMillis() + INTERVAL_MS
            if (Build.VERSION.SDK_INT >= 31 && !alarm.canScheduleExactAlarms()) {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }
    }

    fun cancel(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, REQUEST_CODE,
            Intent(context, HealthSyncReceiver::class.java).setAction(HealthSyncReceiver.ACTION_SYNC),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarm.cancel(pi)
    }
}
