package com.tomato.clock.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 轻量 Markdown + LaTeX 渲染：块解析、行内样式、公式转换、流式半截安全。 */
@RunWith(RobolectricTestRunner::class)
class InkMarkdownTest {

    private val colors = MarkdownColors(
        text = Color(0xFFE3DCCF),
        muted = Color(0xFFB3AA9A),
        accent = Color(0xFFD8A08A),
        codeFill = Color(0x12FFFFFF),
        codeText = Color(0xFFE3DCCF)
    )

    private fun blocks(src: String) = parseMarkdown(src)

    @Test
    fun parseBlocks_handlesHeadingListCodeMathQuoteAndRule() {
        val src = "# 标题\n\n- 甲\n- 乙\n\n```kotlin\nval a = 1\n```\n\n$$\n\\frac{1}{2}\n$$\n\n> 引用\n\n---\n\n段落"
        val b = blocks(src)
        assertTrue(b.any { it is MdBlock.Heading && it.level == 1 && it.text == "标题" })
        val list = b.filterIsInstance<MdBlock.ListBlock>().first()
        assertEquals(listOf("甲", "乙"), list.items.map { it.text })
        assertTrue(b.filterIsInstance<MdBlock.Code>().first().code.contains("val a = 1"))
        assertEquals("\\frac{1}{2}", b.filterIsInstance<MdBlock.DisplayMath>().first().tex.trim())
        assertEquals(listOf("引用"), b.filterIsInstance<MdBlock.Quote>().first().lines)
        assertTrue(b.any { it is MdBlock.Rule })
        assertTrue(b.any { it is MdBlock.Paragraph && it.lines.joinToString("\n").contains("段落") })
    }

    @Test
    fun inline_rendersBoldItalicStrikeCodeAndLinkLabel() {
        val a = buildInline("**粗** *斜* ~~删~~ `码` [链](https://x.test)", 15.sp, colors)
        assertEquals("粗 斜 删 码 链", a.text)
        assertTrue(a.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(a.spanStyles.any { it.item.fontStyle == androidx.compose.ui.text.font.FontStyle.Italic })
        assertTrue(a.spanStyles.any { it.item.textDecoration == androidx.compose.ui.text.style.TextDecoration.LineThrough })
        assertTrue(a.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun inline_math_convertsFracSqrtAndSuperscript() {
        val a = buildInline("面积 $\\frac{1}{2} x^{2} + \\sqrt{9}$ 完", 15.sp, colors)
        assertTrue(a.text, a.text.contains("1/2"))
        assertTrue(a.text, a.text.contains("x2"))
        assertTrue(a.text, a.text.contains("√9"))
        assertTrue(a.spanStyles.any { it.item.baselineShift == BaselineShift.Superscript })
    }

    @Test
    fun math_fractionWrapsNonAtomicParts() {
        assertEquals("(x+1)/2", mathAnnotated("\\frac{x+1}{2}", 15.sp, colors).text)
        assertEquals("1/(x+1)", mathAnnotated("\\frac{1}{x+1}", 15.sp, colors).text)
    }

    @Test
    fun math_integralLimitsAndSymbols() {
        val a = mathAnnotated("\\int_{\\frac{1}{e}}^{1} (-\\ln x) dx = 1 - \\frac{2}{e}", 15.sp, colors)
        assertTrue(a.text, a.text.contains("∫"))
        assertTrue(a.text, a.text.contains("1/e"))
        assertTrue(a.text, a.text.contains("1 - 2/e"))
        assertTrue(a.text, a.text.contains("ln x"))
        assertTrue(a.spanStyles.count { it.item.baselineShift != null } >= 2)
    }

    @Test
    fun inline_math_rendersGreekAndRelations() {
        assertEquals("x ≤ π", mathAnnotated("x \\le \\pi", 15.sp, colors).text)
    }

    @Test
    fun math_underbraceAndOverbraceRenderContentWithoutCommandNames() {
        val a = mathAnnotated("\\underbrace{1}_{第一段}+\\underbrace{1}_{第二段}=\\underbrace{2}_{总长}", 15.sp, colors)
        assertEquals("1第一段+1第二段=2总长", a.text)
        assertTrue(a.text, !a.text.contains("underbrace"))
        assertTrue(a.spanStyles.count { it.item.baselineShift == BaselineShift.Subscript } >= 3)
        assertEquals("a+b和", mathAnnotated("\\overbrace{a+b}^{和}", 15.sp, colors).text)
    }

    @Test
    fun unclosedInlineMarkup_staysLiteralForStreaming() {
        val a = buildInline("**未闭合 和 \$x^2", 15.sp, colors)
        assertEquals("**未闭合 和 \$x^2", a.text)
        assertTrue(a.spanStyles.isEmpty())
    }

    @Test
    fun unclosedCodeFence_stillRendersAsCode() {
        val b = blocks("```kotlin\nval a = 1")
        assertEquals(1, b.size)
        assertTrue(b[0] is MdBlock.Code)
        assertEquals("val a = 1", (b[0] as MdBlock.Code).code)
    }

    @Test
    fun singleLineDisplayMath_parsed() {
        val b = blocks("\$\$E = mc^2\$\$")
        assertEquals(1, b.size)
        assertEquals("E = mc^2", (b[0] as MdBlock.DisplayMath).tex)
    }

    @Test
    fun parenAndBracketMathDelimiters_matchDeepSeekOutput() {
        val a = buildInline("求 \\(\\displaystyle \\int xe^{x^2}\\,dx\\) 的值", 15.sp, colors)
        assertTrue(a.text, a.text.contains("∫"))
        assertTrue(a.text, a.text.contains("dx"))
        assertTrue(a.text, !a.text.contains("displaystyle"))
        assertTrue(a.text, !a.text.contains("\\("))
        val b = buildInline("\\[\\frac{1}{2}\\]", 15.sp, colors)
        assertEquals("1/2", b.text)
        assertEquals("前 x1 后", buildInline("前 \\(x_1\\) 后", 15.sp, colors).text)
    }

    @Test
    fun parseTable_stripsSeparatorAndKeepsRowsForSummaryDocs() {
        val src = "## 基本信息\n\n| 项目 | 内容 |\n|---|---|\n| 学科 | 高等数学 |\n| 状态 | 已完成 |\n\n后续段落"
        val b = blocks(src)
        val table = b.filterIsInstance<MdBlock.Table>().single()
        assertEquals(
            listOf(listOf("项目", "内容"), listOf("学科", "高等数学"), listOf("状态", "已完成")),
            table.rows
        )
        assertTrue(b.any { it is MdBlock.Paragraph && it.lines.joinToString("\n").contains("后续段落") })
    }
}
