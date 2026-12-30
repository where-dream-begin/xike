package com.tomato.clock.domain.dashboard

import com.tomato.clock.data.db.StudyReportEntity

/** 图表数据投影（UI 只消费本类型，禁止 import data.db） */
data class DailyFocusPoint(val dayStartMillis: Long, val minutes: Int)
data class DailySleepPoint(val dayStartMillis: Long, val hours: Double)
data class CategorySpend(val category: String, val amountCents: Long)
data class SubjectFocus(val subject: String, val minutes: Int, val pomodoros: Int)

/** 看板「今日专注时间轴」的一段（按 startedAt 升序） */
data class FocusTimelineItem(
    val id: Long,
    val startAt: Long,
    val endAt: Long,
    val minutes: Int,
    val label: String,
    val subject: String,
    val completed: Boolean,
    /** 0.4.62：是否正在进行中（endAt / minutes 随当前时间实时更新） */
    val ongoing: Boolean = false
)

/** 看板内嵌学习报告摘要 */
data class ReportBrief(
    val date: String,
    val score: Int,
    val classification: String,
    val summary: String,
    val generatedAt: Long
)

data class DashboardData(
    val todayFocusMinutes: Int,
    val weekPomodoroCount: Int,
    val monthExpenseCents: Long,
    val focusBars: List<DailyFocusPoint>,    // 本周：恒 7 项；本月：按周分桶（1-7 / 8-14 / …）
    val sleepLine: List<DailySleepPoint>,    // 仅含有闭合记录的日子（缺数据日不出现）
    val budgetBars: List<CategorySpend>,     // 本月支出按类目降序
    // —— 墨刻看板新增（design/inkwell/dashboard.html）：三率 / 学科排行 / 预算限额 ——
    val isMonthRange: Boolean = false,
    val rangeFocusMinutes: Int = 0,
    val rangePomodoroCount: Int = 0,
    val subjectRanking: List<SubjectFocus> = emptyList(),
    val pomodoroCompletionRate: Int = 0,
    val todoCompletionRate: Int = 0,
    val sleepGoalRate: Int = 0,
    val monthBudgetLimitCents: Long = 0L,
    // —— 融合升级：看板内嵌报告 + 今日专注时间轴 ——
    val todayTimeline: List<FocusTimelineItem> = emptyList(),
    val latestReport: ReportBrief? = null,
    val recentReports: List<ReportBrief> = emptyList(),
    /** 0.4.11：当前选择范围（周/月）的起止与范围内支出；顶部汇总、睡眠折线都跟范围走 */
    val rangeStartMillis: Long = 0L,
    val rangeEndMillis: Long = 0L,
    val rangeExpenseCents: Long = 0L,
    /** 0.4.48：今天 / 本周 / 本月 前台应用使用时长 */
    val appUsage: AppUsageSnapshot = AppUsageSnapshot()
)

object DashboardAggregator {

    const val DAY_MS = 86_400_000L

    /** 近 7 日逐日专注分钟（completed 会话按 startedAt 落日；无关联自由会话按自身 startedAt） */
    fun focusBars7(sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>, todayStart: Long): List<DailyFocusPoint> {
        val days = (6 downTo 0).map { todayStart - it * 86_400_000L }
        return days.map { dayStart ->
            val dayEnd = dayStart + 86_400_000L
            val minutes = sessions.filter { it.completed && it.startedAt in dayStart until dayEnd }
                .sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()
            DailyFocusPoint(dayStart, minutes)
        }
    }

    /** 近 7 日逐日睡眠小时（仅闭合记录；起点 sleepAt 落日） */
    fun sleepLine7(logs: List<com.tomato.clock.data.db.SleepLogEntity>, todayStart: Long): List<DailySleepPoint> =
        sleepLineRange(logs, todayStart - 6 * 86_400_000L, todayStart + 86_400_000L)

    /** 任意 [rangeStart, rangeEnd) 内逐日睡眠小时（仅闭合记录，缺数据日不出点） */
    fun sleepLineRange(
        logs: List<com.tomato.clock.data.db.SleepLogEntity>, rangeStart: Long, rangeEnd: Long
    ): List<DailySleepPoint> {
        val out = ArrayList<DailySleepPoint>()
        var dayStart = rangeStart
        while (dayStart < rangeEnd) {
            val dayEnd = dayStart + 86_400_000L
            logs.filter { it.wakeAt != null && it.sleepAt in dayStart until dayEnd }
                .maxByOrNull { it.sleepAt }
                ?.let { out += DailySleepPoint(dayStart, (it.wakeAt!! - it.sleepAt) / 3_600_000.0) }
            dayStart = dayEnd
        }
        return out
    }

    /** 任意区间逐日专注分钟（用于「本周」= 周一到今天） */
    fun focusBarsRange(
        sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>, rangeStart: Long, rangeEnd: Long
    ): List<DailyFocusPoint> {
        val out = ArrayList<DailyFocusPoint>()
        var dayStart = rangeStart
        while (dayStart < rangeEnd) {
            val dayEnd = dayStart + 86_400_000L
            val minutes = sessions.filter { it.completed && it.startedAt in dayStart until dayEnd }
                .sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()
            out += DailyFocusPoint(dayStart, minutes)
            dayStart = dayEnd
        }
        return out
    }

    /** 任意区间支出合计 */
    fun expenseInRange(
        entries: List<com.tomato.clock.data.db.BudgetEntryEntity>, rangeStart: Long, rangeEnd: Long
    ): Long = entries.filter { it.isExpense && it.spentAt in rangeStart until rangeEnd }.sumOf { it.amountCents }

    /** 本月（monthStart..monthEnd）支出按类目汇总降序 */
    fun budgetBars(
        entries: List<com.tomato.clock.data.db.BudgetEntryEntity>,
        monthStart: Long, monthEnd: Long
    ): List<CategorySpend> =
        entries.asSequence()
            .filter { it.isExpense && it.spentAt in monthStart until monthEnd }
            .groupBy { it.category.ifBlank { "未分类" } }
            .map { (cat, list) -> CategorySpend(cat, list.sumOf { it.amountCents }) }
            .sortedByDescending { it.amountCents }
            .toList()

    fun weekPomodoroCount(sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>, todayStart: Long): Int =
        sessions.count { it.completed && it.startedAt >= todayStart - 6 * 86_400_000L }

    fun todayFocusMinutes(sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>, todayStart: Long): Int =
        sessions.filter { it.completed && it.startedAt >= todayStart }
            .sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()

    fun monthExpense(entries: List<com.tomato.clock.data.db.BudgetEntryEntity>, monthStart: Long, monthEnd: Long): Long =
        entries.filter { it.isExpense && it.spentAt in monthStart until monthEnd }.sumOf { it.amountCents }

    // ———————————————————— 墨刻看板：三率 / 学科排行 / 月范围 ————————————————————

    /** 区间内 completed 会话的专注分钟合计 */
    fun focusRangeMinutes(
        sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>,
        rangeStart: Long, rangeEnd: Long
    ): Int = sessions.filter { it.completed && it.startedAt in rangeStart until rangeEnd }
        .sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()

    /** 区间内完成的番茄个数 */
    fun pomodoroCountInRange(
        sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>,
        rangeStart: Long, rangeEnd: Long
    ): Int = sessions.count { it.completed && it.startedAt in rangeStart until rangeEnd }

    /** 本月按周分桶（1-7 / 8-14 / 15-21 / 22-28 / 29-月末），仅到 todayStart 所在桶为止 */
    fun monthFocusBuckets(
        sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>,
        monthStart: Long, todayStart: Long
    ): List<DailyFocusPoint> {
        val buckets = mutableListOf<DailyFocusPoint>()
        var start = monthStart
        while (start <= todayStart) {
            val end = minOf(start + 7 * DAY_MS, todayStart + DAY_MS)
            buckets += DailyFocusPoint(start, focusRangeMinutes(sessions, start, end))
            start += 7 * DAY_MS
        }
        return buckets
    }

    /** 区间内 completed 会话按学科聚合（todoId 取 subject；空/无待办归「未分类」/「自由专注」），分钟降序 */
    fun subjectRanking(
        sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>,
        todos: List<com.tomato.clock.data.db.TodoEntity>,
        rangeStart: Long, rangeEnd: Long
    ): List<SubjectFocus> {
        val subjectById = todos.associate { it.id to it.subject }
        return sessions.filter { it.completed && it.startedAt in rangeStart until rangeEnd }
            .groupBy { s ->
                val raw = s.todoId?.let { subjectById[it] }
                when {
                    s.todoId == null -> "自由专注"
                    raw.isNullOrBlank() -> "未分类"
                    else -> raw
                }
            }
            .map { (subject, list) -> SubjectFocus(
                subject = subject,
                minutes = list.sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt(),
                pomodoros = list.size
            ) }
            .sortedWith(compareByDescending<SubjectFocus> { it.minutes }.thenByDescending { it.pomodoros }.thenBy { it.subject })
    }

    /** 番茄完成率：区间内开始的会话中 completed 占比（无会话 → 0） */
    fun pomodoroCompletionRate(
        sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>,
        rangeStart: Long, rangeEnd: Long
    ): Int {
        val inRange = sessions.filter { it.startedAt in rangeStart until rangeEnd }
        if (inRange.isEmpty()) return 0
        return inRange.count { it.completed } * 100 / inRange.size
    }

    /** 待办完成率：区间内创建的待办中 status==2 占比（无待办 → 0） */
    fun todoCompletionRate(
        todos: List<com.tomato.clock.data.db.TodoEntity>,
        rangeStart: Long, rangeEnd: Long
    ): Int {
        val inRange = todos.filter { it.createdAt in rangeStart until rangeEnd }
        if (inRange.isEmpty()) return 0
        return inRange.count { it.status == 2 } * 100 / inRange.size
    }

    /** 作息达标率：区间内闭合睡眠记录中时长落在 7–9 小时（420..540 分）的占比（无记录 → 0） */
    fun sleepGoalRate(
        logs: List<com.tomato.clock.data.db.SleepLogEntity>,
        rangeStart: Long, rangeEnd: Long
    ): Int {
        val closed = logs.filter { it.wakeAt != null && it.sleepAt in rangeStart until rangeEnd }
        if (closed.isEmpty()) return 0
        val hit = closed.count { val d = it.wakeAt!! - it.sleepAt; d in 420 * 60_000L..540 * 60_000L }
        return hit * 100 / closed.size
    }

    /**
     * 今日专注时间轴：今天开始的会话（含进行中与中途放弃），带待办标题/学科。
     * 0.4.62：进行中的会话以 [now] 作为实时结束时间与时长，配合看板定时刷新即可实时显示今日专注轴。
     */
    fun todayTimeline(
        sessions: List<com.tomato.clock.data.db.PomodoroSessionEntity>,
        todos: List<com.tomato.clock.data.db.TodoEntity>,
        todayStart: Long,
        now: Long = todayStart
    ): List<FocusTimelineItem> {
        val todoById = todos.associateBy { it.id }
        return sessions.filter { it.startedAt in todayStart until todayStart + DAY_MS }
            .sortedBy { it.startedAt }
            .map { s ->
                val todo = s.todoId?.let { todoById[it] }
                val ongoing = s.endedAt == null
                val end = s.endedAt ?: maxOf(s.startedAt, now)
                FocusTimelineItem(
                    id = s.id, startAt = s.startedAt, endAt = end,
                    minutes = ((end - s.startedAt) / 60_000).toInt().coerceAtLeast(0),
                    label = todo?.title ?: "自由专注",
                    subject = todo?.subject?.ifBlank { "未分类" } ?: "自由专注",
                    completed = s.completed,
                    ongoing = ongoing
                )
            }
    }

    /** 学习报告摘要：按日期倒序（最近 3 条），第一条即最新报告 */
    fun reportBriefs(reports: List<StudyReportEntity>): List<ReportBrief> =
        reports.sortedWith(compareByDescending<StudyReportEntity> { it.date }.thenByDescending { it.generatedAt })
            .map { r ->
                ReportBrief(
                    date = r.date, score = r.score, classification = r.classification,
                    summary = r.overallSummary, generatedAt = r.generatedAt
                )
            }
}