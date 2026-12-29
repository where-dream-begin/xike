package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.34：答案独立复算校验规则。 */
class LectureVerifierTest {

    @Test
    fun matchesIdenticalAndEquivalentFormulations() {
        assertEquals(LectureVerifyStatus.MATCH, LectureVerifier.verify("x=2", "答案：x=2。").status)
        // 表达式等价：x^2-4x+3 与 (x-2)^2-1
        assertEquals(LectureVerifyStatus.MATCH, LectureVerifier.verify("x^2-4x+3", "(x-2)^2-1").status)
        // 数值一致但顺序/格式不同
        assertEquals(LectureVerifyStatus.MATCH, LectureVerifier.verify("x=2, y=3", "y=3, x=2").status)
        // 无解同义表述
        assertEquals(LectureVerifyStatus.MATCH, LectureVerifier.verify("无解", "无实数解").status)
    }

    @Test
    fun detectsMismatches() {
        val r = LectureVerifier.verify("2", "3")
        assertEquals(LectureVerifyStatus.MISMATCH, r.status)
        assertEquals(
            LectureVerifyStatus.MISMATCH,
            LectureVerifier.verify("A", "C").status
        )
        assertEquals(
            LectureVerifyStatus.MISMATCH,
            LectureVerifier.verify("x^2-4x+3", "x^2+4x+3").status
        )
        assertEquals(
            LectureVerifyStatus.MISMATCH,
            LectureVerifier.verify("无解", "x=1").status
        )
    }

    @Test
    fun reportsUnknownWhenCannotDecide() {
        assertEquals(LectureVerifyStatus.UNKNOWN, LectureVerifier.verify("", "2").status)
        assertTrue(LectureVerifier.verify("条件不足，无法确定", "2").status != LectureVerifyStatus.MATCH)
    }

    @Test
    fun normalizesPrefixesAndPunctuation() {
        assertEquals("x=2", LectureVerifier.normalize("  答案： x = 2。"))
        assertEquals("(0,2)", LectureVerifier.normalize("（0，2）"))
    }
}
