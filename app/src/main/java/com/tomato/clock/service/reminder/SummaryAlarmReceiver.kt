package com.tomato.clock.service.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.tomato.clock.di.AppContainerProvider
import com.tomato.clock.domain.analyze.DailySummaryGenerator
import com.tomato.clock.domain.analyze.SummaryViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 每日总结双触发接收器（需求 #7）：21:30 主触发（requestCode 20_001）+ 次日 07:00 兜底（20_002）。
 * 幂等由 SummaryMerger（subject 键覆盖）+ upsertByDate（date 覆盖）双层保证（000 §4.5）。
 * ViewModel 直接实例化：生成逻辑为一次性任务，无 UI 状态存活需求（000 §3.1 规则 4 变体，
 * 服务层调 repository/assistant 组合的先例 = 006 BootReceiver）。
 */
class SummaryAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION_GENERATE_SUMMARY && action != ACTION_PLAN_FEEDBACK) return
        Log.i(TAG, "onReceive: $action fired")
        val pendingResult = goAsync()
        val container = (context.applicationContext as AppContainerProvider).container
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_GENERATE_SUMMARY -> {
                        // 0.4.20：在触发时刻再确认「自动总结」开关（可能刚被设置/恢复备份关闭），
                        // 关闭时不再生成，只重排以取消残留闹钟。
                        val auto = runCatching { container.settingsRepository.currentSnapshot().dailySummaryAuto }
                            .getOrDefault(false)
                        if (auto) {
                            // 0.4.18：07:00 兜底闹钟只补昨天缺失的总结，不能生成「今天」的空报告；
                            // 且 goAsync 需等落库完成，再滚动排程下一轮。
                            if (intent.getBooleanExtra(EXTRA_FALLBACK, false)) {
                                generateYesterdayIfMissing(context)
                                Log.i(TAG, "onReceive: fallback summary for yesterday done")
                            } else {
                                buildViewModel(context).generateTodayAndWait()
                                Log.i(TAG, "onReceive: generateToday done")
                            }
                        } else {
                            Log.i(TAG, "onReceive: daily summary auto disabled, skip generation")
                        }
                        scheduleNext(context)   // 生成后滚动排程明日双闹钟 + 昨日补生成检查
                    }
                    // 2026-12-27 v9：日界线（默认 04:00，可配置）→ 昨日完成情况重排；
                    // 与「首次打开 App」共用去重键，二者只会执行一次
                    ACTION_PLAN_FEEDBACK -> {
                        val s = container.settingsRepository.currentSnapshot()
                        val nowMs = System.currentTimeMillis()
                        val key = com.tomato.clock.domain.goal.DayBoundary.dayKey(nowMs, s.dayEndHour)
                        if (s.planFeedbackDay != key) {
                            val (start, end) = com.tomato.clock.domain.goal.DayBoundary
                                .lastClosedDay(nowMs, s.dayEndHour)
                            container.settingsRepository.setPlanFeedbackDay(key)
                            runCatching { container.planFeedbackRunner.run(start, end, end, nowMs) }
                        }
                        Log.i(TAG, "onReceive: plan feedback dispatched")
                        scheduleNext(context)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "DailySummary"
        const val ACTION_GENERATE_SUMMARY = "com.tomato.clock.action.GENERATE_SUMMARY"
        const val ACTION_PLAN_FEEDBACK = "com.tomato.clock.action.PLAN_FEEDBACK"
        const val REQUEST_CODE_MAIN = 20_001      // 21:30（daily_summary_time）
        const val REQUEST_CODE_FALLBACK = 20_002  // 次日 07:00（daily_summary_fallback_time）
        const val REQUEST_CODE_MIDNIGHT = 20_003  // 00:00 目标能力负反馈
        const val EXTRA_FALLBACK = "extra_fallback" // 0.4.18：区分 07:00 兜底与 21:30 主触发

        internal fun buildViewModel(context: Context): SummaryViewModel {
            val container = (context.applicationContext as AppContainerProvider).container
            return SummaryViewModel(
                todoRepository = container.pomodoroContainer.todoRepository,
                pomodoroRepository = container.pomodoroContainer.pomodoroRepository,
                sleepRepository = container.pomodoroContainer.sleepRepository,
                notePhotoRepository = container.studyContainer.notePhotoRepository,
                reviewCardRepository = container.studyContainer.reviewCardRepository,
                reviewLogRepository = container.studyContainer.reviewLogRepository,
                studyReportRepository = container.studyContainer.studyReportRepository,
                settingsRepository = container.settingsRepository,
                generator = DailySummaryGenerator(container.aiClient),
                now = { System.currentTimeMillis() },
                butlerReviewRunner = container.butlerReviewRunner,
                planFeedbackRunner = buildFeedbackRunner(context),
                budgetRepository = container.budgetContainer.budgetRepository
            )
        }

        /** 2026-12-27：目标能力负反馈执行器（每日总结与零点校准共用） */
        internal fun buildFeedbackRunner(context: Context): com.tomato.clock.domain.goal.DailyPlanFeedbackRunner {
            val container = (context.applicationContext as AppContainerProvider).container
            return com.tomato.clock.domain.goal.DailyPlanFeedbackRunner(
                goalRepository = container.pomodoroContainer.goalRepository,
                todoRepository = container.pomodoroContainer.todoRepository,
                planRepository = container.pomodoroContainer.goalPlanRepository,
                knowledgeRepository = container.pomodoroContainer.knowledgeRepository,
                replanLogRepository = container.pomodoroContainer.replanLogRepository
            )
        }

        /** 昨天 0 点 ~ 今天 0 点 */
        fun yesterdayWindow(): Pair<Long, Long> {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -1)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val start = cal.timeInMillis
            return start to start + 86_400_000L
        }

        /** 解析 "HH:mm" 到最近未来时刻 epochMillis；已过今天该时刻 → 明天 */
        fun nextTriggerAt(hhmm: String, nowMillis: Long): Long {
            val parts = hhmm.split(":")
            val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 21
            val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 30
            val cal = Calendar.getInstance()
            cal.timeInMillis = nowMillis
            cal.set(Calendar.HOUR_OF_DAY, hour); cal.set(Calendar.MINUTE, minute)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis <= nowMillis) cal.add(Calendar.DAY_OF_YEAR, 1)
            return cal.timeInMillis
        }

        /**
         * 双闹钟排程（014 主入口；Coordinator 启动、生成后滚动均调本方法）。
         * auto=false → 取消双闹钟且不做自动补生成（仅手动触发，§1 验收）。
         */
        fun scheduleNext(context: Context) {
            val container = (context.applicationContext as AppContainerProvider).container
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scope.launch {
                val s = container.settingsRepository.currentSnapshot()
                Log.i(TAG, "scheduleNext: auto=${s.dailySummaryAuto} time=${s.dailySummaryTime} fallback=${s.dailySummaryFallbackTime}")
                if (!s.dailySummaryAuto) {
                    // E-037：006 cancelTodo 构造的是 ReminderReceiver 组件的 PI，与本接收器 PI 不匹配
                    // （组件不同 PendingIntent 永不相等），故同组件同 requestCode 直接 cancel
                    cancelAlarm(context, REQUEST_CODE_MAIN)
                    cancelAlarm(context, REQUEST_CODE_FALLBACK)
                    cancelAlarm(context, REQUEST_CODE_MIDNIGHT, ACTION_PLAN_FEEDBACK)
                    return@launch
                }
                val scheduler = ReminderScheduler(context)
                val now = System.currentTimeMillis()
                val mainAt = nextTriggerAt(s.dailySummaryTime, now)
                val fallbackAt = nextTriggerAt(s.dailySummaryFallbackTime, now)
                Log.i(TAG, "scheduleNext: mainAt=$mainAt fallbackAt=$fallbackAt")
                scheduler.scheduleDaily(REQUEST_CODE_MAIN, mainAt, intentOf(context))
                scheduler.scheduleDaily(REQUEST_CODE_FALLBACK, fallbackAt, intentOf(context, fallback = true))
                // 2026-12-27 v9：日界线兜底闹钟（默认 04:00，可在设置里改），不再是固定 00:00
                val boundaryAt = com.tomato.clock.domain.goal.DayBoundary.nextBoundary(now, s.dayEndHour)
                scheduler.scheduleDaily(REQUEST_CODE_MIDNIGHT, boundaryAt, intentOf(context, ACTION_PLAN_FEEDBACK))
                // 两次闹钟都错过 → 打开 App 时补生成昨日（generateFor 内部按 date 缺失守卫，幂等）
                generateYesterdayIfMissing(context)
            }
        }

        private fun intentOf(context: Context, action: String = ACTION_GENERATE_SUMMARY, fallback: Boolean = false): Intent =
            Intent(context, SummaryAlarmReceiver::class.java).apply {
                this.action = action
                if (fallback) putExtra(EXTRA_FALLBACK, true)
            }

        private fun cancelAlarm(
            context: Context,
            requestCode: Int,
            action: String = ACTION_GENERATE_SUMMARY
        ) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            am.cancel(
                PendingIntent.getBroadcast(
                    context, requestCode, intentOf(context, action),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }

        /** 下一个 00:00（当天已过则明天） */
        fun nextMidnight(nowMillis: Long): Long {
            val cal = Calendar.getInstance()
            cal.timeInMillis = nowMillis
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis <= nowMillis) cal.add(Calendar.DAY_OF_YEAR, 1)
            return cal.timeInMillis
        }

        private suspend fun generateYesterdayIfMissing(context: Context) {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -1)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val dayStart = cal.timeInMillis
            val dayEnd = dayStart + 86_400_000L
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(dayStart))
            buildViewModel(context).generateForAndWait(date, dayStart, dayEnd)
        }
    }
}
