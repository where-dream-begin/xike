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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tomato.clock.MainActivity

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val deadline = intent.action == ACTION_TODO_DEADLINE_REMINDER
        if (intent.action != ACTION_TODO_REMINDER && !deadline) return
        val todoId = intent.getLongExtra(EXTRA_TODO_ID, -1L)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: return
        if (todoId <= 0) return

        ensureChannel(context)
        // 000 §9.2：未授权时通知会被系统静默丢弃，这里不再发送；引导入口在 HealthCheckScreen
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val contentIntent = PendingIntent.getActivity(
            context, todoId.toInt(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (deadline) "今日待办截止提醒" else "该执行计划了")
            .setContentText(if (deadline) "$title · 今天 21:00 截止" else title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        val notificationId = if (deadline) todoId.toInt() + ReminderScheduler.DEADLINE_REQUEST_OFFSET else todoId.toInt()
        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "计划提醒", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "tomato_reminders"
        const val ACTION_TODO_REMINDER = "com.tomato.clock.action.TODO_REMINDER"
        const val ACTION_TODO_DEADLINE_REMINDER = "com.tomato.clock.action.TODO_DEADLINE_REMINDER"
        const val EXTRA_TODO_ID = "todo_id"
        const val EXTRA_TITLE = "title"
    }
}
