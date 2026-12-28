package com.tomato.clock.domain.goal

/**
 * 2026-12-27 v9 掌握度反馈校准（纯函数，可单测）：
 * 只靠「自评」容易膨胀，这里把自评降权，并掺入两类客观信号：
 * 1) 自测答题结果（答对 / 答错 / 未答）；
 * 2) 实际专注时长相对预估的偏离（持续超时通常说明没掌握）。
 * 自评与客观信号相加后再钳制，避免单次反馈把掌握度拉爆。
 */
object MasteryFeedback {

    /** 自评档位：已降权（原 熟练+6 / 一般+2 / 薄弱-4） */
    enum class SelfReport(val label: String, val masteryDelta: Int, val abilityDelta: Int) {
        PROFICIENT("熟练", 4, 1),
        AVERAGE("一般", 1, 0),
        WEAK("薄弱", -3, -1)
    }

    /** 口述题的客观结果（由用户判定，但对掌握度是独立于「感受」的一层信号） */
    enum class AnswerResult(val label: String, val masteryDelta: Int, val abilityDelta: Int) {
        CORRECT("答对", 3, 1),
        WRONG("答错", -2, -1),
        SKIPPED("未答", 0, 0)
    }

    /**
     * 专注时长偏离：实际专注 / 预估
     * - ≥1.5 倍：扣 2（严重超时，多半是没掌握在硬扛）
     * - ≤0.6 倍：加 1（明显提前完成）
     * - 其余：0
     */
    fun focusDeviationDelta(actualMinutes: Int, estimatedMinutes: Int): Int {
        if (estimatedMinutes <= 0 || actualMinutes <= 0) return 0
        val ratio = actualMinutes.toDouble() / estimatedMinutes
        return when {
            ratio >= 1.5 -> -2
            ratio <= 0.6 -> 1
            else -> 0
        }
    }

    /** 自评 + 客观信号合并（单次调整上限 ±8，下限不低于 -8） */
    fun combine(selfDelta: Int, objectiveDelta: Int): Int =
        (selfDelta + objectiveDelta).coerceIn(-8, 8)

    /** 自评 + 答题结果 → 掌握度调整量 */
    fun fromSelfTest(self: SelfReport, result: AnswerResult): Int =
        combine(self.masteryDelta, result.masteryDelta)

    /** 自评 + 答题结果 → 能力分调整量（钳制在 ±3，避免单次自测把能力分拉飞） */
    fun abilityFromSelfTest(self: SelfReport, result: AnswerResult): Int =
        (self.abilityDelta + result.abilityDelta).coerceIn(-3, 3)

    /** 自评 + 专注偏离 → 掌握度调整量 */
    fun fromFocus(self: SelfReport, actualMinutes: Int, estimatedMinutes: Int): Int =
        combine(self.masteryDelta, focusDeviationDelta(actualMinutes, estimatedMinutes))

    /** 自评 + 专注偏离 → 能力分调整量 */
    fun abilityFromFocus(self: SelfReport, actualMinutes: Int, estimatedMinutes: Int): Int =
        (self.abilityDelta + focusDeviationDelta(actualMinutes, estimatedMinutes)).coerceIn(-3, 3)

    /** 把番茄会话折算为实际专注分钟（未闭合的按计划时长计，单段最多 240 分钟） */
    fun focusMinutes(sessions: List<Triple<Long, Long?, Int>>, now: Long): Int =
        sessions.sumOf { (startedAt, endedAt, planned) ->
            val minutes = if (endedAt == null) planned
            else ((endedAt - startedAt) / 60_000L).toInt()
            minutes.coerceIn(0, 240)
        }
}
