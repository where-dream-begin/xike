package com.tomato.clock.domain.whitelist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 009 T6：推荐引擎 + 应用目录纯函数单测（spec §6 用例要求 ≥6） */
class WhitelistRecommenderTest {

    private fun app(packageName: String, label: String) = InstalledApp(packageName, label)

    @Test
    fun matchesBySubject() {
        val installed = listOf(
            app("com.example.dict", "欧路词典"),
            app("com.example.read", "微信读书")
        )
        val result = WhitelistRecommender.recommend(installed, "背单词", "", emptySet())
        assertEquals(1, result.size)
        assertEquals("欧路词典", result[0].app.label)
        assertEquals("背单词", result[0].taskTypeHint)
    }

    @Test
    fun matchesByTaskTitle() {
        val installed = listOf(
            app("com.example.read", "微信读书"),
            app("com.example.dict", "欧路词典")
        )
        val result = WhitelistRecommender.recommend(installed, "", "阅读《 xxx》第三章", emptySet())
        assertEquals(1, result.size)
        assertEquals("微信读书", result[0].app.label)
        assertEquals("阅读", result[0].taskTypeHint)
    }

    @Test
    fun excludesWhitelisted() {
        val installed = listOf(app("com.example.dict", "欧路词典"))
        val result = WhitelistRecommender.recommend(
            installed, "背单词", "", setOf("com.example.dict")
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun caseInsensitive() {
        val installed = listOf(app("notion.id", "Notion"))
        val result = WhitelistRecommender.recommend(installed, "", "写论文", emptySet())
        assertEquals(1, result.size)
        assertEquals("Notion", result[0].app.label)
        assertEquals("写作", result[0].taskTypeHint)
    }

    @Test
    fun noMatchReturnsEmpty() {
        val installed = listOf(
            app("com.example.cam", "相机"),
            app("com.example.music", "音乐")
        )
        val result = WhitelistRecommender.recommend(installed, "体育", "跑步锻炼", emptySet())
        assertTrue(result.isEmpty())
    }

    @Test
    fun blankInputReturnsEmpty() {
        val installed = listOf(app("com.example.dict", "欧路词典"))
        assertTrue(
            WhitelistRecommender.recommend(installed, "", "", emptySet()).isEmpty()
        )
    }

    @Test
    fun dedupeExcludesSelfAndSorts() {
        val raw = listOf(
            app("com.b", "beta"),
            app("com.self", "本应用"),
            app("com.a", "Alpha"),
            app("com.b", "beta-dup")
        )
        val result = AppCatalog.normalizeApps(raw, "com.self")
        assertEquals(listOf("com.a", "com.b"), result.map { it.packageName })
        assertEquals(listOf("Alpha", "beta"), result.map { it.label })
    }
}
