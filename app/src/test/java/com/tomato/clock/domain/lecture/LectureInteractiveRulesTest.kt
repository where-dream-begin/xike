package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.38：互动讲题纯规则（先想一想 / 换我来讲 / 图形公式联动）。 */
class LectureInteractiveRulesTest {

    private fun lesson(
        steps: List<LectureStep> = emptyList(),
        checks: List<LectureQuickCheck> = emptyList(),
        warmups: List<LectureWarmup> = emptyList(),
        teachBack: LectureTeachBack? = null
    ) = LectureLesson(
        title = "解方程",
        problem = LectureProblem(
            title = "解方程",
            normalizedText = "解方程 3x + 5 = 20",
            answer = "x = 5",
            keyMethod = "移项再化简"
        ),
        steps = steps,
        quickChecks = checks,
        warmups = warmups,
        teachBack = teachBack
    )

    @Test
    fun warmupResolveUsesLessonWarmupsOrFallsBackToQuickChecks() {
        val explicit = lesson(
            warmups = listOf(LectureWarmup("2x 表示什么？", listOf("两个 x 相加", "x 的平方"), 0, "想一想乘法意义"))
        )
        assertEquals("2x 表示什么？", LectureWarmupRules.resolve(explicit).first().question)

        val fromChecks = lesson(
            checks = listOf(LectureQuickCheck("3x 表示什么？", listOf("3 个 x 相加", "3 加 x"), 0, "乘法意义"))
        )
        val resolved = LectureWarmupRules.resolve(fromChecks)
        assertEquals("3x 表示什么？", resolved.first().question)
        assertEquals(listOf("3 个 x 相加", "3 加 x"), resolved.first().options)

        val fallback = LectureWarmupRules.resolve(lesson())
        assertTrue(fallback.isNotEmpty())
        assertTrue(fallback.first().question.contains("先从哪里入手"))
    }

    @Test
    fun warmupAllDoneAndWrongOptionRetention() {
        val warmup = LectureWarmup("该把哪部分看作整体？", listOf("3+5", "3x"), 1, "看未知数在哪")
        val w = listOf(warmup)
        assertFalse(LectureWarmupRules.allDone(w, emptyMap(), emptyMap()))
        // 即使选错，也算「已作答/已思考」，但错选会留在板书上并订正
        assertTrue(LectureWarmupRules.allDone(w, mapOf(0 to 0), emptyMap()))
        val wrong = LectureWarmupRules.wrongOption(warmup, 0)
        assertEquals("3+5", wrong)
        assertEquals("3x", LectureWarmupRules.correctOption(warmup))
        assertEquals(null, LectureWarmupRules.wrongOption(warmup, 1))
        assertTrue(LectureWarmupRules.allDone(w, mapOf(0 to 0), emptyMap()))
        assertTrue(LectureWarmupRules.allDone(w, emptyMap(), mapOf(0 to "先移项")))
    }

    @Test
    fun teachBackScaffoldAndLocalJudge() {
        val steps = listOf(
            LectureStep(title = "原方程", narration = "写出方程", formula = "3x + 5 = 20"),
            LectureStep(title = "移项", narration = "两边减 5", keyPoint = "两边同时减去 5"),
            LectureStep(title = "系数化为 1", narration = "两边除以 3", keyPoint = "两边同时除以 3"),
            LectureStep(title = "检验", narration = "代入检验", keyPoint = "把 x=5 代回原方程检验")
        )
        val scaffold = LectureTeachBackRules.resolve(lesson(steps = steps))
        assertEquals("3x + 5 = 20", scaffold.startLine)
        assertEquals(3, scaffold.steps.size)
        assertTrue(LectureTeachBackRules.promptFor(0, scaffold.steps).contains("第一步"))
        assertTrue(LectureTeachBackRules.promptFor(1, scaffold.steps).contains("下一步"))

        // 意思到位：含「减 5」
        assertTrue(LectureTeachBackRules.judgeStep(scaffold.steps[0], "两边同时减去 5").ok)
        // 太短/偏题：不通过
        assertFalse(LectureTeachBackRules.judgeStep("两边同时减去 5", "不知道").ok)

        val work = LectureTeachBackRules.composeLocal(
            lesson(steps = steps),
            listOf("两边同时减去 5", "两边同时除以 3"),
            scaffold.copy(closing = "x = 5")
        )
        assertTrue(work.any { it.contains("两边同时减去 5") })
        assertTrue(work.any { it.contains("结论：x = 5") })
    }

    @Test
    fun syncFocusKeywordsMapLineToLabelAndHighlightFormula() {
        val state = SceneState(
            points = mapOf(
                "A" to ScenePoint("A", 0.0, 0.0, label = "A"),
                "B" to ScenePoint("B", 3.0, 0.0, label = "B"),
                "C" to ScenePoint("C", 0.0, 3.0, label = "C")
            ),
            lines = mapOf("l1" to SceneLine("l1", "A", "C"))
        )
        val keywords = LectureSyncRules.focusKeywords(listOf("l1"), state)
        assertTrue(keywords.contains("AC"))
        assertTrue(keywords.contains("CA"))
        val text = "在 △ABC 中，边 AC = 3，BC = 4"
        val ranges = LectureSyncRules.highlightRanges(text, listOf("AC", "BC"))
        assertEquals(2, ranges.size)
        assertEquals("AC", text.substring(ranges[0].first, ranges[0].last + 1))
        assertEquals("BC", text.substring(ranges[1].first, ranges[1].last + 1))
        // 不在更长的英文/数字词内部误高亮（例如 ABC 里不把 BC 单独高亮）
        assertTrue(LectureSyncRules.highlightRanges("ABC", listOf("AB", "BC")).isEmpty())
    }
}
