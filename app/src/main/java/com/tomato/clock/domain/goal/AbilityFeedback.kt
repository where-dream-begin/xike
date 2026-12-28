package com.tomato.clock.domain.goal

import kotlin.math.roundToInt

/**
 * 2026-12-27 能力负反馈（每日总结调用）：
 * 用「当天完成待办」的完成率与实际耗时，估测能力变化 → 修正后续任务预估时长。
 * 纯函数，可单测，不做 IO。
 */
data class TaskOutcome(
    val estimatedMinutes: Int,
    val actualMinutes: Int,
    val completed: Boolean
)

data class AbilityFeedbackResult(
    val delta: Int,              // 能力分变化（-5..+5）
    val newScore: Int,           // 修正后的能力分
    val correctionFactor: Float, // 后续任务时长修正系数（0.7..1.4）
    val completionRate: Float,   // 当日完成率
    val note: String             // 结论（写入目标规划摘要）
)

object AbilityFeedback {

    /** 单日能力调整上限，避免一次异常数据把画像带偏 */
    private const val MAX_DAILY_DELTA = 5

    fun evaluate(baseScore: Int, outcomes: List<TaskOutcome>): AbilityFeedbackResult {
        if (outcomes.isEmpty()) {
            return AbilityFeedbackResult(0, baseScore, 1f, 0f, "今日无目标任务，能力分不变")
        }
        val completionRate = outcomes.count { it.completed }.toFloat() / outcomes.size
        // 实际/预估：>1 表示比预估更慢（能力偏弱），<1 表示更快
        val ratios = outcomes.filter { it.actualMinutes > 0 && it.estimatedMinutes > 0 }
            .map { (it.actualMinutes.toFloat() / it.estimatedMinutes).coerceIn(0.3f, 2.5f) }
        val avgRatio = if (ratios.isEmpty()) 1f else ratios.average().toFloat()

        val completionDelta = (completionRate - 0.6f) * 6f            // 完成率 0..1 → -3.6..+2.4
        val speedDelta = ((1f - avgRatio) * 4f).coerceIn(-2f, 2f)      // 比预估快加分，慢扣分
        val delta = (completionDelta + speedDelta).roundToInt()
            .coerceIn(-MAX_DAILY_DELTA, MAX_DAILY_DELTA)
        val newScore = (baseScore + delta).coerceIn(0, 100)
        // 平滑修正：新预估 = 旧预估 × (0.6 + 0.4 × 实际/预估)，并限制在 0.7~1.4
        val factor = (0.6f + 0.4f * avgRatio).coerceIn(0.7f, 1.4f)
        val note = buildString {
            append("完成率 ${(completionRate * 100).roundToInt()}%")
            append("，用时为预估的 ${(avgRatio * 100).roundToInt()}%")
            append("，能力分 $baseScore→$newScore")
            if (delta > 0) append("（进步 +$delta）") else if (delta < 0) append("（回调 $delta）")
        }
        return AbilityFeedbackResult(delta, newScore, factor, completionRate, note)
    }

    /** 修正单条任务的预估分钟（5..480） */
    fun correctedMinutes(estimated: Int, factor: Float): Int =
        (estimated * factor).roundToInt().coerceIn(5, 480)
}
