package com.tomato.clock.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 0.2.5 模型提供商（纯函数）单测 */
class ProviderPoolTest {

    private fun provider(
        id: String = "deepseek",
        name: String = "DeepSeek",
        baseUrl: String = "https://api.deepseek.com/v1",
        models: List<String> = listOf("deepseek-chat"),
        enabled: Boolean = true,
        nativeSearch: Boolean = false
    ) = AiProvider(
        id = id, name = name, baseUrl = baseUrl, models = models,
        enabled = enabled, nativeSearch = nativeSearch
    )

    @Test
    fun isValidId_acceptsLowercaseAndRejectsOthers() {
        assertTrue(ProviderPool.isValidId("deepseek"))
        assertTrue(ProviderPool.isValidId("my-provider_2"))
        assertFalse(ProviderPool.isValidId("DeepSeek"))
        assertFalse(ProviderPool.isValidId("1abc"))
        assertFalse(ProviderPool.isValidId("-abc"))
        assertFalse(ProviderPool.isValidId(""))
    }

    @Test
    fun sanitizeAll_dropsInvalidAndDedupesAndTrims() {
        val list = listOf(
            provider(id = "a", models = listOf(" m1 ", "", "m1", "m2")),
            provider(id = "a", name = "重复"),
            provider(id = "Bad"),
            provider(id = "b", baseUrl = "https://x/v1/", models = emptyList())
        )
        val cleaned = ProviderPool.sanitizeAll(list)
        assertEquals(listOf("a", "b"), cleaned.map { it.id })
        assertEquals(listOf("m1", "m2"), cleaned[0].models)
        assertEquals("https://x/v1", cleaned[1].baseUrl)
    }

    @Test
    fun encodeDecode_roundTrips() {
        val list = listOf(provider(models = listOf("a", "b")), provider(id = "other", name = "其他", enabled = false))
        val decoded = ProviderPool.decode(ProviderPool.encode(list))
        assertEquals(2, decoded.size)
        assertEquals(list[0], decoded[0])
        assertFalse(decoded[1].enabled)
        assertEquals(emptyList<AiProvider>(), ProviderPool.decode(""))
        assertEquals(emptyList<AiProvider>(), ProviderPool.decode("not json"))
    }

    @Test
    fun encodeKeys_decodesOnlyNonBlank() {
        val raw = ProviderPool.encodeKeys(mapOf("a" to "c1", "b" to ""))
        assertEquals(mapOf("a" to "c1"), ProviderPool.decodeKeys(raw))
        assertEquals(emptyMap<String, String>(), ProviderPool.decodeKeys(""))
    }

    @Test
    fun effective_fallsBackToLegacySingleConfig() {
        val legacy = ProviderPool.effective(emptyList(), "https://legacy/v1/", listOf("m1", "m2"))
        assertEquals(1, legacy.size)
        assertEquals(ProviderPool.LEGACY_ID, legacy[0].id)
        assertEquals("https://legacy/v1", legacy[0].baseUrl)
        assertEquals(listOf("m1", "m2"), legacy[0].models)
        // 有 provider 列表时忽略旧配置
        val current = ProviderPool.effective(listOf(provider()), "https://legacy/v1", listOf("m1"))
        assertEquals("deepseek", current[0].id)
        // 都没有 → 空
        assertTrue(ProviderPool.effective(emptyList(), "", emptyList()).isEmpty())
    }

    @Test
    fun groups_onlyIncludeUsableProviders() {
        val groups = ProviderPool.groups(
            listOf(
                provider(id = "a", models = listOf("m1")),
                provider(id = "b", enabled = false, models = listOf("m2")),
                provider(id = "c", baseUrl = "", models = listOf("m3")),
                provider(id = "d", models = emptyList())
            )
        )
        assertEquals(listOf("a"), groups.map { it.providerId })
        assertEquals(listOf("m1"), groups[0].models)
    }

    @Test
    fun candidates_orderIsProviderThenModels() {
        val providers = listOf(
            provider(id = "a", name = "A", models = listOf("a1", "a2")),
            provider(id = "b", name = "B", models = listOf("b1"))
        )
        val keys = mapOf("a" to "ka", "b" to "kb")
        val auto = ProviderPool.candidates(providers, keys, providerHint = null, modelOverride = null, auto = true)
        assertEquals(listOf("a1", "a2", "b1"), auto.map { it.model })
        assertEquals("ka", auto[0].apiKey)
        assertEquals("kb", auto[2].apiKey)
        // auto 关闭只留第一个
        val single = ProviderPool.candidates(providers, keys, providerHint = null, modelOverride = null, auto = false)
        assertEquals(listOf("a1"), single.map { it.model })
    }

    @Test
    fun candidates_skipProviderWithoutKeyOrDisabled() {
        val providers = listOf(
            provider(id = "a", models = listOf("a1")),
            provider(id = "b", models = listOf("b1"))
        )
        val result = ProviderPool.candidates(
            providers, mapOf("b" to "kb"), providerHint = null, modelOverride = null, auto = true
        )
        assertEquals(listOf("b1"), result.map { it.model })
        assertEquals(listOf<AiCandidate>(), ProviderPool.candidates(emptyList(), emptyMap(), null, null, true))
    }

    @Test
    fun candidates_overrideModelGoesFirstAndHintWins() {
        val providers = listOf(
            provider(id = "a", name = "A", models = listOf("shared", "a2")),
            provider(id = "b", name = "B", models = listOf("shared", "b2"))
        )
        val keys = mapOf("a" to "ka", "b" to "kb")
        val hinted = ProviderPool.candidates(providers, keys, providerHint = "b", modelOverride = "shared", auto = true)
        assertEquals("shared", hinted[0].model)
        assertEquals("b", hinted[0].providerId)
        assertEquals(listOf("shared", "a2", "b2"), hinted.drop(1).map { it.model })
        assertEquals("a", hinted[1].providerId)
        // override 不在列表里：借用 hint 的 provider 拼一个候选排最前
        val extra = ProviderPool.candidates(providers, keys, providerHint = "b", modelOverride = "brand-new", auto = true)
        assertEquals("brand-new", extra[0].model)
        assertEquals("b", extra[0].providerId)
        assertEquals(5, extra.size)
    }

    @Test
    fun candidates_cappedByMaxAttempts() {
        val many = (1..40).map { "m$it" }
        val result = ProviderPool.candidates(
            listOf(provider(models = many)), mapOf("deepseek" to "k"), null, null, auto = true
        )
        assertEquals(ProviderPool.MAX_ATTEMPTS, result.size)
    }

    // ———————— 2026-12-27 0.2.9 原生联网标记 ————————

    @Test
    fun nativeSearchFlag_survivesEncodeDecodeAndReachesCandidate() {
        val p = provider(nativeSearch = true)
        val decoded = ProviderPool.decode(ProviderPool.encode(listOf(p)))
        assertTrue(decoded.single().nativeSearch)
        // 默认关闭，老数据解码后仍为 false
        assertFalse(provider().nativeSearch)
        val candidates = ProviderPool.candidates(
            listOf(p), mapOf("deepseek" to "k"), null, null, auto = true
        )
        assertTrue(candidates.single().nativeSearch)
    }


    @Test
    fun isStrongModel_distinguishesProFromFlash() {
        assertTrue(ProviderPool.isStrongModel("deepseek-v4-pro"))
        assertTrue(ProviderPool.isStrongModel("mimo-72b"))
        assertTrue(ProviderPool.isStrongModel("claude-sonnet"))
        assertFalse(ProviderPool.isStrongModel("gpt-4o"))
        assertFalse(ProviderPool.isStrongModel("mimo-flash"))
        assertFalse(ProviderPool.isStrongModel("deepseek-v4-flash"))
        assertFalse(ProviderPool.isStrongModel("gpt-4o-mini"))
        assertFalse(ProviderPool.isStrongModel("qwen-lite"))
    }

    @Test
    fun candidates_preferStrongPutsStrongModelFirst() {
        val p = provider(models = listOf("mimo-flash", "deepseek-v4-pro"))
        val keys = mapOf("deepseek" to "k")
        val normal = ProviderPool.candidates(listOf(p), keys, null, null, auto = true)
        assertEquals("mimo-flash", normal.first().model)
        val strong = ProviderPool.candidates(listOf(p), keys, null, null, auto = true, preferStrong = true)
        assertEquals("deepseek-v4-pro", strong.first().model)
        // 全部候选仍保留，失败可回落
        assertEquals(normal.map { it.model }.toSet(), strong.map { it.model }.toSet())
        // auto 关闭时尊重用户/配置顺序，不做强模型前置
        val off = ProviderPool.candidates(listOf(p), keys, null, null, auto = false, preferStrong = true)
        assertEquals("mimo-flash", off.first().model)
    }

    @Test
    fun parseModels_supportsOpenAiShapeAndAliases() {
        val openAi = """{"object":"list","data":[{"id":"gpt-4o-mini"},{"id":"gpt-4o"},{"id":"gpt-4o"}]}"""
        assertEquals(listOf("gpt-4o", "gpt-4o-mini"), AiProviderApi.parseModels(openAi))
        assertEquals(listOf("a", "b"), AiProviderApi.parseModels("""{"models":[{"name":"b"},{"id":"a"}]}"""))
        assertEquals(listOf("x", "y"), AiProviderApi.parseModels("""["y","x"]"""))
        assertEquals(emptyList<String>(), AiProviderApi.parseModels(""))
        assertEquals(emptyList<String>(), AiProviderApi.parseModels("not json"))
        assertEquals(emptyList<String>(), AiProviderApi.parseModels("""{"data":[]}"""))
    }
}
