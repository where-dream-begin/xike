package com.tomato.clock.domain.analyze

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import com.tomato.clock.ai.AiResult
import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.db.StudyReportEntity
import com.tomato.clock.data.repository.NotePhotoRepository
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.ReviewCardRepository
import com.tomato.clock.data.repository.ReviewLogRepository
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.data.repository.StudyReportRepository
import com.tomato.clock.data.repository.TodoRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SummaryViewModel(
    private val todoRepository: TodoRepository,
    private val pomodoroRepository: PomodoroRepository,
    private val sleepRepository: SleepRepository,
    private val notePhotoRepository: NotePhotoRepository,
    private val reviewCardRepository: ReviewCardRepository,
    private val reviewLogRepository: ReviewLogRepository,
    private val studyReportRepository: StudyReportRepository,
    private val settingsRepository: SettingsRepository,
    private val generator: DailySummaryGenerator,
    private val now: () -> Long,
    /** 025 T3：014 生成链成功后串接 ButlerReview（null=旧调用兼容，不追加） */
    private val butlerReviewRunner: ButlerReviewRunner? = null,
    /** 2026-12-27：每日总结负反馈——估能力、修正时长、重排明日知识点任务（null=不启用） */
    private val planFeedbackRunner: com.tomato.clock.domain.goal.DailyPlanFeedbackRunner? = null,
    /** 0.4.23：预算联动——把当日支出/月限额带入每日总结（null=不读取预算） */
    private val budgetRepository: com.tomato.clock.data.repository.BudgetRepository? = null
) : ViewModel() {

    private val busy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = busy

    /** 025 T4：本次会话生成的管家复盘（planAdjust 不持久化，仅在内存中待用户确认） */
    private val _review = MutableStateFlow<ButlerReview?>(null)
    val review: StateFlow<ButlerReview?> = _review

    /** 闹钟/手动统一入口：收集当日事实 → AI（回退本地模板）→ 幂等落库 */
    fun generateToday() {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                generateTodayInternal()
            } finally {
                busy.value = false
            }
        }
    }

    /** 0.4.18：给 BroadcastReceiver 的 goAsync 用——挂起直到落库完成，避免 onReceive 返回后任务被系统回收 */
    suspend fun generateTodayAndWait() {
        if (busy.value) return
        busy.value = true
        try {
            generateTodayInternal()
        } finally {
            busy.value = false
        }
    }

    private suspend fun generateTodayInternal() {
        val nowMillis = now()
        val date = dateString(nowMillis)
        val facts = collectFacts(date, dayStart(nowMillis), dayEnd(nowMillis))
        val existing = studyReportRepository.getByDate(date)
        val (pair, fromAi) = generateWithFallback(facts)
        val review = runCatching { butlerReviewRunner?.generate(nowMillis) }.getOrNull()
        _review.value = review
        // 2026-12-27 负反馈：用今天完成情况估能力 → 修正时长 → 重排明日知识点任务
        val feedback = runCatching {
            planFeedbackRunner?.run(
                dayStart = dayStart(nowMillis),
                dayEnd = dayEnd(nowMillis),
                replanFrom = dayEnd(nowMillis),
                now = nowMillis
            )
        }.getOrNull().orEmpty()
        val overall = ButlerReviewText.compose(pair.second, review) +
            if (feedback.isBlank()) "" else "\n\n$feedback"
        val sleep = sleepMinutes()
        val local = StatusClassifier.classify(facts.todoCompleted, facts.focusMinutes, 0, sleep)
        studyReportRepository.upsertByDate(
            StudyReportEntity(
                date = date,
                subjectSummaries = SummaryMerger.mergeSubjectSummaries(
                    oldJson = existing?.subjectSummaries ?: "[]",
                    newItems = pair.first
                ),
                overallSummary = overall,
                score = existing?.score ?: local.second,
                classification = existing?.classification ?: local.first,
                // E-038：落盘以实际生成来源为准（spec 写 aiEnabled 与 §1「AI 失败 → aiGenerated=false」矛盾）
                aiGenerated = fromAi,
                generatedAt = nowMillis
            )
        )
        Log.i("DailySummary", "upsert done date=$date generatedAt=$nowMillis fromAi=$fromAi")
    }

    /** 补生成昨日（App 启动检查调用：昨日无报告且有数据时触发一次） */
    fun generateFor(date: String, dayStartMillis: Long, dayEndMillis: Long) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                generateForInternal(date, dayStartMillis, dayEndMillis)
            } finally {
                busy.value = false
            }
        }
    }

    /** 0.4.18：接收器/排程链路可 await 的补生成，保证顺序与落库完成 */
    suspend fun generateForAndWait(date: String, dayStartMillis: Long, dayEndMillis: Long) {
        if (busy.value) return
        busy.value = true
        try {
            generateForInternal(date, dayStartMillis, dayEndMillis)
        } finally {
            busy.value = false
        }
    }

    private suspend fun generateForInternal(date: String, dayStartMillis: Long, dayEndMillis: Long) {
        if (studyReportRepository.getByDate(date) != null) return
        val facts = collectFacts(date, dayStartMillis, dayEndMillis)
        if (facts.todoCompleted == 0 && facts.focusMinutes == 0 && facts.subjects.isEmpty()) return
        val (pair, fromAi) = generateWithFallback(facts)
        // 025：补生成昨日时以当日正午为复盘感知的参考时刻
        val refNow = dayStartMillis + 12 * 3_600_000L
        val review = runCatching { butlerReviewRunner?.generate(refNow) }.getOrNull()
        _review.value = review
        // 补生成昨日时同样负反馈：以昨日表现修正时长并重排「今天」起的任务
        val feedback = runCatching {
            planFeedbackRunner?.run(
                dayStart = dayStartMillis,
                dayEnd = dayEndMillis,
                replanFrom = dayEndMillis,
                now = now()
            )
        }.getOrNull().orEmpty()
        val overall = ButlerReviewText.compose(pair.second, review) +
            if (feedback.isBlank()) "" else "\n\n$feedback"
        val local = StatusClassifier.classify(facts.todoCompleted, facts.focusMinutes, 0, null)
        studyReportRepository.upsertByDate(
            StudyReportEntity(
                date = date,
                subjectSummaries = SummaryMerger.mergeSubjectSummaries("[]", pair.first),
                overallSummary = overall,
                score = local.second,
                classification = local.first,
                aiGenerated = fromAi,
                generatedAt = now()
            )
        )
    }

    /** AI 已配置且成功 → AI 结果（fromAi=true）；否则本地模板（fromAi=false，需求 #19） */
    private suspend fun generateWithFallback(facts: DayFacts): Pair<Pair<List<SubjectSummary>, String>, Boolean> =
        when {
            !settingsRepository.currentSnapshot().aiEnabled -> generator.localFallback(facts) to false
            else -> when (val r = generator.generate(facts)) {
                is AiResult.Success -> r.data to true
                is AiResult.Failure -> generator.localFallback(facts) to false
            }
        }

    private suspend fun collectFacts(date: String, start: Long, end: Long): DayFacts {
        val completed = todoRepository.getByCompletedRange(start, end)
        val sessions = pomodoroRepository.observeSessionsInRange(start, end).first().filter { it.completed }
        // NotePhotoRepository 无 getByRange（014 §3.3 引用有误，守「唯一跨文档变更」声明改用 observeAll 过滤）
        val photos = notePhotoRepository.observeAll().first().filter { it.takenAt >= start && it.takenAt < end }
        val todoById = todoRepository.observeTodos().first().associateBy { it.id }
        val cardSubjectById = reviewCardRepository.getAll().associate { it.id to it.subject }
        val todayLogs = reviewLogRepository.getByRange(start, end)
        fun norm(s: String): String = s.ifBlank { "未分类" }
        val focusBySubject = sessions.groupBy { norm(todoById[it.todoId]?.subject ?: "") }
            .mapValues { (_, list) -> list.sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt() }
        // §1 验收：subjectSummaries 含当日全部出现过的 subject（完成待办+番茄会话+FSRS 卡片+笔记照片的并集）
        val subjectKeys = (
            completed.map { norm(it.subject) } + photos.map { norm(it.subject) } +
                focusBySubject.keys +
                todayLogs.mapNotNull { cardSubjectById[it.cardId] }.map { norm(it) }
            ).toSet()
        val subjectFacts = subjectKeys.sorted().map { s ->
            SubjectFacts(
                subject = s,
                todoCompleted = completed.count { norm(it.subject) == s },
                focusMinutes = focusBySubject[s] ?: 0,
                cardsReviewed = todayLogs.count { cardSubjectById[it.cardId]?.let { c -> norm(c) } == s },
                photosTaken = photos.count { norm(it.subject) == s }
            )
        }
        // 0.4.23：预算联动——读取当日支出与本月已用/限额（失败不影响总结生成）
        val budgetRepo = budgetRepository
        val todayExpense = if (budgetRepo != null) {
            runCatching { budgetRepo.sumByType(true, start, end) }.getOrDefault(0L)
        } else 0L
        val monthKey = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.CHINA)
            .format(java.util.Date(start))
        val monthRange = runCatching { com.tomato.clock.domain.budget.BudgetCalc.monthRange(start) }.getOrNull()
        val monthExpense = if (budgetRepo != null && monthRange != null) {
            runCatching { budgetRepo.sumByType(true, monthRange.first, monthRange.second) }.getOrNull()
        } else null
        val monthLimit = if (budgetRepo != null) {
            runCatching { budgetRepo.getMonthlyPlan(monthKey)?.monthlyLimitCents }.getOrNull()
        } else null
        return DayFacts(
            date = date,
            todoCompleted = completed.size,
            focusMinutes = focusBySubject.values.sum(),
            cardsReviewed = todayLogs.size,
            photosTaken = photos.size,
            subjects = subjectFacts,
            budgetTodayExpenseCents = todayExpense,
            budgetMonthExpenseCents = monthExpense,
            budgetMonthLimitCents = monthLimit
        )
    }

    private suspend fun sleepMinutes(): Long? =
        sleepRepository.observeRecent(1).first().firstOrNull { it.wakeAt != null }
            ?.let { (it.wakeAt!! - it.sleepAt) / 60_000 }

    private fun dateString(millis: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).format(java.util.Date(millis))

    private fun dayStart(millis: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun dayEnd(millis: Long): Long = dayStart(millis) + 86_400_000L
}
