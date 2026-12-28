package com.tomato.clock.domain.analyze

import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 025 T5：计划调整执行器（改期 / 拆分 / 缺失返回 false / 拒绝=不调用不生效） */
class AdjustmentExecutorTest {

    private val now = 1_800_000_000_000L

    private fun todo(
        id: Long, title: String = "t$id", goalId: Long? = null,
        startTime: Long? = null, est: Int = 25, status: Int = 0, progress: Int = 0
    ) = TodoEntity(
        id = id, title = title, subject = "", detail = "", priority = 2,
        estimatedMinutes = est, startTime = startTime, status = status,
        aiGenerated = false, sortWeight = 0.0, createdAt = 1L, updatedAt = 1L,
        completedAt = null, goalId = goalId, parentId = null, progressPercent = progress
    )

    @Test fun rescheduleKind0UpdatesStartTime() = runBlocking {
        val repo = FakeTodoRepository().apply { seed(listOf(todo(1, startTime = 100L, goalId = 7L))) }
        val out = AdjustmentExecutor(repo).apply(listOf(PlanAdjustment(kind = 0, todoId = 1, newStartAt = 999L, reason = "挪明早")), now)
        assertEquals(listOf(true), out)
        val t = repo.get(1)!!
        assertEquals(999L, t.startTime)
        assertEquals(now, t.updatedAt)
        assertEquals(0, t.status)
    }

    @Test fun splitKind1CreatesChildrenWithParentAndGoal() = runBlocking {
        val repo = FakeTodoRepository().apply { seed(listOf(todo(1, title = "线代", goalId = 77L, est = 60))) }
        val item = PlanAdjustment(
            kind = 1, todoId = 1, subTitles = listOf("第一章", "第二章"),
            subMinutes = listOf(20, 30), reason = "拆小"
        )
        val out = AdjustmentExecutor(repo).apply(listOf(item), now)
        assertEquals(listOf(true), out)
        val all = repo.observeTodos().first()
        val kids = all.filter { it.parentId == 1L }
        assertEquals(2, kids.size)
        assertEquals(listOf("第一章", "第二章"), kids.map { it.title })
        assertEquals(listOf(20, 30), kids.map { it.estimatedMinutes })
        assertTrue(kids.all { it.goalId == 77L && it.status == 0 && it.progressPercent == 0 })
        val parent = repo.get(1)!!
        assertEquals(0, parent.status)
        assertEquals(60, parent.estimatedMinutes)
    }

    @Test fun splitDefaultsMinutesTo25WhenMissing() = runBlocking {
        val repo = FakeTodoRepository().apply { seed(listOf(todo(1))) }
        val item = PlanAdjustment(kind = 1, todoId = 1, subTitles = listOf("只有标题"), subMinutes = emptyList())
        assertEquals(listOf(true), AdjustmentExecutor(repo).apply(listOf(item), now))
        val kid = repo.observeTodos().first().first { it.parentId == 1L }
        assertEquals(25, kid.estimatedMinutes)
    }

    @Test fun missingTodoReturnsFalse() = runBlocking {
        val repo = FakeTodoRepository()
        val out = AdjustmentExecutor(repo).apply(listOf(PlanAdjustment(kind = 0, todoId = 999, newStartAt = 5L)), now)
        assertEquals(listOf(false), out)
        assertTrue(repo.observeTodos().first().isEmpty())
    }

    @Test fun invalidKindReturnsFalse() = runBlocking {
        val repo = FakeTodoRepository().apply { seed(listOf(todo(1, startTime = 100L))) }
        val out = AdjustmentExecutor(repo).apply(listOf(PlanAdjustment(kind = 9, todoId = 1, newStartAt = 5L)), now)
        assertEquals(listOf(false), out)
        assertEquals(100L, repo.get(1)!!.startTime)
    }

    @Test fun rescheduleWithoutNewStartAtReturnsFalse() = runBlocking {
        val repo = FakeTodoRepository().apply { seed(listOf(todo(1, startTime = 100L))) }
        val out = AdjustmentExecutor(repo).apply(listOf(PlanAdjustment(kind = 0, todoId = 1, newStartAt = null)), now)
        assertEquals(listOf(false), out)
        assertEquals(100L, repo.get(1)!!.startTime)
    }

    @Test fun splitEmptyTitlesReturnsFalseAndCreatesNothing() = runBlocking {
        val repo = FakeTodoRepository().apply { seed(listOf(todo(1))) }
        val item = PlanAdjustment(kind = 1, todoId = 1, subTitles = listOf("  ", ""), subMinutes = listOf(10, 10))
        assertEquals(listOf(false), AdjustmentExecutor(repo).apply(listOf(item), now))
        assertTrue(repo.observeTodos().first().none { it.parentId == 1L })
    }

    @Test fun applyReturnsPerItemResults() = runBlocking {
        val repo = FakeTodoRepository().apply { seed(listOf(todo(1, startTime = 100L))) }
        val out = AdjustmentExecutor(repo).apply(
            listOf(
                PlanAdjustment(kind = 0, todoId = 1, newStartAt = 555L),
                PlanAdjustment(kind = 0, todoId = 404, newStartAt = 555L)
            ), now
        )
        assertEquals(listOf(true, false), out)
        assertEquals(555L, repo.get(1)!!.startTime)
    }

    @Test fun emptyApplyIsNoOpForRejectedProposals() = runBlocking {
        // 拒绝 = UI 丢弃提案、不调用 apply：待办保持原样
        val repo = FakeTodoRepository().apply { seed(listOf(todo(1, startTime = 100L))) }
        val out = AdjustmentExecutor(repo).apply(emptyList(), now)
        assertTrue(out.isEmpty())
        val t = repo.get(1)!!
        assertEquals(100L, t.startTime)
        assertNull(t.parentId)
        assertFalse(t.status == 2)
    }
}
