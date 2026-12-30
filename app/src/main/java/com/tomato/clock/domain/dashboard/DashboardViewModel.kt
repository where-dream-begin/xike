package com.tomato.clock.domain.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.data.db.StudyReportEntity
import com.tomato.clock.data.repository.BudgetRepository
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.data.repository.StudyReportRepository
import com.tomato.clock.data.repository.TodoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar

class DashboardViewModel(
    pomodoroRepository: PomodoroRepository,
    sleepRepository: SleepRepository,
    budgetRepository: BudgetRepository,
    todoRepository: TodoRepository,
    private val now: () -> Long,
    /** 融合升级：看板内嵌学习报告 */
    private val reportRepository: StudyReportRepository? = null,
    /** 0.4.48：前台应用使用时长数据源（为空时该区块显示空数据，不影响其他看板内容） */
    private val appUsageProvider: AppUsageProvider? = null
) : ViewModel() {

    /** 看板范围：false=本周（周一到今天，自然周），true=本月（按周分桶）——对应设计的分段控件 */
    private val isMonthFlow = MutableStateFlow(false)
    val isMonth: StateFlow<Boolean> = isMonthFlow

    fun setMonthRange(month: Boolean) {
        isMonthFlow.value = month
    }

    private data class Raw(
        val sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>,
        val logs: List<com.tomato.clock.data.db.SleepLogEntity>,
        val entries: List<com.tomato.clock.data.db.BudgetEntryEntity>,
        val todos: List<com.tomato.clock.data.db.TodoEntity>,
        val plans: List<com.tomato.clock.data.db.BudgetPlanEntity>
    )

    private val rawFlow = combine(
        pomodoroRepository.observeSessions(),
        sleepRepository.observeRecent(60),
        budgetRepository.observeEntries(0L, Long.MAX_VALUE),
        todoRepository.observeTodos(),
        budgetRepository.observeAllPlans()
    ) { sessions, logs, entries, todos, plans ->
        Raw(sessions, logs, entries, todos, plans)
    }

    private val reportFlow = reportRepository?.observeAll() ?: flowOf(emptyList())

    /** 0.4.48：前台应用使用时长（UsageStatsManager 查询放到 IO 线程，结果回填 StateFlow） */
    private val appUsageFlow = MutableStateFlow(AppUsageSnapshot())

    /** 0.4.62：看板实时时钟——进行中的专注会话不需要等结束/切页，专注轴随时长实时刷新 */
    private val clockTick = MutableStateFlow(0L)

    init {
        refreshAppUsage()
        viewModelScope.launch {
            while (isActive) {
                delay(5_000L)
                clockTick.value += 1L
            }
        }
    }

    fun refreshAppUsage() {
        val provider = appUsageProvider ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val snapshot = runCatching { provider.load(now()) }.getOrNull()
            if (snapshot != null) appUsageFlow.value = snapshot
        }
    }

    val data: StateFlow<DashboardData> = combine(rawFlow, isMonthFlow, reportFlow, appUsageFlow, clockTick) { raw, month, reports, usage, _ ->
        buildData(raw, month, reports, usage)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardData(
        todayFocusMinutes = 0, weekPomodoroCount = 0, monthExpenseCents = 0,
        focusBars = emptyList(), sleepLine = emptyList(), budgetBars = emptyList()
    ))

    private fun buildData(
        raw: Raw,
        month: Boolean,
        reports: List<StudyReportEntity>,
        appUsage: AppUsageSnapshot
    ): DashboardData {
        val nowMillis = now()
        val todayStart = startOfDay(nowMillis)
        // 0.4.11：本周 = 自然周（周一 00:00 → 今天），不再用滚动的「近 7 日」——否则周/月经常出现完全一样的数字
        val weekStart = startOfWeek(todayStart)
        val tomorrowStart = todayStart + DashboardAggregator.DAY_MS
        val (monthStart, monthEnd) = monthRange(nowMillis)

        val rangeStart = if (month) monthStart else weekStart
        val rangeEnd = if (month) monthEnd else tomorrowStart
        val effectiveEnd = minOf(rangeEnd, tomorrowStart)
        val bars = if (month) DashboardAggregator.monthFocusBuckets(raw.sessions, monthStart, todayStart)
        else DashboardAggregator.focusBarsRange(raw.sessions, weekStart, tomorrowStart)

        val reportBriefs = DashboardAggregator.reportBriefs(reports)
        return DashboardData(
            todayFocusMinutes = DashboardAggregator.todayFocusMinutes(raw.sessions, todayStart),
            weekPomodoroCount = DashboardAggregator.weekPomodoroCount(raw.sessions, todayStart),
            monthExpenseCents = DashboardAggregator.monthExpense(raw.entries, monthStart, monthEnd),
            focusBars = bars,
            sleepLine = DashboardAggregator.sleepLineRange(raw.logs, rangeStart, effectiveEnd),
            budgetBars = DashboardAggregator.budgetBars(raw.entries, monthStart, monthEnd),
            isMonthRange = month,
            rangeFocusMinutes = DashboardAggregator.focusRangeMinutes(raw.sessions, rangeStart, rangeEnd),
            rangePomodoroCount = DashboardAggregator.pomodoroCountInRange(raw.sessions, rangeStart, rangeEnd),
            subjectRanking = DashboardAggregator.subjectRanking(raw.sessions, raw.todos, rangeStart, rangeEnd),
            pomodoroCompletionRate = DashboardAggregator.pomodoroCompletionRate(raw.sessions, rangeStart, rangeEnd),
            todoCompletionRate = DashboardAggregator.todoCompletionRate(raw.todos, rangeStart, rangeEnd),
            sleepGoalRate = DashboardAggregator.sleepGoalRate(raw.logs, rangeStart, rangeEnd),
            monthBudgetLimitCents = raw.plans.firstOrNull { it.month == monthKey(nowMillis) }?.monthlyLimitCents ?: 0L,
            todayTimeline = DashboardAggregator.todayTimeline(raw.sessions, raw.todos, todayStart, nowMillis),
            latestReport = reportBriefs.firstOrNull(),
            recentReports = reportBriefs.take(3),
            rangeStartMillis = rangeStart,
            rangeEndMillis = effectiveEnd,
            rangeExpenseCents = DashboardAggregator.expenseInRange(raw.entries, rangeStart, rangeEnd),
            appUsage = appUsage
        )
    }

    /** 周一 00:00 为本周起点（自然周） */
    private fun startOfWeek(dayStart: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = dayStart
        val dow = cal.get(Calendar.DAY_OF_WEEK) // 1=周日 … 7=周六
        val daysFromMonday = (dow + 5) % 7
        return dayStart - daysFromMonday * DashboardAggregator.DAY_MS
    }

    private fun monthRange(millis: Long): Pair<Long, Long> {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        val start = cal.timeInMillis
        cal.add(Calendar.MONTH, 1)
        return start to cal.timeInMillis
    }

    private fun monthKey(millis: Long): String {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        return "%04d-%02d".format(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
    }

    private fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}