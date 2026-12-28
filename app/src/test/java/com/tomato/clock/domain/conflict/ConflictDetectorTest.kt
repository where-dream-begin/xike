package com.tomato.clock.domain.conflict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 017 T5：冲突检测纯函数单测（spec §6 用例 ≥9，TodoConflictInput 直测） */
class ConflictDetectorTest {

    /** 固定基准：分钟偏移换算为 epoch（10:00 起算） */
    private val base = 1_700_000_000_000L

    private fun input(
        id: Long,
        startMinute: Int,
        durationMinutes: Int,
        priority: Int = 2,
        status: Int = 0,
        start: Long? = base + startMinute * 60_000L
    ) = TodoConflictInput(
        id = id, title = "T$id", priority = priority,
        estimatedMinutes = durationMinutes, startTimeMillis = start, status = status
    )

    @Test
    fun overlappingDetected() {
        // A(10:00,60min,P1) B(10:30,60min,P2) → 1 组 2 条
        val groups = ConflictDetector.detect(listOf(input(1, 0, 60, priority = 1), input(2, 30, 60)))
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].todos.size)
    }

    @Test
    fun touchingNotConflict() {
        // A(10:00,60) B(11:00,60) → 端点相接不算重叠
        val groups = ConflictDetector.detect(listOf(input(1, 0, 60), input(2, 60, 60)))
        assertTrue(groups.isEmpty())
    }

    @Test
    fun nullStartExcluded() {
        // startTime=null 的待办不参与
        val groups = ConflictDetector.detect(
            listOf(input(1, 0, 60, start = null), input(2, 30, 60))
        )
        assertTrue(groups.isEmpty())
    }

    @Test
    fun completedExcluded() {
        // status 2/3/4 的待办不参与
        for (done in listOf(2, 3, 4)) {
            val groups = ConflictDetector.detect(
                listOf(input(1, 0, 60, status = done), input(2, 30, 60))
            )
            assertTrue("status=$done 应排除", groups.isEmpty())
        }
    }

    @Test
    fun suggestionKeepsHigherPriority() {
        // A(P1) B(P2) 重叠 → A 不动，B 顺延到 A 结束
        val a = input(1, 0, 60, priority = 1)
        val b = input(2, 30, 60, priority = 2)
        val group = ConflictDetector.detect(listOf(a, b)).first()
        val sugA = group.suggestion.first { it.id == a.id }
        val sugB = group.suggestion.first { it.id == b.id }
        assertEquals(a.startTimeMillis, sugA.startTimeMillis)
        assertEquals(ConflictDetector.endAt(a), sugB.startTimeMillis)
    }

    @Test
    fun suggestionSamePriorityKeepsEarlier() {
        // A(P1,10:00) B(P1,10:15) → A 保持，B 顺延
        val a = input(1, 0, 60, priority = 1)
        val b = input(2, 15, 60, priority = 1)
        val group = ConflictDetector.detect(listOf(a, b)).first()
        val sugA = group.suggestion.first { it.id == a.id }
        val sugB = group.suggestion.first { it.id == b.id }
        assertEquals(a.startTimeMillis, sugA.startTimeMillis)
        assertEquals(ConflictDetector.endAt(a), sugB.startTimeMillis)
    }

    @Test
    fun transitiveGrouping() {
        // A-B 重叠、B-C 重叠、A-C 不重叠 → 单组 3 条
        val a = input(1, 0, 60)    // 10:00-11:00
        val b = input(2, 30, 60)   // 10:30-11:30（与 A、C 均重叠）
        val c = input(3, 75, 60)   // 11:15-12:15（与 A 不重叠）
        val groups = ConflictDetector.detect(listOf(a, b, c))
        assertEquals(1, groups.size)
        assertEquals(3, groups[0].todos.size)
    }

    @Test
    fun suggestionNoGapBackshift() {
        // max 语义：任何建议时间都不得早于原时间（不前移）
        val a = input(1, 0, 60, priority = 1)
        val b = input(2, 30, 60, priority = 2)
        val c = input(3, 45, 30, priority = 3)
        val group = ConflictDetector.detect(listOf(a, b, c)).first()
        group.suggestion.forEach { suggested ->
            val original = group.todos.first { it.id == suggested.id }
            assertTrue(
                "${suggested.id} 不得前移",
                suggested.startTimeMillis!! >= original.startTimeMillis!!
            )
        }
    }

    @Test
    fun noOverlapNoWrite() {
        // 顺序无缝（0/60/120）→ detect 返回空（ViewModel 侧 0 次 reschedule）
        val groups = ConflictDetector.detect(
            listOf(input(1, 0, 60), input(2, 60, 60), input(3, 120, 60))
        )
        assertTrue(groups.isEmpty())
    }
}
