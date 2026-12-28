package com.tomato.clock.ai.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 v9：检索结果去重与权威度排序 */
class SearchRankingTest {

    private fun hit(title: String, url: String, snippet: String = "摘要") =
        SearchHit(title, url, snippet)

    @Test
    fun sameUrlDifferentProtocolIsDuplicate() {
        val hits = listOf(
            hit("Python 官方教程", "https://docs.python.org/3/tutorial/"),
            hit("Python 官方教程", "http://www.docs.python.org/3/tutorial")
        )
        assertEquals(1, SearchRanking.dedupe(hits).size)
    }

    @Test
    fun similarTitlesAreDeduplicated() {
        val hits = listOf(
            hit("Kotlin 协程入门教程", "https://a.example.com/1"),
            hit("Kotlin 协程入门教程（完整版）", "https://b.example.com/2")
        )
        assertEquals(1, SearchRanking.dedupe(hits).size)
    }

    @Test
    fun differentTitlesAreKept() {
        val hits = listOf(
            hit("Kotlin 协程入门", "https://a.example.com/1"),
            hit("Python 装饰器详解", "https://b.example.com/2")
        )
        assertEquals(2, SearchRanking.dedupe(hits).size)
    }

    @Test
    fun officialOutranksTutorialAndBlog() {
        val hits = listOf(
            hit("某博客记录", "https://myblog.example.com/post"),
            hit("菜鸟教程", "https://www.runoob.com/kotlin"),
            hit("Kotlin 官方文档", "https://kotlinlang.org/docs/home.html")
        )
        val ranked = SearchRanking.rank(hits, 3)
        assertEquals("https://kotlinlang.org/docs/home.html", ranked.first().url)
        assertEquals(3, SearchRanking.authorityScore(ranked.first().url))
        assertEquals(2, SearchRanking.authorityScore("https://www.runoob.com/kotlin"))
        assertEquals(1, SearchRanking.authorityScore("https://myblog.example.com/post"))
    }

    @Test
    fun rankRespectsLimit() {
        val hits = (1..6).map { hit("知识点 $it 教程", "https://site$it.example.com") }
        assertEquals(3, SearchRanking.rank(hits, 3).size)
    }

    @Test
    fun normalizeStripsPunctuationAndProtocol() {
        val a = SearchRanking.normalize("HTTPS://WWW.Example.com/a-b?c=1")
        val b = SearchRanking.normalize("example.com/ab c1")
        assertTrue(a.isNotEmpty())
        assertTrue(SearchRanking.similarity(a, b) > 0.5)
    }

    @Test
    fun promptContextMarksAuthorityLevel() {
        val text = listOf(hit("Kotlin 文档", "https://kotlinlang.org/docs")).toPromptContext()
        assertTrue(text.contains("[官方]"))
    }

    @Test
    fun searchSnippetsDecodeHtmlEntities() {
        val raw = "2026年12月1日&ensp;&#0183;&ensp;1-6年级 &amp; 更多 &lt;ok&gt; &#x27;x&#x27; &unknown;"
        assertEquals("2026年12月1日 · 1-6年级 & 更多 <ok> 'x' &unknown;", decodeSearchEntities(raw))
    }
}
