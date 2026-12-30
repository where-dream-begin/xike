package com.tomato.clock.domain.analyze

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.ai.AiResult
import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.repository.AiMemoryRepository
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

    /**
     * 0.4.63：教练式两轮追问。
     * round=1 首次关键问题；round=2 根据第一轮回答生成的追问。
     */
    data class QuestionReady(
        val question: String,
        val fromAi: Boolean,
        val observation: String = "",
        val scenario: ReviewScenario = ReviewScenario.COMPLETED_SMOOTH,
        val round: Int = 1,
        val previousQuestion: String = "",
        val previousAnswer: String = ""
    ) : ReviewState

    /** 0.4.63：复盘结果 = 状态判定 + 可执行建议 + 已沉淀的行动规则 */
    data class Analyzed(
        val label: String,
        val score: Int,
        val fromAi: Boolean,
        val observation: String = "",
        val advice: String = "",
        val rule: String = "",
        val ruleSaved: Boolean = false,
        val scenario: ReviewScenario = ReviewScenario.COMPLETED_SMOOTH
    ) : ReviewState

    data class Failed(val message: String) : ReviewState
}

class ReviewViewModel(
    private val todoRepository: TodoRepository,
    private val pomodoroRepository: PomodoroRepository,
    private val studyReportRepository: StudyReportRepository,
    private val settingsRepository: SettingsRepository,
    private val sleepRepository: SleepRepository,
    private val assistant: ReviewAssistant,
    private val now: () -> Long,
    /** 0.4.63：行动规则写入长期记忆（null 时不落规则，旧测试兼容） */
    private val memoryRepository: AiMemoryRepository? = null
) : ViewModel() {

    private val state = MutableStateFlow<ReviewState>(ReviewState.Idle)
    val reviewState: StateFlow<ReviewState> = state

    private var pendingContext: TodoReviewContext? = null
    private var pendingFirstQuestion: String = ""
    private var pendingFirstAnswer: String = ""
    private var pendingFollowQuestion: String = ""

    /** 待办完成 / 专注结束时触发：先采集本次待办事实 → 判定场景 → 给观察 + 1 个关键问题 */
    fun startReview(todoId: Long) {
        if (state.value is ReviewState.Loading) return
        state.value = ReviewState.Loading
        viewModelScope.launch {
            val ctx = collectContext(todoId)
            pendingContext = ctx
            pendingFirstQuestion = ""
            pendingFirstAnswer = ""
            pendingFollowQuestion = ""
            val observation = ReviewCoach.observation(ctx)
            val localQuestion = ReviewCoach.firstQuestion(ctx.scenario)
            val enabled = settingsRepository.currentSnapshot().aiEnabled
            val (question, fromAi) = if (!enabled) {
                localQuestion to false
            } else {
                when (val r = assistant.generateCoachQuestion(ctx, now())) {
                    is AiResult.Success -> r.data to true
                    is AiResult.Failure -> localQuestion to false
                }
            }
            pendingFirstQuestion = question
            state.value = ReviewState.QuestionReady(
                question = question,
                fromAi = fromAi,
                observation = observation,
                scenario = ctx.scenario,
                round = 1
            )
        }
    }

    /**
     * 0.4.63：教练式提交。
     * - 第 1 轮回答 → 生成 1 个追问（QuestionReady round=2）；
     * - 第 2 轮回答 → 生成建议与行动规则、落库报告与行动规则（Analyzed）。
     */
    fun submitAnswers(answers: String) {
        val current = state.value as? ReviewState.QuestionReady ?: return
        val ctx = pendingContext ?: return
        val text = answers.trim()
        if (current.round <= 1) {
            pendingFirstAnswer = text
            state.value = ReviewState.Loading
            viewModelScope.launch {
                val enabled = settingsRepository.currentSnapshot().aiEnabled
                val localFollow = ReviewCoach.followUpQuestion(ctx.scenario, text, ctx)
                val (follow, fromAi) = if (!enabled) {
                    localFollow to false
                } else {
                    when (val r = assistant.generateCoachFollowUp(ctx, current.question, text, now())) {
                        is AiResult.Success -> r.data to true
                        is AiResult.Failure -> localFollow to false
                    }
                }
                pendingFollowQuestion = follow
                state.value = ReviewState.QuestionReady(
                    question = follow,
                    fromAi = fromAi,
                    observation = current.observation,
                    scenario = ctx.scenario,
                    round = 2,
                    previousQuestion = current.question,
                    previousAnswer = text
                )
            }
        } else {
            state.value = ReviewState.Loading
            viewModelScope.launch {
                val enabled = settingsRepository.currentSnapshot().aiEnabled
                val facts = collectFacts()
                val localLabelScore = localFallback(facts)
                val localAdvice = ReviewCoach.localAdvice(ctx, pendingFirstAnswer, text)
                val localRule = ReviewCoach.localRule(ctx, pendingFirstAnswer, text)
                val result: AiResult<ReviewAssistant.CoachResult> = if (!enabled) {
                    AiResult.Failure.Disabled
                } else {
                    assistant.generateCoachResult(
                        ctx = ctx,
                        facts = facts,
                        firstQuestion = current.previousQuestion.ifBlank { pendingFirstQuestion },
                        firstAnswer = current.previousAnswer.ifBlank { pendingFirstAnswer },
                        followQuestion = pendingFollowQuestion.ifBlank { current.question },
                        followAnswer = text,
                        nowMillis = now()
                    )
                }
                val coach = when (result) {
                    is AiResult.Success -> result.data
                    is AiResult.Failure -> ReviewAssistant.CoachResult(
                        label = localLabelScore.first,
                        score = localLabelScore.second,
                        advice = localAdvice,
                        rule = localRule,
                        fromAi = false
                    )
                }
                val advice = coach.advice.ifBlank { localAdvice }
                val rawRule = coach.rule.ifBlank { localRule }.trim()
                val rule = if (rawRule.startsWith("规则")) rawRule else "规则：$rawRule"
                saveReport(coach.label, coach.score, coach.fromAi)
                val saved = ActionRuleStore.save(memoryRepository, ctx.todoId, ctx.title, rule, now())
                state.value = ReviewState.Analyzed(
                    label = coach.label,
                    score = coach.score,
                    fromAi = coach.fromAi,
                    observation = current.observation,
                    advice = advice,
                    rule = rule,
                    ruleSaved = saved,
                    scenario = ctx.scenario
                )
            }
        }
    }

    /** 采集本次待办 + 专注会话，判定属于四类场景中的哪一类 */
    private suspend fun collectContext(todoId: Long): TodoReviewContext {
        val nowMillis = now()
        val todo = runCatching { todoRepository.get(todoId) }.getOrNull()
        val sessions = runCatching {
            pomodoroRepository.observeSessions().first().filter { it.todoId == todoId }
        }.getOrDefault(emptyList())
        val actualMinutes = sessions.sumOf { s ->
            val end = s.endedAt ?: nowMillis
            ((end - s.startedAt).coerceAtLeast(0L) / 60_000L)
        }.toInt()
        val failedAttempts = sessions.count { !it.completed }
        // todo 记录缺失时（旧测试/刚删除）按已完成处理，避免误判成「未完成」
        val completed = todo == null || todo.status == 2 || todo.completedAt != null
        val ageDays = if (todo != null) {
            ((nowMillis - todo.createdAt).coerceAtLeast(0L) / 86_400_000L).toInt()
        } else 0
        val estimated = todo?.estimatedMinutes ?: 0
        val scenario = ReviewCoach.classify(completed, estimated, actualMinutes, failedAttempts, ageDays)
        return TodoReviewContext(
            todoId = todoId,
            title = todo?.title?.takeIf { it.isNotBlank() } ?: "这个待办",
            subject = todo?.subject.orEmpty(),
            estimatedMinutes = estimated,
            actualMinutes = actualMinutes,
            completed = completed,
            failedAttempts = failedAttempts,
            ageDays = ageDays,
            scenario = scenario
        )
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
