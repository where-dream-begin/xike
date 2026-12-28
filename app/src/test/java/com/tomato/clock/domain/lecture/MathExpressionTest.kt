package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** MathExpression：安全算术解析（递归下降，不使用 eval）。 */
class MathExpressionTest {

    private fun assertClose(expected: Double, actual: Double?, delta: Double = 1e-9) {
        assertTrue("expected $expected but was $actual", actual != null)
        assertEquals(expected, actual!!, delta)
    }

    @Test
    fun arithmeticPrecedenceAndPower() {
        assertClose(7.0, MathExpression.evaluate("1 + 2 * 3", 0.0))
        assertClose(9.0, MathExpression.evaluate("(1 + 2) * 3", 0.0))
        assertClose(16.0, MathExpression.evaluate("2^3 * 2", 0.0))
        assertClose(512.0, MathExpression.evaluate("2^3^2", 0.0))
        assertClose(-4.0, MathExpression.evaluate("-2^2", 0.0))
        assertClose(4.0, MathExpression.evaluate("(-2)^2", 0.0))
        assertClose(0.25, MathExpression.evaluate("2^-2", 0.0))
        assertClose(5.0, MathExpression.evaluate("3 - -2", 0.0))
        assertClose(2.5, MathExpression.evaluate("10 / 4", 0.0))
        assertClose(1000.0, MathExpression.evaluate("1e3", 0.0))
        assertClose(5.0, MathExpression.evaluate("  2 + 3  ", 0.0))
    }

    @Test
    fun implicitMultiplication() {
        assertClose(6.0, MathExpression.evaluate("2x", 3.0))
        assertClose(8.0, MathExpression.evaluate("2(x+1)", 3.0))
        assertClose(8.0, MathExpression.evaluate("(x+1)(x-1)", 3.0))
        assertClose(6.0, MathExpression.evaluate("x(x+1)", 2.0))
        assertClose(18.0, MathExpression.evaluate("2x^2", 3.0))
        assertClose(4.0, MathExpression.evaluate("2sqrt(4)", 0.0))
        assertClose(Math.PI, MathExpression.evaluate("2pi/2", 0.0))
        assertClose(3.0, MathExpression.evaluate("x(x+1)/x", 2.0)) // 2*(2+1)/2 = 3
        assertClose(3.0, MathExpression.evaluate("sqrt(x^2)", -3.0))
    }

    @Test
    fun functionsAndConstants() {
        assertClose(3.0, MathExpression.evaluate("sqrt(9)", 0.0))
        assertClose(4.0, MathExpression.evaluate("abs(-4)", 0.0))
        assertClose(1.0, MathExpression.evaluate("sin(pi/2)", 0.0), 1e-12)
        assertClose(1.0, MathExpression.evaluate("cos(0)", 0.0))
        assertClose(0.0, MathExpression.evaluate("tan(0)", 0.0))
        assertClose(2.0, MathExpression.evaluate("log(100)", 0.0))
        assertClose(1.0, MathExpression.evaluate("ln(e)", 0.0))
        assertClose(1.0, MathExpression.evaluate("exp(0)", 0.0))
        assertClose(3.0, MathExpression.evaluate("log(8, 2)", 0.0))
        assertClose(Math.PI, MathExpression.evaluate("pi", 0.0))
        assertClose(Math.E, MathExpression.evaluate("e", 0.0))
        assertClose(1.0, MathExpression.evaluate("abs(sin(0) - 1)", 0.0))
    }

    @Test
    fun unicodeOperatorsAndSuperscripts() {
        assertClose(4.0, MathExpression.evaluate("2×3−4÷2", 0.0))
        assertClose(-1.0, MathExpression.evaluate("x² − 4x + 3", 2.0))
        assertClose(8.0, MathExpression.evaluate("x³", 2.0))
        assertClose(19.0, MathExpression.evaluate("2x² + 1", 3.0))
        assertClose(0.25, MathExpression.evaluate("x⁻¹", 4.0))
        assertClose(2.0, MathExpression.evaluate("2·x", 1.0))
        assertClose(8.0, MathExpression.evaluate("（x + 1）× 2", 3.0))
    }

    @Test
    fun quadraticExpressionsEvaluateCorrectly() {
        val polynomial = "x^2 - 4x + 3"
        assertEquals(3.0, MathExpression.evaluate(polynomial, 0.0)!!, 1e-12)
        assertEquals(0.0, MathExpression.evaluate(polynomial, 1.0)!!, 1e-12)
        assertEquals(-1.0, MathExpression.evaluate(polynomial, 2.0)!!, 1e-12)
        assertEquals(0.0, MathExpression.evaluate(polynomial, 3.0)!!, 1e-12)
        assertEquals(3.0, MathExpression.evaluate(polynomial, 4.0)!!, 1e-12)

        val vertexForm = "(x-2)^2 - 1"
        for (i in -20..60) {
            val x = i / 10.0
            assertEquals(
                MathExpression.evaluate(polynomial, x)!!,
                MathExpression.evaluate(vertexForm, x)!!,
                1e-12
            )
        }
        assertEquals(-1.0, MathExpression.evaluate(vertexForm, 2.0)!!, 1e-12)
    }

    @Test
    fun invalidExpressionsReturnNullInsteadOfThrowing() {
        val invalid = listOf(
            "", "   ", "2+", "x^", "(x+1", "x+1)", "2**3", "2//3", "foo(x)",
            "sinh(0)", "sqrt(", "()", "x=", "1 2", "2x+", "x^2 + @", "1/0", "0/0",
            "sqrt(-1)", "ln(0)", "ln(-1)", "(-1)^0.5", "10^400", "1e999",
            "(sqrt(-1))^0", "unknownVar", "2(3", ".", "2..3", "x sin"
        )
        for (expr in invalid) {
            assertNull("expected null for: $expr", MathExpression.evaluate(expr, 1.0))
        }
    }

    @Test
    fun nonFiniteXOrOversizedExpressionReturnsNull() {
        assertNull(MathExpression.evaluate("x", Double.NaN))
        assertNull(MathExpression.evaluate("x", Double.POSITIVE_INFINITY))
        assertNull(MathExpression.evaluate("x", Double.NEGATIVE_INFINITY))
        assertNull(MathExpression.evaluate("1".repeat(3000), 0.0))
        assertNull(MathExpression.evaluate("(".repeat(200) + "1" + ")".repeat(200), 0.0))
    }
}
