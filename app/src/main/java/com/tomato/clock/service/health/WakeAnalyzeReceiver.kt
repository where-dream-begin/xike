package com.tomato.clock.service.health

import android.Manifest
import android.app.AlarmManager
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
import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.di.AppContainerProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 起床识别 + 睡眠分析（2026-12-26）：
 * AlarmManager 在早晨窗口（05:00–11:00 每 30 分钟）唤醒 → 读 Health Connect 最近一晚睡眠 →
 * AI 生成睡眠分析（AI 不可用则本地规则）→ 写入「我的文件·作息」+ 发通知 → 落一条作息记录。
 * 幂等：以睡眠结束日期（yyyy-MM-dd）去重，同日只分析一次。
 */
class WakeAnalyzeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CHECK_WAKE) return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                runCheck(context)
            } finally {
                WakeCheckScheduler.scheduleNext(context)
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_CHECK_WAKE = "com.tomato.clock.action.CHECK_WAKE"
        const val CHANNEL_ID = "tomato_sleep"
        const val NOTIFICATION_ID = 4001
        private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        private val clockFmt = SimpleDateFormat("HH:mm", Locale.CHINA)

        private suspend fun runCheck(context: Context) {
            val container = (context.applicationContext as AppContainerProvider).container
            val settings = container.settingsRepository.currentSnapshot()
            if (!settings.healthConnectEnabled) return

            val now = System.currentTimeMillis()
            val sleep = HealthConnectGateway(context).readLatestSleep(now) ?: return
            val date = dateFmt.format(Date(sleep.wakeAt))
            // 已分析过 / 尚未到起床时间（结束时间太早说明是旧记录）
            if (settings.healthLastAnalyzedDate == date) return
            if (sleep.durationMinutes < 60) return

            // 1) 落作息记录（幂等，重复导入自动跳过）
            val quality = when {
                sleep.durationMinutes >= 7 * 60 -> 5
                sleep.durationMinutes >= 6 * 60 -> 4
                sleep.durationMinutes >= 5 * 60 -> 3
                else -> 2
            }
            container.pomodoroContainer.sleepRepository.upsertExternal(sleep.sleepAt, sleep.wakeAt, quality)

            // 2) 生成分析（AI → 本地回退）
            val analysis = SleepAnalysisGenerator(container.aiClient).generate(sleep)

            // 3) 写入「我的文件 · 作息」，可被智能管家索引
            container.workspaceRepository.addSource(
                todoId = null, goalId = null, subject = "作息", kind = "sleep",
                title = "睡眠分析 · " + dateFmt.format(Date(sleep.wakeAt)),
                content = analysis,
                tags = "健康,睡眠,自动同步",
                sourceName = "Health Connect",
                now = now
            )

            // 4) 通知（用户授权通知权限才发）
            if (settings.healthAutoAnalyze) {
                postNotification(context, analysis, sleep)
            }
            container.settingsRepository.setHealthLastAnalyzedDate(date)
        }

        private fun postNotification(context: Context, analysis: String, sleep: ExternalSleep) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "睡眠分析", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
            val summary = analysis.replace("\n", " ").replace("*", "").take(140)
            NotificationManagerCompat.from(context).notify(
                NOTIFICATION_ID,
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle("昨晚睡眠 · " + clockFmt.format(Date(sleep.wakeAt)) + " 起床")
                    .setContentText(summary)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
                    .setAutoCancel(true)
                    .setContentIntent(
                        PendingIntent.getActivity(
                            context, 0, Intent(context, MainActivity::class.java),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                    .build()
            )
        }
    }
}

/** 睡眠分析生成：AI 可用则让模型写 Markdown；否则本地规则生成同结构文本。 */
class SleepAnalysisGenerator(private val aiClient: AiClient) {

    suspend fun generate(sleep: ExternalSleep): String {
        val hours = sleep.durationMinutes / 60
        val minutes = sleep.durationMinutes % 60
        val local = buildLocal(sleep, hours, minutes)
        if (!aiClient.isConfigured()) return local
        val prompt = """
            昨晚睡眠数据：
            - 入睡时间：${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(sleep.sleepAt))}
            - 起床时间：${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(sleep.wakeAt))}
            - 总时长：${hours} 小时 ${minutes} 分钟
            请用简洁的中文 Markdown 输出睡眠分析：先给一句总体评价，再分「时长」「作息规律」「今天的状态建议」三小节，
            每节不超过两句话，最后给一条最值得改进的建议。不要编造数据，不要输出代码围栏。
        """.trimIndent()
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text("你是习刻的睡眠分析助手，只依据给定数据给出可执行建议。")),
                ChatMessage(ChatRole.USER, ChatContent.Text(prompt))
            ),
            temperature = 0.4,
            maxTokens = 600
        )
        return when (val r = aiClient.complete(request)) {
            is AiResult.Success -> r.data.content.ifBlank { local }
            is AiResult.Failure -> local
        }
    }

    private fun buildLocal(sleep: ExternalSleep, hours: Long, minutes: Long): String {
        val verdict = when {
            sleep.durationMinutes < 6 * 60 -> "时长偏短，今天注意补觉与降低强度。"
            sleep.durationMinutes > 9 * 60 -> "时长偏长，留意白天是否仍困倦。"
            else -> "时长处在健康区间。"
        }
        val sleepClock = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(sleep.sleepAt))
        val wakeClock = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(sleep.wakeAt))
        val advice = when {
            sleep.durationMinutes < 6 * 60 -> "今晚尽量提前 30 分钟入睡，睡前避免强光与咖啡因。"
            sleep.durationMinutes > 9 * 60 -> "尝试固定起床时间，白天多做户外活动稳住节律。"
            else -> "保持现在的入睡与起床时间，让节律更稳。"
        }
        return """
            ## 昨晚睡眠
            $verdict

            **时长**：睡 $hours 小时 $minutes 分钟（$sleepClock 入睡 · $wakeClock 起床）

            **作息规律**：入睡与起床时间已自动记录，可与近 7 天均值对比。

            **今天的状态建议**：按作息页的近 7 天均值安排专注强度，避免连续熬夜。

            > 最值得改进：$advice
        """.trimIndent()
    }
}

/** 起床检查排程：早晨窗口内每 30 分钟一次，窗口外排到次日 05:00。 */
object WakeCheckScheduler {

    private const val REQUEST_CODE = 45_001
    private const val WINDOW_START_HOUR = 5
    private const val WINDOW_END_HOUR = 11

    fun scheduleNext(context: Context) {
        val container = (context.applicationContext as AppContainerProvider).container
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, REQUEST_CODE,
            Intent(context, WakeAnalyzeReceiver::class.java).setAction(WakeAnalyzeReceiver.ACTION_CHECK_WAKE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val on = container.settingsRepository.currentSnapshot().healthConnectEnabled
            if (!on) {
                alarm.cancel(pi)
                return@launch
            }
            val at = nextTriggerAt(System.currentTimeMillis())
            if (Build.VERSION.SDK_INT >= 31 && !alarm.canScheduleExactAlarms()) {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }
    }

    internal fun nextTriggerAt(now: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return when {
            hour in WINDOW_START_HOUR until WINDOW_END_HOUR -> now + 30 * 60_000L
            hour < WINDOW_START_HOUR -> {
                cal.set(Calendar.HOUR_OF_DAY, WINDOW_START_HOUR)
                cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            else -> {
                cal.add(Calendar.DAY_OF_YEAR, 1)
                cal.set(Calendar.HOUR_OF_DAY, WINDOW_START_HOUR)
                cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
        }
    }
}
