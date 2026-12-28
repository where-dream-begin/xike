package com.tomato.clock.domain.fsrs

import com.tomato.clock.domain.fsrs.fsrs.FSRS
import com.tomato.clock.domain.fsrs.fsrs.FlashCard
import com.tomato.clock.domain.fsrs.fsrs.Rating
import java.time.Instant
import java.time.ZoneId

/**
 * FSRS v6 适配层：review_cards 字段 ↔ FSRS FlashCard 的唯一转换点（000 §4.2 字段语义来源）。
 * 参考源码实际 API 为 calculate(card): List<Grade>（[Easy, Good, Hard, Again]），无 spec 示例中的
 * repeat()——按 013 §3.1 落盘硬性要求「以源码签名为准」适配，算法文件零改动。
 */
object FsrsScheduler {

    /** FSRS-6 默认参数（参考仓库 README 权威值）；期望记忆保持率 0.9 */
    const val RETENTION = 0.9
    val DEFAULT_PARAMS = doubleArrayOf(
        0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666,
        0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542
    )

    /** 000 §4.2 / 013 §4.1 新卡初始记忆强度（002 add() 落 0.0，此处按 §4.1 语义归一化） */
    private const val INITIAL_STABILITY = 2.5
    private const val INITIAL_DIFFICULTY = 2.5

    data class ScheduleResult(
        val stability: Double,
        val difficulty: Double,
        val intervalDays: Int,
        val dueAt: Long,          // nowMillis + intervalDays*86400000（T6 dueAtArithmetic）
        val phase: Int,           // 对齐 models.kt CardPhase.value：0=新增 1=重学中 2=复习中
        val elapsedDays: Int      // 落 review_logs 用
    )

    /**
     * 评分 → 新排程。输入取自 ReviewCardEntity 的现有值。
     * @param rating 1=Again 2=Hard 3=Good 4=Easy（000 §4.2 review_logs.rating 同义）
     */
    fun schedule(
        rating: Int,
        stability: Double,
        difficulty: Double,
        lastReviewAt: Long,
        reviewCount: Int,
        phase: Int,
        nowMillis: Long
    ): ScheduleResult {
        // 脏数据护栏：未来时间 → elapsedDays=0（T6 elapsedDaysAtLeastZero）；0 值 → §4.1 初始强度
        val elapsedDays = ((nowMillis - lastReviewAt) / 86_400_000L).toInt().coerceAtLeast(0)
        val seedStability = stability.takeIf { it > 0 } ?: INITIAL_STABILITY
        val seedDifficulty = difficulty.takeIf { it > 0 } ?: INITIAL_DIFFICULTY
        val fsrs = FSRS(RETENTION, DEFAULT_PARAMS.toList())
        // 新卡（phase==0）按「已记忆 elapsedDays 天的既有强度」走召回分支：
        // 参考源码 calculate() 的 Added 分支不产出稳定性/间隔（全 0），与 §4.1 的 2.5 初始语义不兼容
        val card = FlashCard(
            stability = seedStability, difficulty = seedDifficulty,
            interval = elapsedDays, reviewCount = reviewCount,
            lastReview = Instant.ofEpochMilli(lastReviewAt)
                .atZone(ZoneId.systemDefault()).toLocalDateTime(),
            phase = if (phase == 0) 2 else phase
        )
        val grade = fsrs.calculate(card).first { it.choice == toRating(rating) }
        // Again → 立即重学：interval 钳 0（dueAt=now，§7.3 当日再到期）。
        // 参考源码 Again.grade.interval 沿用旧间隔（上游显示语义），不适配重学排程，适配层钳制、不改内置文件。
        val intervalDays = if (rating == 1) 0 else grade.interval
        val normalizedPhase = when {
            rating == 1 -> 1                 // Again → 重学中
            phase == 0 -> 2                  // 新卡首次 Good 及以上 → 复习中
            else -> phase                    // 老卡保持原 phase（T6 phaseTransitions）
        }
        return ScheduleResult(
            stability = grade.stability.takeIf { it > 0 && !it.isNaN() } ?: seedStability,
            difficulty = grade.difficulty.takeIf { it > 0 && !it.isNaN() } ?: seedDifficulty,
            intervalDays = intervalDays,
            dueAt = nowMillis + intervalDays * 86_400_000L,
            phase = normalizedPhase,
            elapsedDays = elapsedDays
        )
    }

    fun toRating(rating: Int): Rating = when (rating) {
        1 -> Rating.Again; 2 -> Rating.Hard; 3 -> Rating.Good; else -> Rating.Easy
    }
}
