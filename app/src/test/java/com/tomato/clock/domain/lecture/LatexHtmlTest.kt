package com.tomato.clock.domain.lecture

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
}
