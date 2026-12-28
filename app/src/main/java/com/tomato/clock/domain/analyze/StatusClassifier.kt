package com.tomato.clock.domain.analyze

/** 本地规则分类（AI 失败/未配置时的确定性回退，000 §3.4） */
object StatusClassifier {

    val VALID_CLASSES = listOf("高效专注", "稳定推进", "状态波动", "疲惫低效", "待观察")

    /**
     * 输入当日客观数据：
     * @param completedCount       当日完成待办数
     * @param focusMinutes         当日专注总分钟
     * @param aiFailureCount       当日复盘链路中 AI 失败次数（0=无感知）
     * @param sleepDurationMinutes 最近一次睡眠时长（无记录为 null）
     */
    fun classify(
        completedCount: Int,
        focusMinutes: Int,
        aiFailureCount: Int,
        sleepDurationMinutes: Long?
    ): Pair<String, Int> {
        val score = scoreOf(completedCount, focusMinutes, sleepDurationMinutes)
        val label = when {
            completedCount == 0 && focusMinutes == 0 -> "待观察"
            completedCount >= 3 && focusMinutes >= 120 -> "高效专注"
            completedCount >= 1 && focusMinutes >= 60 -> "稳定推进"
            completedCount >= 1 && focusMinutes < 60 -> "状态波动"
            else -> "疲惫低效"
        }
        return label to score
    }

    fun scoreOf(completedCount: Int, focusMinutes: Int, sleepDurationMinutes: Long?): Int {
        var score = 0
        score += (completedCount * 15).coerceAtMost(45)
        score += (focusMinutes / 4).coerceAtMost(35)
        score += when {
            sleepDurationMinutes == null -> 0
            sleepDurationMinutes in 420..540 -> 20
            sleepDurationMinutes in 360..600 -> 12
            else -> 5
        }
        return score.coerceIn(0, 100)
    }
}
