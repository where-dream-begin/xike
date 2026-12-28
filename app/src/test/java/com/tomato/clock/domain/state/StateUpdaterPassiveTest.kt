package com.tomato.clock.domain.state

import com.tomato.clock.data.db.ChatMessageEntity
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.domain.chat.ChatRoles
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 025 T4：A6 被动触发检测（022 suggestEvents 的生产端接线与去重条件） */
class StateUpdaterPassiveTest {

    private class FakeChatRepository(private val texts: Map<Pair<Int, Long>, List<String>>) : ChatRepository {
        override fun observeMessages(scopeType: Int, scopeId: Long, limit: Int): Flow<List<ChatMessageEntity>> =
            flowOf((texts[scopeType to scopeId] ?: emptyList()).mapIndexed { i, s ->
                ChatMessageEntity(
                    id = i + 1L, scopeType = scopeType, scopeId = scopeId, role = ChatRoles.USER,
                    content = s, compressed = false, createdAt = i + 1L
                )
            })
        override suspend fun append(scopeType: Int, scopeId: Long, role: Int, content: String, now: Long, reasoning: String, completionTokens: Int, reasoningTokens: Int): Long = 0L
        override suspend fun getSummary(scopeKey: String) = null
        override suspend fun putSummary(scopeKey: String, stateJson: String, now: Long) = Unit
        override suspend fun uncompressedCount(scopeType: Int, scopeId: Long): Int = 0
        override suspend fun markCompressed(scopeType: Int, scopeId: Long, beforeId: Long) = Unit
        override suspend fun deleteFrom(scopeType: Int, scopeId: Long, fromId: Long) = Unit
        override fun scopeKey(scopeType: Int, scopeId: Long): String = "$scopeType:$scopeId"
    }

    private fun todo(id: Long, title: String = "t$id") = TodoEntity(
        id = id, title = title, subject = "", detail = "", priority = 2, estimatedMinutes = 25,
        startTime = null, status = 0, aiGenerated = false, sortWeight = 0.0,
        createdAt = 1L, updatedAt = 1L, completedAt = null
    )

    private fun sess(id: Long, todoId: Long, start: Long, minutes: Int, completed: Boolean = false) =
        PomodoroSessionEntity(id = id, todoId = todoId, startedAt = start, endedAt = start + minutes * 60_000L, plannedMinutes = 25, completed = completed)

    private fun updater(todos: FakeTodoRepository, pomo: FakeStatePomodoroRepository, chat: FakeChatRepository) =
        StateUpdater(
            userStateRepository = FakeUserStateRepository(),
            todoRepository = todos,
            pomodoroRepository = pomo,
            chatRepository = chat,
            now = { NOW }
        )

    @Test fun twoShortFocusSessionsYieldTooFineSuggestion() = runBlocking {
        val todos = FakeTodoRepository().apply { seed(listOf(todo(1, "复习线代"), todo(2, "背单词"))) }
        val pomo = FakeStatePomodoroRepository().apply {
            seed(listOf(sess(1, 1, NOW - 7_200_000L, 5), sess(2, 1, NOW - 3_600_000L, 5)))
        }
        val hits = updater(todos, pomo, FakeChatRepository(emptyMap())).detectPassiveTriggers(NOW)
        assertEquals(1, hits.size)
        assertEquals(1L, hits[0].todoId)
        assertEquals(PassiveTriggerDetector.REASON_TOO_FINE, hits[0].reason)
    }

    @Test fun weakChatExpressionsYieldTooHardSuggestion() = runBlocking {
        val todos = FakeTodoRepository().apply { seed(listOf(todo(1, "复习线代"))) }
        val pomo = FakeStatePomodoroRepository()
        val chat = FakeChatRepository(mapOf((ChatScope.TODO to 1L) to listOf("这块太难了", "我真的不会", "看不懂啊")))
        val hits = updater(todos, pomo, chat).detectPassiveTriggers(NOW)
        assertEquals(1, hits.size)
        assertEquals(1L, hits[0].todoId)
        assertEquals(PassiveTriggerDetector.REASON_TOO_HARD, hits[0].reason)
    }

    @Test fun noTriggerYieldsEmptyList() = runBlocking {
        val todos = FakeTodoRepository().apply { seed(listOf(todo(1))) }
        val pomo = FakeStatePomodoroRepository().apply { seed(listOf(sess(1, 1, NOW - 3_600_000L, 25, completed = true))) }
        val hits = updater(todos, pomo, FakeChatRepository(emptyMap())).detectPassiveTriggers(NOW)
        assertTrue(hits.isEmpty())
    }

    companion object { const val NOW = 1_800_000_000_000L }
}
