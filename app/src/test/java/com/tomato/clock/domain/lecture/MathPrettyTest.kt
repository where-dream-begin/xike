package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.31：公式/LaTeX 轻量排版美化。 */
class MathPrettyTest {

    @Test
    fun convertsAsciiPowersAndOperators() {
        assertEquals("f(x)=x²-4x+3", MathPretty.pretty("f(x)=x^2-4x+3"))
        assertEquals("x³+2x²-1", MathPretty.pretty("x^{3}+2x^{2}-1"))
        assertEquals("a≤b≥c≠d", MathPretty.pretty("a<=b>=c!=d"))
        assertEquals("(x±1)²", MathPretty.pretty("(x+-1)^2"))
    }

    @Test
    fun convertsCommonLatexCommands() {
        assertEquals("1/2x", MathPretty.pretty("\\frac{1}{2}x"))
        assertEquals("√(x+1)", MathPretty.pretty("\\sqrt{x+1}"))
        assertEquals("√2", MathPretty.pretty("\\sqrt{2}"))
        assertEquals("∫ₐᵇ e⁻ᵗ² dt", MathPretty.pretty("\\int_a^b e^{-t^2}\\,dt"))
        assertEquals("α+β=π", MathPretty.pretty("\\alpha+\\beta=\\pi"))
        assertEquals("x∈[0,3]", MathPretty.pretty("x \\in [0,3]"))
        assertEquals("△ ABC", MathPretty.pretty("\\triangle ABC"))
    }

    @Test
    fun stripsMathDelimitersAndLeavesPlainTextAlone() {
        assertEquals("先看开口方向", MathPretty.pretty("先看开口方向"))
        assertEquals("x²-4x+3", MathPretty.pretty("\$x^2-4x+3\$"))
    }

    @Test
    fun stripsDelimitersMarkdownAndUnknownCommonCommands() {
        val pretty = MathPretty.pretty("\\(\\alpha \\sim c \\cdot x^n \\Rightarrow \\alpha \\text{ 为 } n\\text{ 阶无穷小}\\)")
        assertTrue(pretty.contains("α ∼ c · xⁿ ⇒ α 为 n 阶无穷小"))
        assertEquals("arcsin x", MathPretty.pretty("**\\(\\arcsin x\\)**"))
    }

    @Test
    fun convertsNestedFractionsAndSqrtWithoutLeavingCommands() {
        // 0.4.73：嵌套结构（分母里还有 \sqrt）以前漏转，板书会露出 \frac 源码
        val pretty = MathPretty.pretty("\\frac{1}{x\\sqrt{4-x^2}}")
        assertFalse(pretty.contains("\\frac"))
        assertFalse(pretty.contains("\\sqrt"))
        assertTrue(pretty.contains("1/(x√(4-x²))"))
        val two = MathPretty.pretty("2x\\cdot\\dfrac{1}{x}=2")
        assertFalse(two.contains("\\dfrac"))
        assertTrue(two.contains("2"))
    }
}
