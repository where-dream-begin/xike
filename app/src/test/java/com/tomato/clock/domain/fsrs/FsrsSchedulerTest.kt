package com.tomato.clock.domain.fsrs

import com.tomato.clock.domain.fsrs.fsrs.Rating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 013 T6：FsrsScheduler 适配层纯 JVM 单测（spec §6 ≥8 用例） */
class FsrsSchedulerTest {

    private val now = 1_768_000_000_000L
    private val day = 86_400_000L

    private fun schedule(
        rating: Int,
        stability: Double = 2.5,
        difficulty: Double = 2.5,
        lastReviewAt: Long = now - day,
        reviewCount: Int = 0,
        phase: Int = 0,
        nowMillis: Long = now
    ) = FsrsScheduler.schedule(
        rating, stability, difficulty, lastReviewAt, reviewCount, phase, nowMillis
    )

    @Test
    fun newCardGoodFirstReview() {
        // 初始卡（建于昨日、今日首评）Good → 稳定性在 2.5 基础上增长、进入复习中、间隔 ≥1 天
        val r = schedule(rating = 3)
        assertTrue("stability=${r.stability}", r.stability > 2.5)
        assertEquals(2, r.phase)
        assertTrue("interval=${r.intervalDays}", r.intervalDays >= 1)
    }

    @Test
    fun againShortInterval() {
        // 任一稳定卡 Again → 间隔 ≤1 天 或 phase=1（重学中）
        val r = schedule(rating = 1, stability = 38.0, lastReviewAt = now, reviewCount = 6, phase = 2)
        assertTrue("interval=${r.intervalDays} phase=${r.phase}", r.intervalDays <= 1 || r.phase == 1)
    }

    @Test
    fun dueAtArithmetic() {
        val r = schedule(rating = 3, stability = 38.0, lastReviewAt = now, reviewCount = 6, phase = 2)
        assertEquals(now + r.intervalDays * 86_400_000L, r.dueAt)
    }

    @Test
    fun elapsedDaysAtLeastZero() {
        // 脏数据：末次复习时间在未来 → elapsedDays=0 不为负
        val r = schedule(rating = 3, lastReviewAt = now + day)
        assertEquals(0, r.elapsedDays)
    }

    @Test
    fun monotonicStabilityOnGood() {
        val first = schedule(rating = 3)
        val second = schedule(
            rating = 3, stability = first.stability, difficulty = first.difficulty,
            lastReviewAt = now, reviewCount = 1, phase = first.phase, nowMillis = now + day
        )
        assertTrue("s1=${first.stability} s2=${second.stability}", second.stability >= first.stability)
    }

    @Test
    fun lapseIncreasesStabilityReset() {
        // 稳定卡 Again → 遗忘重置，stability 低于原值
        val r = schedule(rating = 1, stability = 38.0, lastReviewAt = now, reviewCount = 6, phase = 2)
        assertTrue("stability=${r.stability}", r.stability < 38.0)
    }

    @Test
    fun ratingMapping() {
        assertEquals(Rating.Again, FsrsScheduler.toRating(1))
        assertEquals(Rating.Hard, FsrsScheduler.toRating(2))
        assertEquals(Rating.Good, FsrsScheduler.toRating(3))
        assertEquals(Rating.Easy, FsrsScheduler.toRating(4))
        assertEquals(Rating.Easy, FsrsScheduler.toRating(0))
        assertEquals(Rating.Easy, FsrsScheduler.toRating(9))
    }

    @Test
    fun phaseTransitions() {
        // phase=0 卡 Good → 2；phase=1 卡 Good → 保持 1
        assertEquals(2, schedule(rating = 3, phase = 0).phase)
        assertEquals(1, schedule(rating = 3, stability = 5.0, reviewCount = 3, phase = 1).phase)
    }
}
