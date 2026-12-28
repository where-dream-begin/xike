package com.tomato.clock.data.repository

import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.KnowledgePointEntity
import com.tomato.clock.data.db.ReplanLogEntity
import com.tomato.clock.data.db.TodoKnowledgeEntity
import com.tomato.clock.domain.goal.KnowledgePoint
import kotlinx.coroutines.flow.Flow

/**
 * 知识点仓储（2026-12-27 v7）：
 * 目标拆解出的知识点独立落库，待办通过 todo_knowledge 多对多关联；
 * 掌握度由每日负反馈与自测回写，供精准重排与跨目标复用。
 */
interface KnowledgeRepository {
    fun observeByGoal(goalId: Long): Flow<List<KnowledgePointEntity>>
    fun observeAll(): Flow<List<KnowledgePointEntity>>
    suspend fun getByGoal(goalId: Long): List<KnowledgePointEntity>
    suspend fun getById(id: Long): KnowledgePointEntity?

    /** 落库并返回 name → id（同名复用，不重复建） */
    suspend fun seedForGoal(
        goalId: Long,
        subject: String,
        points: List<KnowledgePoint>,
        now: Long
    ): Map<String, Long>

    suspend fun linkTodo(todoId: Long, pointId: Long)
    suspend fun unlinkTodo(todoId: Long)

    /** 2026-12-27：某个待办关联的知识点（完成时即时自测用） */
    suspend fun pointsForTodo(todoId: Long): List<KnowledgePointEntity>

    /** goalId → (todoId → 知识点 id 列表) */
    suspend fun linksForGoal(goalId: Long): Map<Long, List<Long>>

    /** 掌握度增减（0-100），返回新分值 */
    suspend fun addMastery(id: Long, delta: Int, now: Long): Int

    /** 2026-12-27 v9：知识点 id → 前置知识点 id 列表（重排硬约束） */
    suspend fun prerequisites(goalId: Long): Map<Long, List<Long>>

    suspend fun adjustMinutes(id: Long, minutes: Int, now: Long)

    /** 其他目标已掌握（mastery ≥ [threshold]）的同名知识点，用于新目标去重提示 */
    suspend fun masteredElsewhere(subject: String, threshold: Int = 70): List<String>

    suspend fun removeByGoal(goalId: Long)
}

class KnowledgeRepositoryImpl(private val database: AppDatabase) : KnowledgeRepository {

    private val dao get() = database.knowledgeDao()

    override fun observeByGoal(goalId: Long): Flow<List<KnowledgePointEntity>> = dao.observeByGoal(goalId)

    override fun observeAll(): Flow<List<KnowledgePointEntity>> = dao.observeAll()

    override suspend fun getByGoal(goalId: Long): List<KnowledgePointEntity> = dao.getByGoal(goalId)

    override suspend fun getById(id: Long): KnowledgePointEntity? = dao.getById(id)

    override suspend fun seedForGoal(
        goalId: Long,
        subject: String,
        points: List<KnowledgePoint>,
        now: Long
    ): Map<String, Long> {
        val existing = dao.getByGoal(goalId).associateBy { it.name }
        val out = mutableMapOf<String, Long>()
        points.distinctBy { it.name }.forEach { p ->
            val id = existing[p.name]?.id ?: dao.insert(
                KnowledgePointEntity(
                    goalId = goalId,
                    name = p.name,
                    subject = subject,
                    estimatedMinutes = p.suggestedMinutes.coerceIn(5, 600),
                    masteryScore = 40,
                    source = p.source.take(200),
                    note = p.note.take(200),
                    lastReviewedAt = now,
                    createdAt = now,
                    updatedAt = now
                )
            )
            out[p.name] = id
        }
        // 2026-12-27 v9：第二遍把「前置知识点名称」映射成 id 落库（AI 只知道名称）
        points.forEach { p ->
            val selfId = out[p.name] ?: return@forEach
            val csv = com.tomato.clock.domain.goal.KnowledgeGraph.toCsv(
                p.prerequisites.mapNotNull { name -> out[name] ?: existing[name]?.id }
            )
            if (csv.isNotEmpty()) dao.updatePrerequisites(selfId, csv, now)
        }
        return out
    }

    override suspend fun linkTodo(todoId: Long, pointId: Long) =
        dao.link(TodoKnowledgeEntity(todoId, pointId))

    override suspend fun unlinkTodo(todoId: Long) = dao.unlinkTodo(todoId)

    override suspend fun pointsForTodo(todoId: Long): List<KnowledgePointEntity> =
        dao.refsForTodo(todoId).mapNotNull { dao.getById(it.knowledgePointId) }

    override suspend fun linksForGoal(goalId: Long): Map<Long, List<Long>> {
        val pointIds = dao.getByGoal(goalId).map { it.id }.toSet()
        return dao.allRefs()
            .filter { it.knowledgePointId in pointIds }
            .groupBy({ it.todoId }, { it.knowledgePointId })
    }

    override suspend fun addMastery(id: Long, delta: Int, now: Long): Int {
        val point = dao.getById(id) ?: return 0
        val score = (point.masteryScore + delta).coerceIn(0, 100)
        dao.updateMastery(id, score, now)
        return score
    }

    override suspend fun prerequisites(goalId: Long): Map<Long, List<Long>> =
        dao.getByGoal(goalId).associate { it.id to com.tomato.clock.domain.goal.KnowledgeGraph.parsePrerequisites(it.prerequisiteIds) }

    override suspend fun adjustMinutes(id: Long, minutes: Int, now: Long) {
        val point = dao.getById(id) ?: return
        dao.updateMinutes(id, (point.estimatedMinutes + minutes).coerceIn(5, 600), now)
    }

    override suspend fun masteredElsewhere(subject: String, threshold: Int): List<String> =
        dao.getAllOnce().asSequence()
            .filter { it.masteryScore >= threshold && it.name.isNotBlank() }
            .filter { subject.isBlank() || it.subject.isBlank() || it.subject == subject }
            .map { it.name }
            .distinct()
            .take(20)
            .toList()

    override suspend fun removeByGoal(goalId: Long) {
        dao.getByGoal(goalId).forEach { dao.unlinkPoint(it.id) }
        dao.deleteByGoal(goalId)
    }
}

/** 重排日志仓储（2026-12-27 v7） */
interface ReplanLogRepository {
    fun observe(goalId: Long): Flow<List<ReplanLogEntity>>
    suspend fun add(
        goalId: Long,
        reason: String,
        beforeCount: Int,
        afterCount: Int,
        movedCount: Int,
        minutesBefore: Int,
        minutesAfter: Int,
        now: Long
    )
    suspend fun get(goalId: Long): List<ReplanLogEntity>
    suspend fun removeByGoal(goalId: Long)
}

class ReplanLogRepositoryImpl(private val database: AppDatabase) : ReplanLogRepository {

    private val dao get() = database.replanLogDao()

    override fun observe(goalId: Long): Flow<List<ReplanLogEntity>> = dao.observeByGoal(goalId)

    override suspend fun add(
        goalId: Long,
        reason: String,
        beforeCount: Int,
        afterCount: Int,
        movedCount: Int,
        minutesBefore: Int,
        minutesAfter: Int,
        now: Long
    ) {
        dao.insert(
            ReplanLogEntity(
                goalId = goalId, at = now, reason = reason.take(300),
                beforeCount = beforeCount, afterCount = afterCount, movedCount = movedCount,
                minutesBefore = minutesBefore, minutesAfter = minutesAfter
            )
        )
    }

    override suspend fun get(goalId: Long): List<ReplanLogEntity> = dao.getByGoal(goalId)

    override suspend fun removeByGoal(goalId: Long) = dao.deleteByGoal(goalId)
}
