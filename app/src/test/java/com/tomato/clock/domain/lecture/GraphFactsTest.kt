package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.0 函数题：参数替换 + 数据卡片联动 */
class GraphFactsTest {

    @Test
    fun substitute_replacesStandaloneParameterOnly() {
        val out = MathExpression.substitute("a*x^2+b*x+abs(x)", mapOf("a" to 2.0, "b" to -3.0))
        assertEquals("2*x^2+(-3)*x+abs(x)", out)
        assertEquals(0.0, MathExpression.evaluate(out, 1.0)!!, 1e-9)
    }

    @Test
    fun substitute_negativeValueIsParenthesized() {
        val out = MathExpression.substitute("a*x^2", mapOf("a" to -2.0))
        assertEquals("(-2)*x^2", out)
        assertEquals(-8.0, MathExpression.evaluate(out, 2.0)!!, 1e-9)
    }

    @Test
    fun quadraticFacts_matchKnownParabola() {
        val facts = GraphFactsAnalyzer.analyze("x^2-4*x+3")
        assertNotNull(facts)
        assertEquals(2.0, facts!!.vertexX, 1e-9)
        assertEquals(-1.0, facts.vertexY, 1e-9)
        assertEquals(4.0, facts.delta, 1e-9)
        assertEquals(2, facts.rootCount)
        assertTrue(facts.openingUp)
    }

    @Test
    fun deltaSignFlipsWithParameter() {
        val above = GraphFactsAnalyzer.analyze("a*x^2-4*x+3", mapOf("a" to 2.0))!!
        val below = GraphFactsAnalyzer.analyze("a*x^2-4*x+3", mapOf("a" to 0.5))!!
        // Δ = 16 - 12a：a=2 无交点，a=0.5 两个交点
        assertTrue(above.delta < 0)
        assertEquals(0, above.rootCount)
        assertTrue(below.delta > 0)
        assertEquals(2, below.rootCount)
    }

    @Test
    fun negativeLeadingCoefficientOpensDown() {
        val facts = GraphFactsAnalyzer.analyze("-2*x^2+4*x")!!
        assertFalse(facts.openingUp)
        assertEquals(1.0, facts.vertexX, 1e-9)
    }

    @Test
    fun nonQuadraticHasNoFacts() {
        assertNull(GraphFactsAnalyzer.analyze("x^3-2*x"))
        assertNull(GraphFactsAnalyzer.analyze("sin(x)"))
    }

    @Test
    fun paramSnapsToStep() {
        val p = LectureParam(name = "a", value = 1.0, min = -3.0, max = 3.0, step = 0.5)
        assertEquals(1.5, p.snap(1.4), 1e-9)
        assertEquals(3.0, p.snap(9.0), 1e-9)
        assertEquals(-3.0, p.snap(-9.0), 1e-9)
    }
}
