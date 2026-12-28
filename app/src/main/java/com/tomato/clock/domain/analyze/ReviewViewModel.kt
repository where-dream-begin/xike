package com.tomato.clock.domain.analyze

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.ai.AiResult
import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.data.repository.StudyReportRepository
import com.tomato.clock.data.repository.TodoRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface ReviewState {
    data object Idle : ReviewState
    data object Loading : ReviewState
    data class QuestionReady(val question: String, val fromAi: Boolean) : ReviewState
    data class Analyzed(val label: String, val score: Int, val fromAi: Boolean) : ReviewState
    data class Failed(val message: String) : ReviewState
}

class ReviewViewModel(
    private val todoRepository: TodoRepository,
    private val pomodoroRepository: PomodoroRepository,
    private val studyReportRepository: StudyReportRepository,
    private val settingsRepository: SettingsRepository,
    private val sleepRepository: SleepRepository,
    private val assistant: ReviewAssistant,
    private val now: () -> Long
) : ViewModel() {

    private val state = MutableStateFlow<ReviewState>(ReviewState.Idle)
    val reviewState: StateFlow<ReviewState> = state

    private var pendingQuestion: String? = null

    /** 待办完成时触发（000 §4.2 StudyReportEntity.date 用本地日历日） */
    fun startReview(todoId: Long) {
        if (state.value is ReviewState.Loading) return
        state.value = ReviewState.Loading
        viewModelScope.launch {
            val facts = collectFacts()
            val enabled = settingsRepository.currentSnapshot().aiEnabled
            when {
                !enabled -> enterQuestion(
                    ReviewAssistant.FALLBACK_QUESTIONS[facts.completedCount % 3], fromAi = false
                )
                else -> when (val r = assistant.generateQuestion(facts, now())) {
                    is AiResult.Success -> enterQuestion(r.data, fromAi = true)
                    is AiResult.Failure -> enterQuestion(
                        ReviewAssistant.FALLBACK_QUESTIONS[facts.completedCount % 3], fromAi = false
                    )
                }
            }
        }
    }

    private fun enterQuestion(question: String, fromAi: Boolean) {
        pendingQuestion = question
        state.value = ReviewState.QuestionReady(question, fromAi)
    }

    /** 提交回答：AI 分类；任何 AI 失败 → 本地规则分类兜底，报告行一律落库 */
    fun submitAnswers(answers: String) {
        if (state.value !is ReviewState.QuestionReady) return
        viewModelScope.launch {
            val facts = collectFacts()
            val enabled = settingsRepository.currentSnapshot().aiEnabled
            // E-027 修复：spec 原文把 Pair 与 AiResult 混在同一 when，result 推断为 Any 后解构失败；
            // 统一为 AiResult<Pair<String,Int>>，未配置走 Disabled 短路（同一本地回退路径，无 AI 调用）
            val result: AiResult<Pair<String, Int>> = when {
                !enabled -> AiResult.Failure.Disabled
                else -> assistant.classifyStatus(facts, answers, now())
            }
            val fromAi = result is AiResult.Success
            val (label, score) = if (result is AiResult.Success) result.data else localFallback(facts)
            saveReport(label, score, fromAi)
            state.value = ReviewState.Analyzed(label, score, fromAi)
        }
    }

    private suspend fun collectFacts(): ReviewAssistant.DayFacts {
        val nowMillis = now()
        val dayStart = startOfDay(nowMillis)
        val completed = todoRepository.getByCompletedRange(dayStart, dayStart + 86_400_000L).size
        val sessions = pomodoroRepository.observeSessionsInRange(dayStart, dayStart + 86_400_000L).first()
        val focusMinutes = sessions.filter { it.completed }
            .sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()
        val lastSleep = sleepRepository.observeRecent(1).first().firstOrNull { it.wakeAt != null }
        val sleepMinutes = lastSleep?.let { (it.wakeAt!! - it.sleepAt) / 60_000 }
        return ReviewAssistant.DayFacts(completed, focusMinutes, sleepMinutes)
    }

    private suspend fun localFallback(facts: ReviewAssistant.DayFacts): Pair<String, Int> =
        StatusClassifier.classify(facts.completedCount, facts.focusMinutes, 0, facts.sleepDurationMinutes)

    private suspend fun saveReport(label: String, score: Int, fromAi: Boolean) {
        val nowMillis = now()
        studyReportRepository.upsertByDate(
            com.tomato.clock.data.db.StudyReportEntity(
                date = dateString(nowMillis),
                subjectSummaries = "[]",           // 014 负责补写
                overallSummary = "",
                score = score,
                classification = label,
                aiGenerated = fromAi,
                generatedAt = nowMillis
            )
        )
    }

    private fun dateString(millis: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).format(java.util.Date(millis))

    private fun startOfDay(millis: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun dismiss() {
        state.value = ReviewState.Idle
    }
}
