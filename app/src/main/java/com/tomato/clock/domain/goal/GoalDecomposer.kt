package com.tomato.clock.domain.goal

import com.tomato.clock.ai.AiResult
import java.util.Calendar

/**
 * 020 §3.4 拆解引擎：截止倒推排程 + 本地回退 + 统一入口。
 * 纯函数可单测（GoalDecomposerTest，T7）。
 */
object GoalDecomposer {

    const val MAX_SUBTASKS = 30
    private const val DAY_MS = 86_400_000L

    /**
     * 排程（纯函数）：
     * - 有截止：从今天 0 点起按每日 dailyMinutes 预算前向装填（d=used/daily 天、off=used%daily 分钟），
     *   startAt ≥ deadlineAt 的任务截断为 null（超载截断）；AI 给的 dayOffset 仅作初始值，此处全量重排。
     * - 无截止：保留 AI 已排 startAt；未排（null）的任务从今天 0 点起逐日装填。
     */
    fun scheduleByDeadline(
        subtasks: List<PlannedTodo>,
        dailyMinutes: Int,
        deadlineAt: Long?,
        now: Long
    ): List<PlannedTodo> {
        if (subtasks.isEmpty()) return emptyList()
        val daily = dailyMinutes.coerceAtLeast(1)
        val dayBase = startOfDay(now)
        if (deadlineAt == null) {
            var used = 0
            return subtasks.map { t ->
                if (t.startAt != null) t
                else {
                    val d = used / daily
                    val off = used % daily
                    used += t.estimatedMinutes
                    t.copy(startAt = dayBase + d * DAY_MS + off * 60_000L)
                }
            }
        }
        var used = 0
        return subtasks.map { t ->
            val d = used / daily
            val off = used % daily
            used += t.estimatedMinutes
            val start = dayBase + d * DAY_MS + off * 60_000L
            t.copy(startAt = if (start < deadlineAt) start else null)
        }
    }

    /** 纯函数本地回退：模板子任务（理解/练习/复盘）× 按预算分配分钟；空标题 → 空列表 */
    fun localFallback(input: DecomposeInput): List<PlannedTodo> {
        val title = input.title.trim()
        if (title.isEmpty()) return emptyList()
        val base = (input.dailyMinutes / 3).coerceIn(15, 120)
        val templates = listOf(
            "理解：$title 核心概念",
            "练习：$title 针对性训练",
            "复盘：$title 错题与要点整理"
        )
        val planned = templates.map {
            PlannedTodo(
                title = it, estimatedMinutes = base, startAt = null,
                priority = 2, difficulty = 2
            )
        }
        return scheduleByDeadline(planned, input.dailyMinutes, input.deadlineAt, input.now)
    }

    /** 统一入口：AI 成功→经 scheduleByDeadline；ai 未配置或任何失败→localFallback（回退不出本层） */
    suspend fun decompose(input: DecomposeInput, ai: GoalAiAssistant?): AiResult<List<PlannedTodo>> {
        if (ai == null) return AiResult.Success(localFallback(input))
        return when (val r = ai.decompose(input)) {
            is AiResult.Success -> AiResult.Success(
                scheduleByDeadline(r.data, input.dailyMinutes, input.deadlineAt, input.now)
            )
            is AiResult.Failure -> AiResult.Success(localFallback(input))
        }
    }

    private fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}