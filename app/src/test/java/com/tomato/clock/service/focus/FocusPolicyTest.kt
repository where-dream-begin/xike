package com.tomato.clock.service.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FocusPolicyTest {

    @Test
    fun picksLongestUsage() {
        val durations = mapOf("cn.a" to 100_000L, "cn.b" to 300_000L)
        assertEquals("cn.b", UsageStatsRecentAppProbe.pickTopApp(durations, "com.tomato.clock", emptySet()))
    }

    @Test
    fun excludesSelfAndWhitelist() {
        val durations = mapOf(
            "self" to 999_000L,
            "w" to 500_000L,
            "x" to 60_000L
        )
        assertEquals(
            "x",
            UsageStatsRecentAppProbe.pickTopApp(durations, selfPackage = "self", whitelist = setOf("w"))
        )
    }

    @Test
    fun allExcludedReturnsNull() {
        val durations = mapOf("self" to 999_000L, "w" to 500_000L)
        assertNull(
            UsageStatsRecentAppProbe.pickTopApp(durations, selfPackage = "self", whitelist = setOf("w"))
        )
    }

    @Test
    fun emptyReturnsNull() {
        assertNull(
            UsageStatsRecentAppProbe.pickTopApp(emptyMap(), selfPackage = "self", whitelist = emptySet())
        )
    }
}
