package com.tomato.clock.domain.goal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 v9：知识点前置依赖（硬约束 + 环容忍） */
class KnowledgeGraphTest {

    @Test
    fun parseAndSerializeRoundTrip() {
        assertEquals(listOf(3L, 5L), KnowledgeGraph.parsePrerequisites("3, 5, 3, x"))
        assertEquals("3,5", KnowledgeGraph.toCsv(listOf(3, 5, 3)))
    }

    @Test
    fun prerequisiteComesFirst() {
        // 2 依赖 1；输入顺序是反的，排序后 1 必须在 2 前面
        val ordered = KnowledgeGraph.orderByPrerequisites(listOf(2L, 1L), mapOf(2L to listOf(1L)))
        assertEquals(listOf(1L, 2L), ordered)
    }

    @Test
    fun completedPrerequisiteIsIgnored() {
        // 1 不在剩余集合里（已完成），2 可以直接排
        val ordered = KnowledgeGraph.orderByPrerequisites(listOf(2L, 3L), mapOf(2L to listOf(1L)))
        assertEquals(listOf(2L, 3L), ordered)
    }

    @Test
    fun cycleFallsBackToOriginalOrderWithoutDroppingItems() {
        val ordered = KnowledgeGraph.orderByPrerequisites(
            listOf(1L, 2L, 3L),
            mapOf(1L to listOf(2L), 2L to listOf(1L))
        )
        assertEquals(setOf(1L, 2L, 3L), ordered.toSet())
        assertEquals(3, ordered.size)
        // 环上的两个知识点被顺延到最后，绝不会丢项
        assertEquals(3L, ordered.first())
    }

    @Test
    fun missingDependencyDoesNotBlock() {
        val ordered = KnowledgeGraph.orderByPrerequisites(listOf(5L), mapOf(5L to listOf(99L)))
        assertEquals(listOf(5L), ordered)
        assertTrue(ordered.isNotEmpty())
    }

    @Test
    fun orderTodosUsesEarliestLinkedPointPosition() {
        // 待办 10 关联知识点 2（被 1 依赖），待办 20 关联知识点 1 → 20 必须排在 10 之前
        val ordered = KnowledgeGraph.orderTodos(
            todoIds = listOf(10L, 20L),
            links = mapOf(10L to listOf(2L), 20L to listOf(1L)),
            prerequisites = mapOf(2L to listOf(1L))
        )
        assertEquals(listOf(20L, 10L), ordered)
    }

    @Test
    fun unlinkedTodosStayAtEnd() {
        val ordered = KnowledgeGraph.orderTodos(
            todoIds = listOf(30L, 10L),
            links = mapOf(10L to listOf(1L)),
            prerequisites = emptyMap()
        )
        assertEquals(listOf(10L, 30L), ordered)
    }
}
