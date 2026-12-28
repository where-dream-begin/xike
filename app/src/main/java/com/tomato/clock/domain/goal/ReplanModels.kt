package com.tomato.clock.domain.goal

import com.tomato.clock.domain.clarify.ClarifyAnswer

/**
 * 2026-12-27 v10 重新规划剩余：AI 多轮追问后重新生成的待办草稿。
 * 纯数据 + 纯函数规则，便于单测；AI 调用见 [GoalPlanAi.replan]。
 */
data class ReplanCandidate(val id: Long, val title: String, val minutes: Int)

data class ReplanDraft(
    val title: String,
    val minutes: Int,
    val dayOffset: Int,
    val priority: Int = 2,
    val knowledgePoint: String = "",
    val detail: String = ""
)

data class ReplanResult(val note: String, val drafts: List<ReplanDraft>)

object LocalReplan {

    /** 把现有未完成任务按顺序摊到每天，作为 AI 不可用时的兜底草稿 */
    fun draftsFromRemaining(candidates: List<ReplanCandidate>, dailyMinutes: Int): List<ReplanDraft> {
        val daily = dailyMinutes.coerceIn(15, 480)
        var day = 0
        var used = 0
        return candidates.map { c ->
            val minutes = c.minutes.coerceIn(5, 240)
            if (used > 0 && used + minutes > daily) {
                day += 1
                used = 0
            }
            val draft = ReplanDraft(title = c.title, minutes = minutes, dayOffset = day)
            used += minutes
            draft
        }
    }

    /** 从追问回答里推断每日可投入分钟数（找不到则沿用原值） */
    fun dailyMinutesFrom(answers: List<ClarifyAnswer>, fallback: Int): Int {
        val text = answers.joinToString(" ") { it.answer }
        val parsed = when {
            text.contains("30 分钟以内") || text.contains("15 分钟") -> 30
            text.contains("30-60") || text.contains("30 分钟") -> 45
            text.contains("1-2 小时") || text.contains("1 小时") -> 90
            text.contains("2 小时以上") -> 120
            else -> 0
        }
        return if (parsed > 0) parsed else fallback.coerceIn(15, 480)
    }

    /** 追问回答压成一段上下文，交给重排 AI */
    fun answersText(answers: List<ClarifyAnswer>): String =
        if (answers.isEmpty()) "（无额外回答）"
        else answers.joinToString("\n") { "- ${it.question} → ${it.answer}" }

    /** 把草稿转成带具体开始时间的待办（同一天内按顺序排；跨天从 0 点重新累计） */
    fun toPlannedTodos(drafts: List<ReplanDraft>, now: Long): List<PlannedTodo> {
        val dayBase = GoalPlanner.startOfDay(now)
        val usedByDay = mutableMapOf<Int, Int>()
        return drafts.sortedBy { it.dayOffset }.map { d ->
            val offset = d.dayOffset.coerceAtLeast(0)
            val used = usedByDay[offset] ?: 0
            usedByDay[offset] = used + d.minutes
            PlannedTodo(
                title = d.title,
                estimatedMinutes = d.minutes,
                startAt = dayBase + offset * GoalPlanner.DAY_MS + used * 60_000L,
                priority = d.priority,
                difficulty = 2,
                knowledgePoint = d.knowledgePoint,
                dayOffset = offset
            )
        }
    }
}
