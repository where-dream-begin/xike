package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.39：能力图谱热力图与错因报告规则。 */
class LectureInsightRulesTest {

    private fun lesson() = LectureLesson(
        title = "解方程",
        problem = LectureProblem(
            title = "解方程",
            subject = "数学",
            normalizedText = "解方程 3x + 5 = 20",
            knowledgePoints = listOf("一元一次方程", "移项"),
            answer = "x = 5",
            keyMethod = "移项再化简"
        ),
        steps = listOf(LectureStep(title = "移项", narration = "两边减 5")),
        quickChecks = listOf(
            LectureQuickCheck("移项时符号怎么变？", listOf("改变符号", "不变"), 0, "移项要变号")
        )
    )

    @Test
    fun classifyErrorCausesByKeywords() {
        assertEquals(LectureErrorCause.CALCULATION, LectureInsightRules.classify("移项后计算", "符号算错了", "3x=15"))
        assertEquals(LectureErrorCause.READING, LectureInsightRules.classify("定义域范围", "漏看条件", ""))
        assertEquals(LectureErrorCause.CONCEPT, LectureInsightRules.classify("为什么可以这样", "根据性质", ""))
        assertEquals(LectureErrorCause.REASONING, LectureInsightRules.classify("该用哪种方法", "", ""))
    }

    @Test
    fun collectErrorsFromWarmupQuizTeachBackAndConfused() {
        val warmup = LectureWarmup("该把哪部分看作整体？", listOf("3+5", "3x"), 1, "看未知数")
        val errors = LectureInsightRules.collectErrors(
            lesson = lesson(),
            warmups = listOf(warmup),
            warmupAnswers = mapOf(0 to 0),
            quizAnswers = mapOf(0 to 1),
            teachBackRejected = "两边同时加 3",
            confusedSteps = setOf(0)
        )
        assertEquals(4, errors.size)
        assertTrue(errors.any { it.summary.contains("3+5") && it.summary.contains("3x") })
        assertTrue(errors.any { it.question.contains("移项时符号") })
        assertEquals(LectureErrorCause.REASONING, errors.first { it.question.contains("换我来讲") }.cause)
        assertEquals(0, errors.first { it.question.contains("第 1 步") }.stepIndex)
    }

    @Test
    fun abilityCellsUseDimensionsAndPenalizeRelatedErrors() {
        val l = lesson()
        val dims = LectureInsightRules.dimensions(l)
        assertTrue(dims.contains("一元一次方程"))
        assertTrue(dims.contains("移项"))
        // 无错答时掌握度较高；错因命中该维度后下降
        val baseline = LectureInsightRules.abilityCells(l, emptyList()).first { it.dimension == "移项" }
        val withErrors = LectureInsightRules.abilityCells(
            l,
            listOf(LectureErrorEntry("移项时符号怎么变？", "选了不变", LectureErrorCause.CALCULATION))
        ).first { it.dimension == "移项" }
        assertTrue(baseline.mastery > withErrors.mastery)
        assertTrue(withErrors.mastery in 25..95)
    }
}
