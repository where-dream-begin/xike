package com.tomato.clock.domain.state

import kotlin.math.ceil

/** 022 §3.4 四问快照（纯函数，供 023 推荐 / 025 复盘消费；不做展示文案生成） */
data class FourQuestions(
    val whereAmI: String,
    val howFar: String,
    val nextAction: String,
    val whatLearned: String
) {
    companion object {
        private const val DAY_MS = 86_400_000L

        fun build(
            state: UserStateJson,
            nearestDeadlineAt: Long?,
            remainingTodos: Int,
            now: Long
        ): FourQuestions {
            val active = state.goalState.active
            val whereAmI = when {
                active > 0 -> "正在推进 $active 个目标，还有 $remainingTodos 项待办没做完（近7日已完成 ${state.todoState.done7d} 项）。"
                remainingTodos > 0 -> "还没有设目标，但手上有 $remainingTodos 项待办。"
                else -> "目前没有进行中的目标，待办也已清空。"
            }
            val days = when {
                nearestDeadlineAt != null ->
                    ceil((nearestDeadlineAt - now).coerceAtLeast(0L).toDouble() / DAY_MS).toInt()
                state.goalState.nearestDeadlineDays >= 0 -> state.goalState.nearestDeadlineDays
                else -> -1
            }
            val howFar = when {
                days >= 0 && state.goalState.atRisk.isNotEmpty() ->
                    "离最近截止还有 $days 天，${state.goalState.atRisk.first()} 有点危险，得加把劲。"
                days >= 0 -> "离最近截止还有 $days 天，剩 $remainingTodos 项待办。"
                else -> "暂时没有截止日期，剩下的 $remainingTodos 项待办可以自己排。"
            }
            val nextAction = when {
                state.goalState.atRisk.isNotEmpty() ->
                    "先啃最危险的那块：${state.goalState.atRisk.first()}，拿下一个小步骤。"
                state.performance.weakPoints.isNotEmpty() ->
                    "先补一补薄弱点「${state.performance.weakPoints.first()}」，做 1 个番茄。"
                remainingTodos > 0 -> "从待办里挑 1 件小事，先专注 25 分钟。"
                else -> "花 2 分钟写下今天最想推进的一件事。"
            }
            val whatLearned = buildString {
                val w = state.performance.weakPoints.take(2)
                val s = state.performance.strongPoints.take(2)
                if (w.isEmpty() && s.isEmpty()) append("还没有足够的学习记录，先完成 1 次专注或对话。")
                if (w.isNotEmpty()) append("薄弱点：${w.joinToString("、")}。")
                if (s.isNotEmpty()) {
                    if (isNotEmpty()) append(" ")
                    append("强项：${s.joinToString("、")}。")
                }
            }
            return FourQuestions(whereAmI, howFar, nextAction, whatLearned)
        }
    }
}
