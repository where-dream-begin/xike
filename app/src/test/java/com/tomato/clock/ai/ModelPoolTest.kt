package com.tomato.clock.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 v10.3：模型列表与自动切换规则 */
class ModelPoolTest {

    @Test
    fun parseSupportsMultipleSeparatorsAndDedupe() {
        val models = ModelPool.parse("org/a, b，a; c\nd")
        assertEquals(listOf("org/a", "b", "a", "c", "d"), models)
        assertEquals(listOf("x", "y"), ModelPool.parse("x, y，x; x"))
    }

    @Test
    fun parseLimitsModelCount() {
        val raw = (1..12).joinToString(",") { "m$it" }
        assertEquals(ModelPool.MAX_MODELS, ModelPool.parse(raw).size)
    }

    @Test
    fun candidatesPutPrimaryFirst() {
        assertEquals(
            listOf("main", "b", "c"),
            ModelPool.candidates(" main ", listOf("b", "main", "c"))
        )
    }

    @Test
    fun nextAfterReturnsFollowingModelOrNull() {
        val candidates = listOf("a", "b", "c")
        assertEquals("b", ModelPool.nextAfter("a", candidates))
        assertEquals("c", ModelPool.nextAfter("b", candidates))
        assertNull(ModelPool.nextAfter("c", candidates))
        assertEquals("a", ModelPool.nextAfter("unknown", candidates))
    }

    @Test
    fun switchableFailuresAreQuotaAndNetworkOnly() {
        assertTrue(ModelPool.isModelSwitchable(AiResult.Failure.Quota(429)))
        assertTrue(ModelPool.isModelSwitchable(AiResult.Failure.Network(java.io.IOException("HTTP 502"))))
        assertFalse(ModelPool.isModelSwitchable(AiResult.Failure.Auth(401)))
        assertFalse(ModelPool.isModelSwitchable(AiResult.Failure.Parse("bad")))
        assertFalse(ModelPool.isModelSwitchable(AiResult.Failure.Disabled))
    }

    @Test
    fun encodeRoundTrips() {
        val models = listOf("a", "b")
        assertEquals(models, ModelPool.parse(ModelPool.encode(models)))
    }

    @Test
    fun resolveModelsHonoursAutoSwitch() {
        val pool = listOf("b", "c")
        // auto 关：只用主模型
        assertEquals(listOf("main"), ModelPool.resolveModels("main", pool, null, auto = false))
        // auto 开：主模型 + 备用
        assertEquals(listOf("main", "b", "c"), ModelPool.resolveModels("main", pool, null, auto = true))
    }

    @Test
    fun resolveModelsHonoursSessionOverride() {
        // 手动指定 + auto 开：指定模型优先，再按列表兜底
        assertEquals(
            listOf("b", "main", "c"),
            ModelPool.resolveModels("main", listOf("b", "c"), "b", auto = true)
        )
        // 手动指定 + auto 关：只用指定模型
        assertEquals(listOf("b"), ModelPool.resolveModels("main", listOf("b", "c"), "b", auto = false))
    }
}
