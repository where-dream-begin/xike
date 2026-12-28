package com.tomato.clock.ai.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.1 新增免 Key 搜索源的解析（纯函数） */
class FreeSearchParsersTest {

    @Test
    fun stackExchange_parsesItemsAndDecodesEntities() {
        val json = """
            {"items":[
              {"title":"&quot;Midpoint theorem&quot; proof","link":"https://math.stackexchange.com/q/1",
               "excerpt":"&lt;p&gt;Let &lt;b&gt;D&lt;/b&gt; be the midpoint of AB.&lt;/p&gt;"},
              {"title":"Triangle midline","link":"https://math.stackexchange.com/q/2","body":"<p>DE = BC/2</p>"}
            ]}
        """.trimIndent()
        val hits = FreeSearchParsers.stackExchange(json, 5)
        assertEquals(2, hits.size)
        assertTrue(hits[0].title.startsWith("\"Midpoint theorem\""))
        assertTrue(hits[0].snippet.contains("midpoint of AB"))
        assertTrue(!hits[0].snippet.contains("<"))
        assertEquals("https://math.stackexchange.com/q/2", hits[1].url)
        assertTrue(hits[1].snippet.contains("BC/2"))
    }

    @Test
    fun stackExchange_toleratesBadJson() {
        assertTrue(FreeSearchParsers.stackExchange("<html>403</html>", 5).isEmpty())
        assertTrue(FreeSearchParsers.stackExchange("""{"items":[]}""", 5).isEmpty())
    }

    @Test
    fun so360_parsesResTitleAndDesc() {
        val html = """
            <h3 class="res-title "><a href="https://www.so.com/link?m=1">中位线定理证明</a></h3>
            <p class="res-desc">倍长中线构造全等三角形</p>
        """.trimIndent()
        val hits = FreeSearchParsers.so360(html, 5)
        assertEquals(1, hits.size)
        assertEquals("中位线定理证明", hits[0].title)
        assertTrue(hits[0].snippet.contains("全等三角形"))
    }

    @Test
    fun so360_emptyOnUnexpectedHtml() {
        assertTrue(FreeSearchParsers.so360("<div>验证码</div>", 5).isEmpty())
    }

    @Test
    fun newSources_rankBelowOfficialButAboveUnknown() {
        assertTrue(SearchRanking.authorityScore("https://math.stackexchange.com/q/1") >=
            SearchRanking.authorityScore("https://example.com/a"))
        assertTrue(SearchRanking.authorityScore("https://zh.wikipedia.org/wiki/a") >=
            SearchRanking.authorityScore("https://baike.baidu.com/item/a"))
    }
}
