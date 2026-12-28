package com.tomato.clock.domain.goal

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 2026-12-27 掌握度遗忘衰减（纯函数，可单测）：
 * 掌握度只有「事件」没有「时间」会导致长期未复习的知识点被高估。
 * 这里按指数遗忘曲线把原始掌握度折算为「当前有效掌握度」，
 * 半衰期随掌握度提高而变长（更熟的知识忘得更慢）。
 */
object MasteryDecay {

    private const val DAY_MS = 86_400_000.0

    /** 半衰期（天）：掌握度 0 → 7 天，100 → 32 天，钳制在 7..45 */
    fun halfLifeDays(mastery: Int): Double =
        (7.0 + mastery.coerceIn(0, 100) * 0.25).coerceIn(7.0, 45.0)

    /**
     * 当前有效掌握度。
     * @param mastery 原始掌握度 0-100
     * @param lastReviewedAt 最近复习/自测时刻；<=0 表示未知，按不衰减处理
     * @param now 当前时刻
     */
    fun effective(mastery: Int, lastReviewedAt: Long, now: Long): Int {
        val raw = mastery.coerceIn(0, 100)
        if (lastReviewedAt <= 0L || now <= lastReviewedAt) return raw
        val days = (now - lastReviewedAt) / DAY_MS
        val halfLife = halfLifeDays(raw)
        val factor = 0.5.pow(days / halfLife)
        return (raw * factor).roundToInt().coerceIn(0, 100)
    }

    /** 是否已发生可感知的衰减（用于界面标注「已衰减」） */
    fun isDecayed(mastery: Int, effective: Int): Boolean = effective < mastery - 2
}
