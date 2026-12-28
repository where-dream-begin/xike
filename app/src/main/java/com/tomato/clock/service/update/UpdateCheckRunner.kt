package com.tomato.clock.service.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.tomato.clock.di.AppContainerProvider

/**
 * 0.4.23：每日一次后台检查更新；发现新版本时发通知（每个版本只提示一次）。
 * 网络失败也记录检查时间，避免每次启动反复请求。
 */
object UpdateCheckRunner {
    private const val CHANNEL_ID = "app_update"
    private const val NOTIFY_ID = 91_001
    private const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L

    suspend fun runIfDue(context: Context, now: Long = System.currentTimeMillis()): UpdateInfo? {
        val app = context.applicationContext
        val provider = app as? AppContainerProvider ?: return null
        val repository = provider.container.settingsRepository
        val snapshot = repository.currentSnapshot()
        if (!snapshot.updateAutoCheck) return null
        if (snapshot.updateLastCheckAt > 0 && now - snapshot.updateLastCheckAt < CHECK_INTERVAL_MS) return null
        val currentVersion = runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName
        }.getOrNull().orEmpty()
        val info = UpdateChecker.check(currentVersion, snapshot.updateMirrorFirst).getOrNull()
        if (info == null) {
            runCatching { repository.markUpdateChecked(now) }
            return null
        }
        if (UpdateChecker.isNewer(currentVersion, info.version)) {
            if (snapshot.updateLastNotifiedVersion != info.version) {
                runCatching { notifyUpdate(app, info) }
                runCatching { repository.markUpdateChecked(now, info.version) }
            } else {
                runCatching { repository.markUpdateChecked(now) }
            }
        } else {
            runCatching { repository.markUpdateChecked(now) }
        }
        return info
    }

    private fun notifyUpdate(context: Context, info: UpdateInfo) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "应用更新", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(
            context, NOTIFY_ID, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.tomato.clock.R.drawable.ic_launcher_foreground)
            .setContentTitle("发现新版本 v${info.version}")
            .setContentText("习刻有新版本可用，点击前往下载更新")
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        manager.notify(NOTIFY_ID, notification)
    }
}
