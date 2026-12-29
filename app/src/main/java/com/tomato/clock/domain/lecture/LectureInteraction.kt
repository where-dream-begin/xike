package com.tomato.clock.domain.lecture

import kotlinx.serialization.Serializable

/**
 * 0.4.33：互动讲题模型。
 * - [LectureQuickCheck]：讲到中途插入的低难度随堂小测（单选）
 * - [LectureVariant]：讲完后的同类变式题
 * - [LectureTutorTurn]：学生「没听懂 / 追问」与 AI 回复的多轮对话记录
 */
@Serializable
data class LectureQuickCheck(
    val question: String = "",
    val options: List<String> = emptyList(),
    val answerIndex: Int = 0,
    val explanation: String = ""
)

@Serializable
data class LectureVariant(
    val question: String = "",
    val answer: String = "",
    val hint: String = "",
    val explanation: String = ""
)

enum class FollowUpMode { CONFUSED, QUESTION }

/** AI 针对某一步的补充回复（口语稿 + 可选板书）。 */
data class LectureFollowUpReply(
    val say: String,
    val board: String = ""
)

/** 辅导对话中的一轮（role: "user" / "ai"）。 */
data class LectureTutorTurn(
    val role: String,
    val text: String,
    val stepIndex: Int,
    val board: String = "",
    val label: String = ""
)

object LectureInteractionRules {
    const val MAX_TURNS = 8

    /** 保留最近 N 轮，避免上下文无限增长导致追问越来越慢。 */
    fun appendTurn(turns: List<LectureTutorTurn>, turn: LectureTutorTurn): List<LectureTutorTurn> =
        (turns + turn).takeLast(MAX_TURNS)

    /** 重讲次数较多的步骤（用于错题本/报告标记）。 */
    fun stuckStepIndices(turns: List<LectureTutorTurn>): Set<Int> =
        turns.filter { it.role == "user" && it.label == "没听懂" }.map { it.stepIndex }.toSet()

    /** 对话记录压成提示词上下文。 */
    fun historyBlock(turns: List<LectureTutorTurn>, maxChars: Int = 1800): String {
        if (turns.isEmpty()) return "（无）"
        val sb = StringBuilder()
        for (t in turns.takeLast(6)) {
            val who = if (t.role == "user") "学生" else "老师"
            sb.append(who).append("：").append(t.text.replace(Regex("\\s+"), " ").take(240))
            if (t.board.isNotBlank()) sb.append("【板书：").append(t.board.replace(Regex("\\s+"), " ").take(160)).append("】")
            sb.append('\n')
        }
        return sb.toString().take(maxChars).trim()
    }
}
