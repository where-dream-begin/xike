package com.tomato.clock.domain.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 022 T6 PassiveTriggerTest（A6 被动触发检测） */
class PassiveTriggerTest {

    private val none = emptyList<String>()

    @Test fun twoConsecutiveLowRatios_triggersTooFine() {
        val (hit, reason) = PassiveTriggerDetector.shouldSuggestSplit(
            listOf(25 to 25, 10 to 25, 12 to 25), none
        )
        assertEquals(true, hit)
        assertEquals(PassiveTriggerDetector.REASON_TOO_FINE, reason)
    }

    @Test fun singleLowRatio_doesNotTrigger() {
        val (hit, reason) = PassiveTriggerDetector.shouldSuggestSplit(listOf(25 to 25, 10 to 25), none)
        assertFalse(hit)
        assertEquals("", reason)
    }

    @Test fun recoveredLastSession_doesNotTrigger() {
        val (hit, _) = PassiveTriggerDetector.shouldSuggestSplit(
            listOf(10 to 25, 12 to 25, 25 to 25), none
        )
        assertFalse(hit)
    }

    @Test fun ratioExactlySixty_isNotBelowThreshold() {
        val (hit, _) = PassiveTriggerDetector.shouldSuggestSplit(listOf(15 to 25, 15 to 25), none)
        assertFalse(hit)
    }

    @Test fun zeroPlannedIsGuarded() {
        val (hit, _) = PassiveTriggerDetector.shouldSuggestSplit(listOf(0 to 0, 0 to 0), none)
        assertFalse(hit)
    }

    @Test fun threeWeakExpressions_triggersTooHard() {
        val (hit, reason) = PassiveTriggerDetector.shouldSuggestSplit(
            emptyList(), listOf("这题太难了", "我完全不会", "看不懂解析")
        )
        assertEquals(true, hit)
        assertEquals(PassiveTriggerDetector.REASON_TOO_HARD, reason)
    }

    @Test fun twoWeakExpressions_notEnough() {
        val (hit, _) = PassiveTriggerDetector.shouldSuggestSplit(emptyList(), listOf("太难了", "不会"))
        assertFalse(hit)
    }

    @Test fun weakExpressionsOutsideLastTenIgnored() {
        val texts = listOf("太难了", "不会", "看不懂") + List(10) { "今天还行" }
        val (hit, _) = PassiveTriggerDetector.shouldSuggestSplit(emptyList(), texts)
        assertFalse(hit)
    }

    @Test fun tooFineTakesPrecedenceOverTooHard() {
        val (hit, reason) = PassiveTriggerDetector.shouldSuggestSplit(
            listOf(5 to 25, 5 to 25), listOf("不会", "太难", "听不懂")
        )
        assertEquals(true, hit)
        assertEquals(PassiveTriggerDetector.REASON_TOO_FINE, reason)
    }

    @Test fun weakExpressionListening_alsoCounts() {
        val (hit, reason) = PassiveTriggerDetector.shouldSuggestSplit(
            emptyList(), listOf("听不懂", "听不懂", "听不懂")
        )
        assertEquals(true, hit)
        assertEquals(PassiveTriggerDetector.REASON_TOO_HARD, reason)
    }
}