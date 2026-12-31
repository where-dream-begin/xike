package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.32：KaTeX HTML 生成（纯函数部分）。 */
class LatexHtmlTest {

    @Test
    fun detectsMathInPlainAndDollarText() {
        assertTrue(LatexHtml.containsMath("f(x)=x^2-4x+3"))
        assertTrue(LatexHtml.containsMath("定义域：x∈[0,3]"))
        assertTrue(LatexHtml.containsMath("计算 \\frac{1}{2}"))
        assertTrue(LatexHtml.containsMath("公式 \$a^2+b^2=c^2\$ 成立"))
        assertFalse(LatexHtml.containsMath("先看开口方向"))
        assertFalse(LatexHtml.containsMath("第一步：读题标条件"))
    }

    @Test
    fun wrapsBareFormulasInKatexSpansAndEscapesHtml() {
        val html = LatexHtml.bodyHtml("函数：f(x)=x^2-4x+3")
        assertTrue(html.contains("data-tex=\"f(x)=x^2-4x+3\""))
        assertTrue(html.contains("函数："))
        // 小于号必须 HTML 转义，不能破坏页面
        val esc = LatexHtml.bodyHtml("条件：x<3 且 x>0")
        assertTrue(esc.contains("&lt;"))
        assertTrue(esc.contains("&gt;"))
    }

    @Test
    fun rendersTablesOfExplicitAndDisplayMath() {
        val display = LatexHtml.bodyHtml("\$\$\\int_a^b f(x)\\,dx\$\$")
        assertTrue(display.contains("data-display=\"1\""))
        assertTrue(display.contains("\\int_a^b f(x)\\,dx"))
        val inline = LatexHtml.bodyHtml("已知 \$\\frac{a}{b}\$ 求值")
        assertTrue(inline.contains("data-tex=\"\\frac{a}{b}\""))
        assertTrue(inline.contains("已知"))
    }

    @Test
    fun rendersHeadingsAndBullets() {
        val html = LatexHtml.bodyHtml("### 第一步\n- 函数：f(x)=x^2\n- 定义域：x∈[0,3]")
        assertTrue(html.contains("class=\"h\""))
        assertTrue(html.contains("class=\"li\""))
        assertTrue(html.contains("data-tex=\"x∈[0,3]\""))
    }

    @Test
    fun pageIncludesLocalKatexAssetsAndBridge() {
        val page = LatexHtml.page("x^2", dark = true, fontSizePx = 15f, lineHeightPx = 26f)
        assertTrue(page.contains("katex.min.css"))
        assertTrue(page.contains("katex.min.js"))
        assertTrue(page.contains("LatexBridge.setHeight"))
        assertTrue(page.contains("displayMode"))
    }

    @Test
    fun keepsChineseInsideTextBracesAsWholeFormula() {
        // 0.4.52：截图问题——\text{ 为 } 的中文曾被截断成不完整 LaTeX 源码
        val html = LatexHtml.bodyHtml("\\alpha \\sim c \\cdot x^n \\Rightarrow \\alpha \\text{ 为 } n\\text{ 阶无穷小}")
        assertTrue(html.contains("data-tex=\"\\alpha \\sim c \\cdot x^n \\Rightarrow \\alpha \\text{ 为 } n\\text{ 阶无穷小}\""))
        assertFalse(html.contains("阶无穷小\"></span> n"))
    }

    @Test
    fun rendersBoardMarkdownBoldAndInlineMath() {
        val html = LatexHtml.bodyHtml("**题目**：当 x→0 时，求 \\(\\sqrt{1+x}-1\\) 的阶数\n- (A) \\(\\tan x-\\sin x\\)")
        assertTrue(html.contains("<b>题目</b>"))
        assertTrue(html.contains("data-tex=\"\\sqrt{1+x}-1\""))
        assertTrue(html.contains("class=\"li\""))
    }

    @Test
    fun formulaMarkdownWrapsPureLatexButKeepsMarkdownBoard() {
        val wrapped = LatexHtml.formulaMarkdown("\\alpha \\sim c \\cdot x^n \\Rightarrow \\alpha \\text{ 为 } n\\text{ 阶无穷小}")
        assertTrue(wrapped.startsWith("$$"))
        assertTrue(wrapped.contains("\\text{ 为 }"))
        val markdown = "**题目**：当 x→0 时\n- (A) 选项"
        assertTrue(LatexHtml.formulaMarkdown(markdown) == markdown)
    }

    @Test
    fun scrollXModeUsesNaturalWidthAndReportsWidth() {
        val page = LatexHtml.page(
            "$$\\int_0^1 \\frac{x^2+2x+3}{\\sqrt{1-x^2}}\\,dx$$",
            dark = false, fontSizePx = 15f, lineHeightPx = 24f,
            scrollX = true
        )
        assertTrue(page.contains("class=\"xs\""))
        assertTrue(page.contains("body.xs{width:max-content"))
        assertTrue(page.contains("white-space:nowrap"))
        assertTrue(page.contains("LatexBridge.setWidth"))
        assertFalse(LatexHtml.page("x=1", dark = false, fontSizePx = 15f, lineHeightPx = 24f).contains("class=\"xs\""))
    }

    @Test
    fun pageEmbedsPencilMarksAndCandidates() {
        val marks = listOf(
            LectureMark(style = "circle", text = "x \\to 0", note = "关键条件", target = "problem"),
            LectureMark(style = "wavy", text = "最大值", note = "", target = "line")
        )
        assertTrue(LatexHtml.markCandidates("x \\to 0").any { it.contains("→") })
        val page = LatexHtml.page("当 x→0 时，求最大值", dark = false, fontSizePx = 14f, lineHeightPx = 22f, marks = marks)
        assertTrue(page.contains("function wavyPath"))
        assertTrue(page.contains("function boxPath"))
        assertTrue(page.contains("function circlePath"))
        assertTrue(page.contains("function startMarkAnim"))
        assertTrue(page.contains("strokeDashoffset"))
        assertTrue(page.contains("\"s\":\"circle\""))
        assertTrue(page.contains("window.__xikeSetMarks"))
        assertTrue(LatexHtml.markCandidates("\$x \\to 0\$").any { it == "x → 0" || it == "x→0" })
    }

    @Test
    fun normalizeStepFieldsMovesMarkdownFormulaToBoard() {
        val (board1, formula1) = normalizeStepBoardFormula("", "**题目**：求极值\n- (A) 1")
        assertTrue(board1.contains("**题目**"))
        assertTrue(formula1.isEmpty())
        val (board2, formula2) = normalizeStepBoardFormula("已有板书", "\\(f(x)=x^2-4x+3\\)")
        assertTrue(board2 == "已有板书")
        assertTrue(formula2 == "f(x)=x^2-4x+3")
    }

    // ———————— 0.4.73 公式渲染健壮性 / 高度测量 ————————

    @Test
    fun repairTexDropsUnbalancedLeftRightAndDisplayStyle() {
        val broken = "\\left(\\frac{1}{x\\sqrt{4-x^2}}"
        assertFalse(LatexHtml.repairTex(broken).contains("\\left"))
        assertEquals("\\frac{1}{2}", LatexHtml.repairTex("\\displaystyle\\dfrac{1}{2}"))
        assertEquals("x^2", LatexHtml.repairTex("\$x^2\$"))
        // 括号成对时原样保留
        assertEquals("\\left(a+b\\right)", LatexHtml.repairTex("\\left(a+b\\right)"))
    }

    @Test
    fun boardLineWithLatexIsRoutedToKatex() {
        // 板书行只要带反斜杠命令或 $ 定界，就必须走 KaTeX，不能再由纯文本渲染露出源码
        assertTrue(LatexHtml.containsMath("\\frac{1}{x\\sqrt{4-x^2}}"))
        assertTrue(LatexHtml.containsMath("第一项：\\dfrac{1}{x\\sqrt{4-x^2}}"))
        assertTrue(LatexHtml.containsMath("2x\\cdot\\dfrac{1}{x}=2"))
    }

    @Test
    fun pageKeepsDisplayMathOverflowVisibleAndReportsExtraHeight() {
        val html = LatexHtml.page(
            text = "$$\\int\\left(\\frac{1}{x\\sqrt{4-x^2}}-\\frac{1}{\\sqrt{1+x^2}}\\right)dx$$",
            dark = true, fontSizePx = 16f, lineHeightPx = 26f,
            scrollX = true, wrapWidthPx = 600f
        )
        // 纵向不能再 hidden，否则大积分/大根号下半部分会被裁掉
        assertFalse(html.contains("overflow-y:hidden"))
        assertTrue(html.contains("overflow:visible"))
        assertTrue(html.contains("padding-bottom:10px"))
        // 高度上报取 scrollHeight 与 body 的最大值并留余量
        assertTrue(html.contains("scrollHeight"))
        assertTrue(html.contains("plainTex"))
    }
}
