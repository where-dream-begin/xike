package com.tomato.clock.service.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tomato.clock.MainActivity

/**
 * `/终端命令` 的提醒类任务出口：AI 规划 `am broadcast -a ACTION --es text '...'`，
 * 由本应用直接发通知 / Toast，不经 Termux:API 的 termux-toast（其在 Android 15 上常被冻结挂起）。
 * 仅接受本应用约定 action，文本截断 200 字；无通知权限时仍尽量 Toast 反馈。
 */
class TermuxReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        // 0.4.18：接收器需对 Termux/ADB 命令开放（exported=true），但不能让任意第三方应用伪造提醒；
        // Android 14+ 可用官方发送方 UID API，只放行自身 / root / shell / Termux 系应用。
        if (Build.VERSION.SDK_INT >= 34 && !isTrustedSender(context)) return
        val raw = (intent.getStringExtra(EXTRA_TEXT) ?: intent.getStringExtra("title") ?: "").trim()
        if (raw.isEmpty()) return
        val text = raw.take(200)
        runCatching { Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show() }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel(context)
        val contentIntent = PendingIntent.getActivity(
            context, text.hashCode(), Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("习刻提醒")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(text.hashCode(), notification) }
    }

    private fun isTrustedSender(context: Context): Boolean {
        val uid = sentFromUid
        if (uid == android.os.Process.myUid() || uid == 0 || uid == 2000) return true
        val packages = runCatching { context.packageManager.getPackagesForUid(uid) }.getOrNull().orEmpty()
        return packages.any { it == "com.termux" || it.startsWith("com.termux.") }
    }

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "终端提醒", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    companion object {
        const val ACTION = "com.tomato.clock.action.TERMUX_REMINDER"
        const val EXTRA_TEXT = "text"
        const val CHANNEL_ID = "termux_reminders"
    }
}
