package com.tomato.clock.domain.todo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.21：循环待办在待办列表中的聚拢排序、真实进度、下一轮顺延规则。 */
class TodoCycleRulesTest {

    private fun item(
        id: Long,
        group: Long? = null,
        index: Int = 0,
        total: Int = 0,
        status: Int = 0,
        title: String = "任务$id",
        minutes: Int = 25
    ) = TodoUiItem(
        id = id, title = title, subject = "", detail = "", priority = 2,
        estimatedMinutes = minutes, startTimeMillis = null, status = status,
        aiGenerated = false, sortWeight = 0.0, createdAt = 0L,
        cycleGroupId = group, cycleIndex = index, cycleTotal = total, cycleBreakMinutes = 5
    )

    @Test fun clusterRoundsKeepsGroupContiguousAndOrdered() {
        val items = listOf(
            item(10, status = 0, title = "普通A"),
            item(2, group = 1, index = 2, total = 3, title = "循环 · 第2/3轮"),
            item(3, group = 1, index = 3, total = 3, title = "循环 · 第3/3轮"),
            item(11, status = 0, title = "普通B"),
            item(1, group = 1, index = 1, total = 3, status = 2, title = "循环 · 第1/3轮")
        )
        val clustered = TodoCycleRules.clusterRounds(items)
        assertEquals(listOf(10L, 2L, 3L, 1L, 11L), clustered.map { it.id })
        // 未完成轮次在前，已完成轮次在后，组内按轮次与 id 稳定排列
        assertEquals(listOf(2, 3, 1), clustered.filter { it.cycleGroupId == 1L }.map { it.cycleIndex })
    }

    @Test fun progressCountsActualRemainingAfterRoundDeletedOrCancelled() {
        val items = listOf(
            item(1, group = 1, index = 1, total = 4, status = 2),
            item(3, group = 1, index = 3, total = 4, status = 0),
            item(4, group = 1, index = 4, total = 4, status = 1),
            item(5, group = 1, index = 5, total = 4, status = 3),
            item(9, group = 2, index = 1, total = 2, status = 0)
        )
        val p = TodoCycleRules.progress(1L, items)
        assertEquals(4, p.total)
        assertEquals(1, p.completed)
        assertEquals(2, p.remaining)
        assertEquals(0.25f, p.ratio, 0.0001f)
        val empty = TodoCycleRules.progress(null, items)
        assertEquals(0, empty.total)
        assertEquals(0f, empty.ratio, 0.0001f)
    }

    @Test fun nextPendingRoundSkipsDeletedOrCompletedNextRound() {
        val items = listOf(
            item(1, group = 1, index = 1, total = 4, status = 2),
            // 第 2 轮被删：缺失
            item(3, group = 1, index = 3, total = 4, status = 2),
            item(4, group = 1, index = 4, total = 4, status = 0),
            item(5, group = 2, index = 4, total = 4, status = 0)
        )
        assertEquals(4L, TodoCycleRules.nextPendingRound(1L, 1, items)?.id)
        assertNull(TodoCycleRules.nextPendingRound(1L, 4, items))
        assertNull(TodoCycleRules.nextPendingRound(null, 0, items))
    }

    @Test fun buildDisplayEntriesCollapsesGroupIntoStackedEntryWithCurrentRound() {
        val items = listOf(
            item(10, title = "普通A"),
            item(2, group = 1, index = 2, total = 3, title = "循环 · 第2/3轮"),
            item(3, group = 1, index = 3, total = 3, title = "循环 · 第3/3轮"),
            item(1, group = 1, index = 1, total = 3, status = 2, title = "循环 · 第1/3轮"),
            item(11, title = "普通B")
        )
        val entries = TodoCycleRules.buildDisplayEntries(items)
        assertEquals(3, entries.size)
        assertTrue(entries[0] is TodoDisplayEntry.Single && entries[0].key == "todo-10")
        val group = entries[1] as TodoDisplayEntry.CycleGroup
        assertEquals("cycle-1", group.key)
        assertEquals(listOf(2L, 3L, 1L), group.members.map { it.id })
        // 第 2 轮是第一个未完成轮次 → 堆叠卡正面展示它
        assertEquals(2L, group.current.id)
        assertTrue(entries[2] is TodoDisplayEntry.Single && entries[2].key == "todo-11")
    }

    @Test fun buildDisplayEntriesShowsLastRoundWhenGroupAllDone() {
        val items = listOf(
            item(1, group = 9, index = 1, total = 2, status = 2),
            item(2, group = 9, index = 2, total = 2, status = 2)
        )
        val entries = TodoCycleRules.buildDisplayEntries(items)
        assertEquals(1, entries.size)
        val group = entries.single() as TodoDisplayEntry.CycleGroup
        assertEquals(2L, group.current.id)
        assertEquals(2, group.members.size)
    }

    @Test fun stripRoundSuffixRestoresBaseTitle() {
        assertEquals("高数二重积分专题复习", TodoCycleRules.stripRoundSuffix("高数二重积分专题复习 · 第2/4轮"))
        assertEquals("普通标题", TodoCycleRules.stripRoundSuffix("普通标题"))
        assertTrue(TodoCycleRules.stripRoundSuffix(" · 第1/1轮") == " · 第1/1轮")
    }
}
