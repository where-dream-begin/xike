package com.tomato.clock.domain.strict

import com.tomato.clock.data.db.TodoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** 0.4.4 严格模式解锁口径：只看今日待办，往期遗留不再拦人 */
class StrictModeGateTest {

    private val zone = ZoneId.systemDefault()
    private val now = LocalDateTime.of(2026, 12, 28, 10, 0).atZone(zone).toInstant().toEpochMilli()
    private val dayStart = LocalDateTime.of(2026, 12, 28, 0, 0).atZone(zone).toInstant().toEpochMilli()

    private fun todo(
        id: Long,
        status: Int,
        title: String = "t$id",
        startTime: Long? = dayStart + 9 * 3_600_000L,
        createdAt: Long = dayStart
    ) = TodoEntity(
        id = id, title = title, subject = "", detail = "", priority = 2,
        estimatedMinutes = 25, startTime = startTime, status = status,
        aiGenerated = false, sortWeight = 0.0, createdAt = createdAt, updatedAt = createdAt,
        completedAt = null
    )

    @Test
    fun pendingOnlyCountsTodayActiveTodos() {
        val todos = listOf(
            todo(1, StrictModeGate.STATUS_PENDING),
            todo(2, StrictModeGate.STATUS_DOING),
            todo(3, StrictModeGate.STATUS_DONE),
            todo(4, StrictModeGate.STATUS_CANCELLED),
            todo(5, StrictModeGate.STATUS_EXPIRED),
            todo(6, StrictModeGate.STATUS_PENDING, startTime = dayStart - 3_600_000L, createdAt = dayStart - 86_400_000L)
        )
        assertEquals(listOf(1L, 2L), StrictModeGate.pending(todos, now).map { it.id })
        assertFalse(StrictModeGate.isUnlocked(todos, now))
    }

    @Test
    fun unlockedWhenTodayCleared_evenWithLegacyLeftovers() {
        assertTrue(StrictModeGate.isUnlocked(emptyList(), now))
        assertTrue(
            StrictModeGate.isUnlocked(
                listOf(
                    todo(1, StrictModeGate.STATUS_DONE),
                    todo(2, StrictModeGate.STATUS_CANCELLED),
                    todo(3, StrictModeGate.STATUS_EXPIRED),
                    todo(9, StrictModeGate.STATUS_PENDING, "昨天的遗留",
                        startTime = dayStart - 86_400_000L, createdAt = dayStart - 2 * 86_400_000L)
                ),
                now
            )
        )
    }

    @Test
    fun doingTodoAlwaysCountsToday_evenIfStartedYesterday() {
        val legacyDoing = todo(7, StrictModeGate.STATUS_DOING, startTime = dayStart - 3_600_000L, createdAt = dayStart - 86_400_000L)
        assertEquals(listOf(7L), StrictModeGate.pending(listOf(legacyDoing), now).map { it.id })
    }

    @Test
    fun unscheduledTodoCreatedTodayCountsToday() {
        val quick = todo(8, StrictModeGate.STATUS_PENDING, startTime = null, createdAt = dayStart + 1_000L)
        val oldQuick = todo(9, StrictModeGate.STATUS_PENDING, startTime = null, createdAt = dayStart - 86_400_000L)
        assertEquals(listOf(8L), StrictModeGate.pending(listOf(quick, oldQuick), now).map { it.id })
    }

    @Test
    fun summaryMentionsTodayOnly() {
        assertEquals(
            "今日待办已全部完成，严格模式不会拦住你",
            StrictModeGate.summary(listOf(todo(1, StrictModeGate.STATUS_DONE)), now)
        )
        assertEquals("今日还剩 1 条未完成：背单词", StrictModeGate.summary(listOf(todo(1, 0, "背单词")), now))
        assertEquals(
            "今日还剩 3 条待办未完成",
            StrictModeGate.summary(
                listOf(todo(1, 0), todo(2, 1), todo(3, 0), todo(4, StrictModeGate.STATUS_DONE)),
                now
            )
        )
    }
}
