package com.tomato.clock.domain.clarify

/**
 * 2026-12-27 v10「AI 主动追问」能力（跨 AI 复用）：
 * 任何 AI（目标 / 待办 / 学科 / 管家）在信息不全时，都可以调用 ClarifyEngine 先问清再动手。
 * 这里只放纯数据与状态机，便于单测；AI 调用见 [ClarifyEngine]。
 */
enum class ClarifyScene(val label: String) {
    GOAL_REPLAN("重新规划"),
    TODO_CREATE("待办创建"),
    SUBJECT_STUDY("学科学习"),
    BUTLER_REVIEW("管家复盘"),
    GENERAL("通用")
}

/** 选项：key 为 A/B/C/D（前端展示），label 为文案 */
data class ClarifyOption(val key: String, val label: String)

data class ClarifyQuestion(
    val id: String,
    val text: String,
    val options: List<ClarifyOption> = emptyList(),
    /** 是否允许「E 其他」自由作答 */
    val allowCustom: Boolean = true,
    val hint: String = ""
)

data class ClarifyAnswer(val questionId: String, val question: String, val answer: String)

/** AI 判断结果：信息是否足够；不够则给出最多 3 个问题 */
data class ClarifyDecision(
    val sufficient: Boolean,
    val questions: List<ClarifyQuestion> = emptyList(),
    val reason: String = ""
)

/**
 * 多轮追问状态机（纯函数）：
 * round = 已提交的轮数；每轮把选择写入 history，最多 [maxRounds] 轮。
 */
data class ClarifyState(
    val scene: ClarifyScene,
    val round: Int = 0,
    val maxRounds: Int = 3,
    val questions: List<ClarifyQuestion> = emptyList(),
    val selected: Map<String, String> = emptyMap(),
    val history: List<ClarifyAnswer> = emptyList(),
    val finished: Boolean = false,
    val sufficient: Boolean = false,
    val reason: String = ""
) {

    val allAnswered: Boolean
        get() = questions.isNotEmpty() && questions.all { selected[it.id]?.isNotBlank() == true }

    /** 吃下 AI（或本地规则）的判断结果 */
    fun withDecision(decision: ClarifyDecision): ClarifyState =
        if (decision.sufficient || decision.questions.isEmpty() || round >= maxRounds) {
            copy(
                questions = emptyList(), selected = emptyMap(),
                finished = true, sufficient = decision.sufficient, reason = decision.reason
            )
        } else {
            copy(
                questions = decision.questions, selected = emptyMap(),
                finished = false, sufficient = false, reason = decision.reason
            )
        }

    fun select(questionId: String, answer: String): ClarifyState {
        val text = answer.trim()
        if (text.isEmpty()) return this
        return copy(selected = selected + (questionId to text))
    }

    /** 提交本轮：写入 history，轮数 +1；未答满则原样返回 */
    fun commitRound(): ClarifyState {
        if (!allAnswered) return this
        val added = questions.mapNotNull { q ->
            selected[q.id]?.takeIf { it.isNotBlank() }?.let { ClarifyAnswer(q.id, q.text, it) }
        }
        return copy(
            round = round + 1,
            history = history + added,
            questions = emptyList(),
            selected = emptyMap()
        )
    }

    fun historyText(): String = history.joinToString("\n") { "- ${it.question} → ${it.answer}" }
}
