package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内置示例课：数学正确、字段完整、可视化可被安全求值器解析。 */
class LectureDemoTest {

    private val lesson = LectureDemo.lesson(now = 123456789L)

    @Test
    fun demoMetadataAndTiming() {
        assertTrue(lesson.demo)
        assertEquals(123456789L, lesson.createdAt)
        assertEquals("二次函数在闭区间上的最值", lesson.title)
        assertEquals("高中数学", lesson.subject)
        assertTrue(lesson.originalText.contains("x^2-4x+3"))
        assertTrue(lesson.sources.isEmpty())

        assertTrue("steps=" + lesson.steps.size, lesson.steps.size in 5..7)
        assertEquals(lesson.steps.size, lesson.outline.size)
        lesson.steps.forEach { step ->
            assertTrue("narration too short: " + step.narration, step.narration.length in 50..140)
            assertTrue("board blank", step.board.isNotBlank())
            assertTrue("board needs math: " + step.title, step.board.contains("$"))
            assertTrue("formula blank: " + step.title, step.formula.isNotBlank())
            assertFalse("formula must be bare LaTeX: " + step.formula, step.formula.contains("$"))
            assertTrue("seconds out of range: " + step.estimatedSeconds, step.estimatedSeconds in 12..35)
            assertTrue("keyPoint blank", step.keyPoint.isNotBlank())
        }
    }

    @Test
    fun outlineAlignsWithSteps() {
        assertEquals(lesson.steps.map { it.title }, lesson.outline.map { it.title })
        assertEquals(lesson.steps.map { it.estimatedSeconds }, lesson.outline.map { it.seconds })
        val total = lesson.totalSeconds
        assertTrue(total in 90..240)
        assertEquals(lesson.steps.sumOf { it.estimatedSeconds }, total)
    }

    @Test
    fun narrationIsSpeakableChineseWithoutMarkup() {
        lesson.steps.forEach { step ->
            assertFalse("narration should not contain dollar: " + step.narration, step.narration.contains("$"))
            assertFalse("narration should not contain backslash", step.narration.contains("\\"))
            assertFalse("narration should not contain asterisk", step.narration.contains("*"))
            assertFalse("narration should not contain pipe", step.narration.contains("|"))
            assertFalse("narration should not contain markdown heading", step.narration.contains("#"))
            assertTrue("narration should be Chinese", step.narration.any { it in '一'..'鿿' })
        }
    }

    @Test
    fun atLeastTwoStepsCarryMeaningfulVisuals() {
        val visualSteps = lesson.steps.filter { it.visual.type != "none" }
        assertTrue("need at least 2 visuals", visualSteps.size >= 2)
        val graphs = visualSteps.filter { it.visual.type == "graph" }
        val lines = visualSteps.filter { it.visual.type == "number_line" }
        assertTrue("need at least one graph", graphs.isNotEmpty())
        assertTrue("need at least one number_line", lines.isNotEmpty())
        val allowed = setOf("none", "graph", "number_line", "geometry", "bars")
        lesson.steps.forEach { assertTrue(it.visual.type in allowed) }

        graphs.forEach { step ->
            val v = step.visual
            assertTrue(v.caption.isNotBlank())
            // 0.4.0：函数表达式可能含可拖动参数，先按初值替换再验证可求值
            val expr = MathExpression.substitute(v.expression, step.params.associate { it.name to it.value })
            assertNotNull(MathExpression.evaluate(expr, 0.0))
            assertTrue(v.xMin < v.xMax)
            v.markers.forEach { assertTrue(it.x in v.xMin..v.xMax) }
        }
        val line = lines.first().visual
        assertTrue(line.xMin < line.xMax)
        assertTrue(line.markers.any { it.x == 2.0 })
        assertTrue(line.ranges.isNotEmpty())
        line.ranges.forEach { assertTrue(it.from < it.to) }
    }

    @Test
    fun graphExpressionIsMathematicallyCorrectOnClosedInterval() {
        val v = lesson.steps.first { it.visual.type == "graph" }.visual
        assertEquals("x^2-4x+3", v.expression)

        // 顶点式与原式一致，顶点 (2,-1)
        for (i in -20..60) {
            val x = i / 10.0
            val a = MathExpression.evaluate(v.expression, x)!!
            val b = MathExpression.evaluate("(x-2)^2-1", x)!!
            assertEquals(a, b, 1e-12)
        }
        assertEquals(3.0, MathExpression.evaluate(v.expression, 0.0)!!, 1e-12)
        assertEquals(-1.0, MathExpression.evaluate(v.expression, 2.0)!!, 1e-12)
        assertEquals(0.0, MathExpression.evaluate(v.expression, 3.0)!!, 1e-12)

        // 在 [0,3] 上扫描：最小值 -1（x=2），最大值 3（x=0）
        var minV = Double.POSITIVE_INFINITY
        var maxV = Double.NEGATIVE_INFINITY
        var minX = 0.0
        var maxX = 0.0
        var i = 0
        while (i <= 300) {
            val x = i / 100.0
            val y = MathExpression.evaluate(v.expression, x)!!
            if (y < minV) { minV = y; minX = x }
            if (y > maxV) { maxV = y; maxX = x }
            i++
        }
        assertEquals(-1.0, minV, 1e-9)
        assertEquals(3.0, maxV, 1e-9)
        assertEquals(2.0, minX, 1e-9)
        assertEquals(0.0, maxX, 1e-9)

        // 题目、答案与板书的关键结论
        assertTrue(lesson.problem.answer.contains("-1"))
        assertTrue(lesson.problem.answer.contains("3"))
        assertTrue(lesson.problem.normalizedText.contains("x^2-4x+3"))
        val allBoard = lesson.steps.joinToString("\n") { it.board }
        assertTrue(allBoard.contains("f(2)=-1"))
        assertTrue(allBoard.contains("f(0)=3"))
        assertTrue(allBoard.contains("f(3)=0"))
        assertTrue(allBoard.contains("(x-2)^2-1"))
    }

    @Test
    fun lessonIsDeterministicForSameNow() {
        assertEquals(LectureDemo.lesson(now = 7L), LectureDemo.lesson(now = 7L))
        assertEquals(7L, LectureDemo.lesson(now = 7L).createdAt)
        assertEquals(0L, LectureDemo.lesson().createdAt)
        assertTrue(lesson.problem.knowledgePoints.isNotEmpty())
        assertTrue(lesson.problem.keyMethod.isNotBlank())
        assertTrue(lesson.retrievalNote.isNotBlank())
    }
}
