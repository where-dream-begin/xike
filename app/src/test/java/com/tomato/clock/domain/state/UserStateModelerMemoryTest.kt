package com.tomato.clock.domain.state

import com.tomato.clock.data.db.AiMemoryEntity
import com.tomato.clock.data.db.KnowledgePointEntity
import com.tomato.clock.data.db.ReviewCardEntity
import com.tomato.clock.data.db.ReviewLogEntity
import com.tomato.clock.data.repository.AiMemoryRepository
import com.tomato.clock.data.repository.KnowledgeRepository
import com.tomato.clock.data.repository.ReviewCardRepository
import com.tomato.clock.data.repository.ReviewLogRepository
import com.tomato.clock.domain.goal.KnowledgePoint
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.12：记忆 / 能力 / 多维综合评定从真实事实源推导，且缺失数据不硬扣分 */
class UserStateModelerMemoryTest {
    private val now = 1_768_642_800_000L
    private val day = 86_400_000L

    private fun knowledge(id: Long, name: String, mastery: Int) = KnowledgePointEntity(
        id = id, goalId = 1, name = name, estimatedMinutes = 30, masteryScore = mastery,
        createdAt = now - 30 * day, updatedAt = now
    )

    private fun card(id: Long, reviewCount: Int, stability: Double, dueAt: Long, lapses: Int = 0) =
        ReviewCardEntity(
            id = id, todoId = null, subject = "数学", front = "f$id", back = "b$id",
            stability = stability, difficulty = 5.0, intervalDays = 3, dueAt = dueAt,
            lastReviewAt = if (reviewCount > 0) now - day else 0L,
            reviewCount = reviewCount, lapses = lapses, phase = 2, createdAt = now - 20 * day
        )

    private fun log(id: Long, rating: Int) = ReviewLogEntity(
        id = id, cardId = 1, rating = rating, reviewedAt = now - id * day, elapsedDays = 1
    )

    private fun memory(id: Long, key: String, content: String) = AiMemoryEntity(
        id = id, scopeType = 0, scopeId = 0, key = key, content = content,
        createdAt = now - 20 * day, updatedAt = now - id * day
    )

    private class FakeKnowledge(private val list: List<KnowledgePointEntity>) : KnowledgeRepository {
        override fun observeByGoal(goalId: Long): Flow<List<KnowledgePointEntity>> = flowOf(list.filter { it.goalId == goalId })
        override fun observeAll(): Flow<List<KnowledgePointEntity>> = flowOf(list)
        override suspend fun getByGoal(goalId: Long): List<KnowledgePointEntity> = list.filter { it.goalId == goalId }
        override suspend fun getById(id: Long): KnowledgePointEntity? = list.firstOrNull { it.id == id }
        override suspend fun seedForGoal(goalId: Long, subject: String, points: List<KnowledgePoint>, now: Long): Map<String, Long> = emptyMap()
        override suspend fun linkTodo(todoId: Long, pointId: Long) = Unit
        override suspend fun unlinkTodo(todoId: Long) = Unit
        override suspend fun pointsForTodo(todoId: Long): List<KnowledgePointEntity> = emptyList()
        override suspend fun linksForGoal(goalId: Long): Map<Long, List<Long>> = emptyMap()
        override suspend fun addMastery(id: Long, delta: Int, now: Long): Int = 0
        override suspend fun prerequisites(goalId: Long): Map<Long, List<Long>> = emptyMap()
        override suspend fun adjustMinutes(id: Long, minutes: Int, now: Long) = Unit
        override suspend fun masteredElsewhere(subject: String, threshold: Int): List<String> = emptyList()
        override suspend fun removeByGoal(goalId: Long) = Unit
    }

    private class FakeCards(private val list: List<ReviewCardEntity>) : ReviewCardRepository {
        override fun observeAll(): Flow<List<ReviewCardEntity>> = flowOf(list)
        override suspend fun get(id: Long): ReviewCardEntity? = list.firstOrNull { it.id == id }
        override suspend fun getAll(): List<ReviewCardEntity> = list
        override suspend fun getDue(now: Long, limit: Int): List<ReviewCardEntity> = list.filter { it.dueAt <= now }.take(limit)
        override suspend fun countDue(now: Long): Int = list.count { it.dueAt <= now }
        override suspend fun add(subject: String, front: String, back: String, todoId: Long?, dueAt: Long, createdAt: Long): Long = 1L
        override suspend fun updateCard(card: ReviewCardEntity) = Unit
    }

    private class FakeLogs(private val list: List<ReviewLogEntity>) : ReviewLogRepository {
        override fun observeByCard(cardId: Long): Flow<List<ReviewLogEntity>> = flowOf(list.filter { it.cardId == cardId })
        override suspend fun record(cardId: Long, rating: Int, reviewedAt: Long, elapsedDays: Int): Long = 1L
        override suspend fun getByRange(startMillis: Long, endMillis: Long): List<ReviewLogEntity> =
            list.filter { it.reviewedAt in startMillis..endMillis }
    }

    private class FakeMemories(private val list: List<AiMemoryEntity>) : AiMemoryRepository {
        override suspend fun save(scopeType: Int, scopeId: Long, key: String, content: String, now: Long): Boolean = false
        override suspend fun search(scopeType: Int, scopeId: Long, query: String, limit: Int): List<AiMemoryEntity> = list.take(limit)
        override suspend fun recent(scopeType: Int, scopeId: Long, limit: Int): List<AiMemoryEntity> = list.take(limit)
        override suspend fun all(limit: Int): List<AiMemoryEntity> = list.take(limit)
        override suspend fun clear() = Unit
    }

    @Test fun build_derivesMemoryAbilityAndCompositeEvaluationFromSources() = runTest {
        val out = UserStateModeler.build(
            base = UserStateJson.empty(),
            todoRepository = FakeTodoRepository(),
            pomodoroRepository = FakeStatePomodoroRepository(),
            now = now,
            knowledgeRepository = FakeKnowledge(listOf(
                knowledge(1, "高等数学", 80),
                knowledge(2, "英语听力", 40)
            )),
            reviewCardRepository = FakeCards(listOf(
                card(1, reviewCount = 3, stability = 10.0, dueAt = now + day, lapses = 1),
                card(2, reviewCount = 0, stability = 0.0, dueAt = now - day, lapses = 2)
            )),
            reviewLogRepository = FakeLogs(listOf(log(1, 4), log(2, 3), log(3, 1), log(4, 2))),
            memoryRepository = FakeMemories(listOf(
                memory(1, "学习偏好", "喜欢先做题再总结，晚上专注力更好"),
                memory(2, "作息习惯", "周末容易熬夜，需要提醒")
            ))
        )

        val memory = out.memory
        assertEquals(2, memory.longTermCount)
        assertEquals(2, memory.cardCount)
        assertEquals(1, memory.dueCount)
        assertEquals(4, memory.reviewLogs30d)
        assertEquals(50, memory.recallRate)
        assertEquals(3, memory.totalLapses)
        assertEquals(2, memory.knowledgeCount)
        assertEquals(60, memory.knowledgeMastery)
        assertEquals(listOf("英语听力"), memory.weakKnowledge)
        assertEquals(listOf("高等数学"), memory.strongKnowledge)
        assertEquals(10.0, memory.avgStabilityDays, 1e-9)
        assertTrue(memory.memoryTopics.contains("学习偏好"))
        assertEquals(2, memory.memorySnippets.size)
        assertEquals(49, memory.score)
        assertEquals("正在巩固", memory.level)

        val ability = out.ability
        assertEquals(60, ability.knowledgeMastery)
        assertEquals(50, ability.recallRate)
        assertEquals(56, ability.score)
        assertEquals("稳步提升", ability.level)
        assertTrue(ability.basis.any { it.contains("知识点掌握 60%") })
        assertTrue(ability.basis.any { it.contains("复习正确率 50%") })

        val evaluation = out.evaluation
        assertEquals(mapOf("记忆" to 49, "能力" to 56), evaluation.dimensionScores)
        assertEquals(50, evaluation.confidence)
        assertEquals(53, evaluation.overallScore)
        assertEquals("仍在积累", evaluation.level)
        assertEquals(2, evaluation.highlights.size)
        assertEquals(2, evaluation.weakSpots.size)
        assertTrue(evaluation.summary.contains("数据覆盖 50%"))
    }

    @Test fun build_keepsBaseMemoryAndEvaluationWhenNewSourcesAreAbsent() = runTest {
        val baseMemory = MemoryStateJson(longTermCount = 3, score = 70, level = "记忆稳定")
        val baseEval = EvaluationStateJson(
            overallScore = 66, level = "稳定成长", confidence = 40,
            dimensionScores = mapOf("专注" to 66), summary = "旧画像"
        )
        val base = UserStateJson(memory = baseMemory, evaluation = baseEval)
        val out = UserStateModeler.build(
            base = base, todoRepository = FakeTodoRepository(),
            pomodoroRepository = FakeStatePomodoroRepository(), now = now
        )
        assertEquals(baseMemory, out.memory)
        assertEquals(baseEval, out.evaluation)
    }
}