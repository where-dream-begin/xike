package com.tomato.clock.ui.screens.lecture

import com.tomato.clock.domain.lecture.LatexHtml
import com.tomato.clock.domain.lecture.LectureBoardLayout
import com.tomato.clock.domain.lecture.LectureMark
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.70：公式框拆分 / 板书表格 / 连线箭头批注等版式与渲染规则单测 */
class LectureBoardLayoutTest {

    private val d = "$"
    private val dd = "$$"

    @Test
    fun splitKeepsFormulaBoxPureAndProseOutside() {
        val board = buildString {
            appendLine("由题意先设 ${d}f(x)=x^2-4x+3${d}")
            appendLine("${dd}x=-\\frac{b}{2a}=2${dd}")
            appendLine()
            appendLine("| 端点 | 函数值 |")
            appendLine("| --- | --- |")
            appendLine("| 0 | 3 |")
            appendLine("| 3 | 0 |")
        }
        val (formulas, prose) = LectureBoardLayout.split("f(x)=x^2-4x+3", board)
        // 公式框只收纯公式：step.formula + 独立成行的 $$…$$
        assertEquals(listOf("f(x)=x^2-4x+3", "x=-\\frac{b}{2a}=2"), formulas)
        // 非公式内容（含表格）留在公式框外，且行内公式句子不被拆走
        assertTrue(prose.contains("由题意先设"))
        assertTrue(prose.contains("| 端点 | 函数值 |"))
        assertFalse(prose.contains(dd))
    }

    @Test
    fun splitExtractsInlineStandaloneAndMultilineFormulas() {
        val board = buildString {
            appendLine("${d}a+b=c${d}")
            appendLine(dd)
            appendLine("\\int_0^1 x^2 dx = \\frac{1}{3}")
            appendLine(dd)
            appendLine("所以结果是三分之一。")
        }
        val (formulas, prose) = LectureBoardLayout.split("", board)
        assertEquals(2, formulas.size)
        assertEquals("a+b=c", formulas[0])
        assertTrue(formulas[1].contains("\\int_0^1"))
        assertEquals("所以结果是三分之一。", prose)
    }

    @Test
    fun formulasMarkdownWrapsEachFormulaAsDisplayBlock() {
        val md = LectureBoardLayout.formulasMarkdown(listOf("a=1", "${dd}b=2${dd}"))
        assertEquals("${dd}a=1${dd}\n${dd}b=2${dd}", md)
    }

    @Test
    fun boardLineTableIsParsedIntoRows() {
        val table = parseBoardTable("| 区间 | 单调性 |\n| --- | --- |\n| (-∞,2) | 递减 |\n| (2,+∞) | 递增 |")
        assertNotNull(table)
        assertEquals(listOf("区间", "单调性"), table!![0])
        assertEquals(listOf("(-∞,2)", "递减"), table[1])
        assertEquals(listOf("(2,+∞)", "递增"), table[2])
        // 普通短板书不是表格
        assertNull(parseBoardTable("f'(x)=2x-4，令 f'(x)=0"))
        assertNull(parseBoardTable("| 只有一行 |"))
    }

    @Test
    fun latexHtmlRendersMarkdownTableAsRealTable() {
        val html = LatexHtml.bodyHtml("| 项 | 值 |\n| --- | --- |\n| a | 1 |")
        assertTrue(html.contains("<table class=\"tbl\">"))
        assertTrue(html.contains("<th>项</th>"))
        assertTrue(html.contains("<td>1</td>"))
        assertTrue(LatexHtml.isTableSeparator("| --- | :---: |"))
        assertFalse(LatexHtml.isTableSeparator("普通文字"))
    }

    @Test
    fun connectorMarksAreRecognizedAndSerializedWithTo() {
        assertTrue(isConnectorMark("line"))
        assertTrue(isConnectorMark("arrow"))
        assertFalse(isConnectorMark("wavy"))
        val mark = LectureMark(style = "arrow", text = "条件一", to = "结论二", note = "对应", target = "problem")
        val json = Json.encodeToString(mark)
        val back = Json.decodeFromString<LectureMark>(json)
        assertEquals("条件一", back.text)
        assertEquals("结论二", back.to)
        assertEquals("arrow", back.style)
    }

    @Test
    fun marksScriptContainsConnectorGeometryAndSlowerAnimation() {
        val page = LatexHtml.page(
            text = "设 ${d}x=1${d}",
            dark = false,
            fontSizePx = 15f,
            lineHeightPx = 24f,
            marks = listOf(LectureMark(style = "arrow", text = "x", to = "1", target = "formula"))
        )
        assertTrue(page.contains("function edgeOf"))
        assertTrue(page.contains("function connPaths"))
        assertTrue(page.contains("\"t\":\"1\""))
        // 批注动画整体放慢：主笔时长由 1.15 倍提升到 1.95 倍
        assertTrue(page.contains("ml*1.95"))
    }
}
