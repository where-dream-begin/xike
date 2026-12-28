package com.tomato.clock.service.focus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.tomato.clock.MainActivity
import com.tomato.clock.widget.WidgetStateMapper

/**
 * FOCUS 段保活服务：常驻倒计时通知 + 悬浮胶囊宿主。
 * 启动：FOCUS 开始时 UI 层 startForegroundService；停止：phase 离开 FOCUS 时 UI 层 stopService，
 * 或服务自身在 endAt 后 500ms 兜底 stopSelf（无人调 onTick 的场景）。
 */
class FocusForegroundService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var capsule: FocusCapsule? = null
    // E-026：自然走完判定与通知防重（UI 层 stopService 会抢先移除兜底任务）
    private var endAtMillis = 0L
    private var donePosted = false
    // 019 T5：Live Updates 进度分母（onStartCommand 固化，start() 无需新 extra）
    private var totalMillis = 0L

    private val timeoutRunnable = Runnable {
        postDoneNotification()
        stopSelf()
    }

    override fun onCreate() {
        super.onCreate()
        capsule = FocusCapsule(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val endAt = intent?.getLongExtra(EXTRA_END_AT, 0L) ?: 0
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        if (endAt <= System.currentTimeMillis()) {
            // 0.4.18：即使立刻停止也必须先 startForeground——用 startForegroundService 拉起的服务
            // 未在 5 秒内调用 startForeground 会被系统判定违规并崩溃（RemoteServiceException）。
            ensureChannel()
            val safeEndAt = System.currentTimeMillis() + 1000L
            // API 36 的 ProgressStyle.Segment 需要正的 totalMillis，这里先填安全值再立即停止
            totalMillis = 1000L
            endAtMillis = safeEndAt
            ServiceCompat.startForeground(
                this, FGS_NOTIFICATION_ID, buildNotification(title, safeEndAt),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
            stopSelf()
            return START_NOT_STICKY
        }
        endAtMillis = endAt
        donePosted = false
        totalMillis = (endAt - System.currentTimeMillis()).coerceAtLeast(1L)
        ensureChannel()
        // 000 §9.3：Android 14+ 未声明类型直接崩溃；type 必须与 Manifest 的 specialUse 一致
        ServiceCompat.startForeground(
            this, FGS_NOTIFICATION_ID,
            buildNotification(title, endAt),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        val enabled = intent?.getBooleanExtra(EXTRA_CAPSULE_ENABLED, true) ?: true
        if (enabled && Settings.canDrawOverlays(this)) capsule?.show(endAt)
        handler.removeCallbacks(timeoutRunnable)
        handler.postDelayed(timeoutRunnable, endAt - System.currentTimeMillis() + 500)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(timeoutRunnable)
        // E-026：FOCUS 自然结束时 UI 层（phase→BREAK）的 stopService 先于 endAt+500ms 兜底任务到达，
        // 此处按「已到点」补发「番茄完成」；提前放弃（now < endAt）不发
        if (endAtMillis > 0 && System.currentTimeMillis() >= endAtMillis) {
            postDoneNotification()
        }
        capsule?.hide()
        super.onDestroy()
    }

    /** 「番茄完成」通知（E-026 修复：补建 tomato_reminders 渠道——渠道缺失时系统会静默丢弃通知） */
    private fun postDoneNotification() {
        if (donePosted) return
        donePosted = true
        ensureChannel()
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(
                com.tomato.clock.service.reminder.ReminderReceiver.CHANNEL_ID
            ) == null
        ) {
            manager.createNotificationChannel(
                NotificationChannel(
                    com.tomato.clock.service.reminder.ReminderReceiver.CHANNEL_ID,
                    "计划提醒",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
        manager.notify(
            DONE_NOTIFICATION_ID,
            NotificationCompat.Builder(this, com.tomato.clock.service.reminder.ReminderReceiver.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("番茄完成")
                .setContentText("这轮专注结束了，休息一下吧")
                .setAutoCancel(true)
                .setContentIntent(
                    android.app.PendingIntent.getActivity(
                        this, 0,
                        Intent(this, MainActivity::class.java),
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .build()
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 倒计时通知：API 36+ Live Updates 进度样式（平台 Builder，E-049），低版本回退 chronometer（019 T5） */
    private fun buildNotification(title: String, endAt: Long): Notification {
        val pendingIntent = android.app.PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val displayTitle = if (title.isBlank()) "专注进行中" else "专注中：$title"
        if (Build.VERSION.SDK_INT >= 36) {
            // Android 16 Live Updates（需求 #16 本期范围）：进度样式 + 剩余时间
            // E-049：NotificationCompat.Style 不接受平台 Notification.ProgressStyle，
            // 36 分支改用平台 Notification.Builder；Segment 形参为 Int（编译期实证）
            val now = System.currentTimeMillis()
            val consumed = (totalMillis - (endAt - now)).coerceIn(0L, totalMillis)
            val progressStyle = android.app.Notification.ProgressStyle()
                .setProgressSegments(
                    listOf(
                        android.app.Notification.ProgressStyle.Segment(totalMillis.toInt())
                            .setColor(0xFFB3341C.toInt())
                    )
                )
                .setProgress(consumed.toInt())
            return android.app.Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(displayTitle)
                .setContentText("剩余 " + WidgetStateMapper.formatRemaining(endAt - now))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pendingIntent)
                .setStyle(progressStyle)
                .setUsesChronometer(true)
                .setWhen(endAt)
                .setChronometerCountDown(true)
                .build()
        }
        // Android 14/15 回退：008 原 chronometer 倒计时通知（行为不变）
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(displayTitle)
            .setContentText("点击回到学习桌面")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(true)
            .setWhen(endAt)
            .setChronometerCountDown(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "专注保活",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    companion object {
        const val EXTRA_END_AT = "end_at_millis"
        const val EXTRA_TITLE = "title"
        const val EXTRA_CAPSULE_ENABLED = "capsule_enabled"
        const val CHANNEL_ID = "tomato_focus"
        const val FGS_NOTIFICATION_ID = 2001
        const val DONE_NOTIFICATION_ID = 2002

        fun start(context: Context, endAtMillis: Long, title: String, capsuleEnabled: Boolean) {
            val intent = Intent(context, FocusForegroundService::class.java)
                .putExtra(EXTRA_END_AT, endAtMillis)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_CAPSULE_ENABLED, capsuleEnabled)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FocusForegroundService::class.java))
        }
    }
}
