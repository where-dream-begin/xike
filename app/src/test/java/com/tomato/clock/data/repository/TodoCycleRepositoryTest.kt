package com.tomato.clock.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.domain.chat.ChatToolCall
import com.tomato.clock.domain.chat.ChatToolExecutor
import com.tomato.clock.domain.chat.ChatTools
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 0.4.15：循环拆解是真实落库的多个短待办，第 1 轮保留原 id/目标/学科。 */
@RunWith(RobolectricTestRunner::class)
class TodoCycleRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: TodoRepositoryImpl

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = TodoRepositoryImpl(db.todoDao(), db)
    }

    @After fun tearDown() = db.close()

    private suspend fun seed(total: Int = 170, start: Long? = 1_700_000_000_000L): Long = repo.add(
        title = "高数二重积分专题复习", subject = "数学", detail = "知识点：二重积分", priority = 1,
        estimatedMinutes = total, startTime = start, aiGenerated = true, sortWeight = 0.0, now = 1000L
    )

    @Test fun splitsIntoIndependentShortTodosWithCycleMetadataAndPreservedTotal() = runBlocking {
        val id = seed()
        val result = repo.splitIntoCycles(id, 50, 10, 5000L)
        assertTrue(result.message, result.ok)
        assertEquals(4, result.plan!!.rounds)
        val all = repo.observeTodos().first().sortedBy { it.cycleIndex }
        assertEquals(4, all.size)
        assertEquals(listOf(id) + result.ids.drop(1), all.map { it.id })
        assertEquals(listOf(50, 50, 50, 20), all.map { it.estimatedMinutes })
        assertEquals(170, all.sumOf { it.estimatedMinutes })
        assertTrue(all.all { it.cycleGroupId == id && it.cycleTotal == 4 && it.cycleBreakMinutes == 10 })
        assertEquals(listOf(1, 2, 3, 4), all.map { it.cycleIndex })
        assertTrue(all.all { it.subject == "数学" && it.priority == 1 && it.goalId == null && it.status == 0 })
        assertTrue(all.all { it.title.contains("/4轮") })
        val start = 1_700_000_000_000L
        assertEquals(listOf(start, start + 60 * 60_000L, start + 120 * 60_000L, start + 180 * 60_000L), all.map { it.startTime })
        val again = repo.splitIntoCycles(id, 25, 5, 6000L)
        assertFalse(again.ok)
        assertTrue(again.message.contains("已经"))
    }

    @Test fun deletingOneRoundRenumbersRemainingAndCollapsesLastRound() = runBlocking {
        val id = seed()
        val result = repo.splitIntoCycles(id, 50, 10, 5000L)
        assertTrue(result.message, result.ok)
        val second = repo.observeTodos().first().first { it.cycleIndex == 2 }
        repo.remove(second.id)
        val after = repo.observeTodos().first().sortedBy { it.cycleIndex }
        assertEquals(listOf(1, 2, 3), after.map { it.cycleIndex })
        assertTrue(after.all { it.cycleTotal == 3 && it.cycleGroupId == id })
        assertTrue(after.all { it.title.endsWith("/3轮") })
        assertTrue(after.none { it.title.contains("/4轮") })
        assertEquals(listOf(50, 50, 20), after.map { it.estimatedMinutes })
        // 再删到只剩一轮：清掉循环元数据并还原基础标题
        repo.remove(after[0].id)
        repo.remove(after[2].id)
        val last = repo.observeTodos().first().single()
        assertNull(last.cycleGroupId)
        assertEquals(0, last.cycleIndex)
        assertEquals(0, last.cycleTotal)
        assertEquals(0, last.cycleBreakMinutes)
        assertEquals("高数二重积分专题复习", last.title)
    }

    @Test fun removingWholeCycleDeletesAllRoundsButKeepsOthers() = runBlocking {
        val cycleId = seed()
        val result = repo.splitIntoCycles(cycleId, 50, 10, 5000L)
        assertTrue(result.ok)
        val otherId = repo.add(
            title = "普通待办", subject = "", detail = "", priority = 2,
            estimatedMinutes = 20, startTime = null, aiGenerated = false, sortWeight = 0.0, now = 2000L
        )
        repo.removeCycle(cycleId)
        val left = repo.observeTodos().first()
        assertEquals(1, left.size)
        assertEquals(otherId, left.single().id)
    }

    @Test fun refusesCompletedOrUnnecessarilyShortTodo() = runBlocking {
        val id = seed(total = 80)
        val noNeed = repo.splitIntoCycles(id, 100, 10, 5000L)
        assertFalse(noNeed.ok)
        assertTrue(noNeed.message.contains("无需拆解"))
        repo.changeStatus(id, 2, 4000L)
        val done = repo.splitIntoCycles(id, 50, 10, 5000L)
        assertFalse(done.ok)
        assertTrue(done.message.contains("未开始"))
    }

    @Test fun aiToolRequiresBothAnswersThenExecutesAndReturnsIds() = runBlocking {
        val id = seed()
        val executor = ChatToolExecutor(todoRepository = repo) { 9000L }
        fun call(args: String) = ChatToolCall("split_todo_into_cycles", Json.parseToJsonElement(args).jsonObject)
        val missingBreak = executor.execute(call("{\"id\":$id,\"focusMinutes\":50}"), ChatScope.USER, 0)
        assertFalse(missingBreak.ok)
        assertTrue(missingBreak.message.contains("breakMinutes"))
        val missingFocus = executor.execute(call("{\"id\":$id,\"breakMinutes\":10}"), ChatScope.USER, 0)
        assertFalse(missingFocus.ok)
        assertTrue(missingFocus.message.contains("focusMinutes"))
        assertEquals(1, repo.observeTodos().first().size)
        val ok = executor.execute(call("{\"id\":$id,\"focusMinutes\":50,\"breakMinutes\":10}"), ChatScope.USER, 0)
        assertTrue(ok.message, ok.ok)
        assertTrue(ok.message.contains("4 轮"))
        assertEquals(listOf(50, 50, 50, 20), repo.observeTodos().first().sortedBy { it.cycleIndex }.map { it.estimatedMinutes })
        assertTrue(ChatTools.isCoreTool(ChatTools.SPLIT_TODO_CYCLES))
        assertTrue(ChatTools.SPLIT_TODO_CYCLES in ChatTools.MUTATING)
        assertTrue(ChatTools.PROMPT.contains("ask_user_question") && ChatTools.PROMPT.contains("split_todo_into_cycles"))
    }
}
