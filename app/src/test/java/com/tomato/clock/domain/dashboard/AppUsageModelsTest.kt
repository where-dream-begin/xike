package com.tomato.clock.domain.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.4.48：看板「前台应用使用时长」三档快照选择与合计。 */
class AppUsageModelsTest {

    private val snapshot = AppUsageSnapshot(
        hasPermission = true,
        today = listOf(
            AppUsageItem("com.a", "应用A", 30 * 60_000L),
            AppUsageItem("com.b", "应用B", 15 * 60_000L)
        ),
        week = listOf(AppUsageItem("com.a", "应用A", 120 * 60_000L)),
        month = emptyList()
    )

    @Test
    fun selectsListByRange() {
        assertEquals(snapshot.today, snapshot.listFor(AppUsageRange.TODAY))
        assertEquals(snapshot.week, snapshot.listFor(AppUsageRange.WEEK))
        assertEquals(snapshot.month, snapshot.listFor(AppUsageRange.MONTH))
    }

    @Test
    fun totalsByRange() {
        assertEquals(45 * 60_000L, snapshot.totalMillis(AppUsageRange.TODAY))
        assertEquals(120 * 60_000L, snapshot.totalMillis(AppUsageRange.WEEK))
        assertEquals(0L, snapshot.totalMillis(AppUsageRange.MONTH))
    }

    @Test
    fun defaultSnapshotHasNoPermission() {
        val empty = AppUsageSnapshot()
        assertEquals(false, empty.hasPermission)
        assertEquals(0L, empty.totalMillis(AppUsageRange.TODAY))
    }
}
