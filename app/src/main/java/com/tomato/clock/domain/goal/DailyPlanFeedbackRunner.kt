package com.tomato.clock.domain.goal

import com.tomato.clock.data.repository.GoalPlanRepository
import com.tomato.clock.data.repository.GoalRepository
import com.tomato.clock.data.repository.KnowledgeRepository
import com.tomato.clock.data.repository.ReplanLogRepository
import com.tomato.clock.data.repository.TodoRepository
import kotlinx.coroutines.flow.first

/**
 * 2026-12-27 每日总结·目标负反馈编排：
 * 用「指定一天」的完成情况估测能力 → 修正剩余任务预估时长 → 从指定时刻起重排知识点任务。
 * 仅当用户存在进行中的目标时生效；返回可拼进每日总结的 Markdown 片段。
 */
class DailyPlanFeedbackRunner(
    private val goalRepository: GoalRepository,
    private val todoRepository: TodoRepository,
    private val planRepository: GoalPlanRepository,
    /** 2026-12-27 v7：知识点掌握度回写（可空，便于既有测试与旧装配） */
    private val knowledgeRepository: KnowledgeRepository? = null,
    /** 2026-12-27 v7：重排原因日志 */
    private val replanLogRepository: ReplanLogRepository? = null
) {

    /**
     * @param dayStart 统计完成情况的当天 0 点
     * @param dayEnd   次日 0 点
     * @param replanFrom 重排起点（通常为 dayEnd，即「明日」）
     * @return Markdown 文本；无目标/无数据时返回空串
     */
    suspend fun run(dayStart: Long, dayEnd: Long, replanFrom: Long, now: Long): String {
        val goals = runCatching { goalRepository.observeAll().first() }.getOrDefault(emptyList())
            .filter { it.status == 0 }
        if (goals.isEmpty()) return ""

        val lines = mutableListOf<String>()
        goals.forEach { goal ->
            val plan = planRepository.get(goal.id) ?: return@forEach
            val todos = runCatching { todoRepository.getByGoal(goal.id) }.getOrDefault(emptyList())
            if (todos.isEmpty()) return@forEach

            // 只统计「已经到期」的任务：避免 21:30/07:00 触发时把今天还没做的任务误判为失败
            val dayTodos = todos.filter { t ->
                val completedToday = t.completedAt != null && t.completedAt!! in dayStart until dayEnd
                val dueToday = t.startTime != null && t.startTime!! in dayStart until dayEnd &&
                    t.startTime!! + t.estimatedMinutes * 60_000L <= now
                completedToday || dueToday
            }
            if (dayTodos.isEmpty()) return@forEach

            val outcomes = dayTodos.map { t ->
                val actual = when {
                    t.completedAt != null && t.startTime != null && t.completedAt!! > t.startTime!! ->
                        ((t.completedAt!! - t.startTime!!) / 60_000L).toInt()
                            .coerceIn(1, t.estimatedMinutes * 3)
                    // 未完成视为「超出预估仍未做完」（按 1.5 倍计入偏慢）
                    else -> (t.estimatedMinutes * 1.5f).toInt()
                }
                TaskOutcome(
                    estimatedMinutes = t.estimatedMinutes,
                    actualMinutes = actual,
                    completed = t.status == 2
                )
            }
            val fb = AbilityFeedback.evaluate(plan.currentScore, outcomes)

            // 0) 知识点掌握度：按每个知识点今天的任务表现单独修正（精准重排的基础）
            val links = knowledgeRepository?.linksForGoal(goal.id).orEmpty()
            val kpById = knowledgeRepository?.getByGoal(goal.id).orEmpty().associateBy { it.id }
            val touched = mutableSetOf<Long>()
            dayTodos.forEachIndexed { i, t ->
                val o = outcomes[i]
                val delta = when {
                    !o.completed -> -3
                    else -> MasteryFeedback.combine(
                        2, MasteryFeedback.focusDeviationDelta(o.actualMinutes, o.estimatedMinutes)
                    )
                }
                links[t.id].orEmpty().forEach { kpId ->
                    if (touched.add(kpId)) {
                        runCatching { knowledgeRepository?.addMastery(kpId, delta, now) }
                        kpById[kpId]?.let { p ->
                            val corrected = AbilityFeedback.correctedMinutes(
                                p.estimatedMinutes, fb.correctionFactor
                            )
                            if (corrected != p.estimatedMinutes) {
                                runCatching {
                                    knowledgeRepository?.adjustMinutes(kpId, corrected - p.estimatedMinutes, now)
                                }
                            }
                        }
                    }
                }
            }

            // 1) 修正剩余任务预估时长
            val remaining = todos.filter { it.status == 0 || it.status == 1 }
                .sortedBy { it.startTime ?: Long.MAX_VALUE }
            var adjusted = 0
            val corrected = remaining.map { t ->
                val m = AbilityFeedback.correctedMinutes(t.estimatedMinutes, fb.correctionFactor)
                if (m != t.estimatedMinutes) {
                    runCatching { todoRepository.adjustMinutes(t.id, m, now) }
                    adjusted++
                }
                t.id to m
            }

            // 2) 从明日起重排知识点任务（按每日预算）
            // 2026-12-27 v9：前置依赖作为硬约束，前置未完成的知识点任务不会被排到前面
            val prerequisiteMap = runCatching { knowledgeRepository?.prerequisites(goal.id) }
                .getOrNull().orEmpty()
            val orderedIds = KnowledgeGraph.orderTodos(
                corrected.map { it.first }, links, prerequisiteMap
            )
            val correctedOrdered = orderedIds.mapNotNull { id -> corrected.firstOrNull { it.first == id } }
            val replanned = GoalPlanner.replanRemaining(
                correctedOrdered, plan.dailyMinutes, goal.deadlineAt, replanFrom
            )
            replanned.forEach { (id, start) ->
                runCatching { todoRepository.reschedule(id, start, now) }
            }

            // 3) 回写能力分与结论
            runCatching { planRepository.updateAbility(goal.id, fb.newScore, fb.note, now) }

            // 4) 记录重排原因，让用户知道计划为什么变了
            runCatching {
                replanLogRepository?.add(
                    goalId = goal.id,
                    reason = "${fb.note}；更新 ${touched.size} 个知识点掌握度",
                    beforeCount = remaining.size,
                    afterCount = replanned.size,
                    movedCount = replanned.size,
                    minutesBefore = remaining.sumOf { it.estimatedMinutes },
                    minutesAfter = corrected.sumOf { it.second },
                    now = now
                )
            }

            lines += "- 「${goal.title}」${fb.note}；修正 $adjusted 项时长，重排 ${replanned.size} 项到明日之后" +
                if (touched.isNotEmpty()) "，更新 ${touched.size} 个知识点掌握度" else ""
        }
        if (lines.isEmpty()) return ""
        return buildString {
            append("### 目标能力负反馈\n")
            lines.forEach { append(it).append('\n') }
            append("\n> 明日任务已按今日表现自动修正时长并重新拆分知识点，可在目标卡片展开日历查看。")
        }
    }
}
