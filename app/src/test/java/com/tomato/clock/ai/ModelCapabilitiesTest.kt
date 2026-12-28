package com.tomato.clock.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCapabilitiesTest {
    @Test fun multimodalCapabilitiesSummariseAndIntersect() {
        val all = ModelCapabilities(setOf(InputModality.TEXT, InputModality.IMAGE, InputModality.AUDIO, InputModality.VIDEO), source = ModelCapabilities.SOURCE_API)
        assertTrue(all.supportsAllInputs)
        assertTrue(all.supports(InputModality.VIDEO))
        assertTrue(all.supportsTextOutput)
        assertTrue(all.summary().contains("图片"))
        val imageOnly = ModelCapabilities(setOf(InputModality.TEXT, InputModality.IMAGE), source = ModelCapabilities.SOURCE_MANUAL)
        assertEquals(setOf(InputModality.TEXT, InputModality.IMAGE), all.intersect(imageOnly).inputs)
        assertFalse(imageOnly.supports(InputModality.AUDIO))
        assertTrue(ModelCapabilities.UNKNOWN.supports(InputModality.TEXT))
        assertFalse(ModelCapabilities.UNKNOWN.supports(InputModality.IMAGE))
    }

    @Test fun providerPoolRoundTripsModelCapabilities() {
        val caps = ModelCapabilities(setOf(InputModality.TEXT, InputModality.IMAGE), source = ModelCapabilities.SOURCE_API, checkedAt = 77L)
        val provider = AiProvider(id = "p1", name = "P1", baseUrl = "https://example.com/v1", models = listOf("m1"), modelCapabilities = mapOf("m1" to caps))
        val decoded = ProviderPool.decode(ProviderPool.encode(listOf(provider))).single()
        assertEquals(caps, decoded.modelCapabilities["m1"])
        assertEquals(caps, ProviderPool.candidates(listOf(decoded), mapOf("p1" to "k"), providerHint = null, modelOverride = null, auto = true).single().capabilities)
    }

    @Test fun catalogFillsMissingCapabilitiesButKeepsKnownOnes() {
        val json = """{ "xiaomi": { "name": "Xiaomi", "api": "https://api.xiaomimimo.com/v1", "models": { "mimo-v2.6-flash": { "input": ["text","image","audio","video"], "output": ["text"] } } } }"""
        val catalog = ModelCapabilityCatalog.parse(json)
        val manual = ModelCapabilities(setOf(InputModality.TEXT), source = ModelCapabilities.SOURCE_MANUAL)
        val providers = listOf(
            AiProvider(id = "xiaomi", name = "Xiaomi", baseUrl = "https://api.xiaomimimo.com/v1", models = listOf("mimo-v2.6-flash")),
            AiProvider(id = "other", name = "Other", baseUrl = "https://other.example/v1", models = listOf("plain"), modelCapabilities = mapOf("plain" to manual))
        )
        val filled = catalog.fillMissing(providers, 123L)
        val cap = filled.first().modelCapabilities["mimo-v2.6-flash"]!!
        assertTrue(cap.supportsAllInputs)
        assertEquals(ModelCapabilities.SOURCE_MODELS_DEV, cap.source)
        assertEquals(123L, cap.checkedAt)
        assertEquals(manual, filled.last().modelCapabilities["plain"])
        // Unknown models stay unknown; never invent search results
        val unknown = AiProvider(id = "p", name = "P", baseUrl = "https://unknown.example/v1", models = listOf("zzz-unknown"))
        assertEquals(unknown, catalog.fillMissing(listOf(unknown), 1L).single())
    }
}
