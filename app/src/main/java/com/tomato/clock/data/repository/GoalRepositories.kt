package com.tomato.clock.data.repository

import androidx.room.withTransaction
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.GoalEntity
import com.tomato.clock.data.db.TodoEntity
import kotlinx.coroutines.flow.Flow

/** 宏观目标仓储（020 §3.3 契约；000 §3.1：domain 经 Repository 访问 data） */
interface GoalRepository {
    fun observeAll(): Flow<List<GoalEntity>>
    suspend fun get(id: Long): GoalEntity?
    suspend fun add(title: String, description: String, deadlineAt: Long?, priority: Int, now: Long): Long
    suspend fun changeStatus(id: Long, status: Int, now: Long)
    suspend fun remove(id: Long)
    /** 预览确认后的批量落库：1 条 goal + N 条 todos（同事务）；todos 统一回填 goalId */
    suspend fun createWithTodos(goal: GoalEntity, todos: List<TodoEntity>): Long
}

class GoalRepositoryImpl(private val database: AppDatabase) : GoalRepository {

    private val goalDao get() = database.goalDao()
    private val todoDao get() = database.todoDao()

    override fun observeAll(): Flow<List<GoalEntity>> = goalDao.observeAll()

    override suspend fun get(id: Long): GoalEntity? = goalDao.getById(id)

    override suspend fun add(
        title: String, description: String, deadlineAt: Long?, priority: Int, now: Long
    ): Long = goalDao.insert(
        GoalEntity(
            title = title, description = description, deadlineAt = deadlineAt,
            priority = priority, status = 0, createdAt = now, updatedAt = now
        )
    )

    override suspend fun changeStatus(id: Long, status: Int, now: Long) {
        val goal = goalDao.getById(id) ?: return
        goalDao.update(goal.copy(status = status, updatedAt = now))
    }

    override suspend fun remove(id: Long) = database.withTransaction {
        // 2026-12-27：删除目标 = 级联清除它的规划、知识点、重排日志、子待办与目标本身（保留已完成的知识文档）
        database.goalPlanDao().deleteByGoal(id)
        val kps = database.knowledgeDao().getByGoal(id)
        kps.forEach { database.knowledgeDao().unlinkPoint(it.id) }
        database.knowledgeDao().deleteByGoal(id)
        database.replanLogDao().deleteByGoal(id)
        todoDao.deleteByGoal(id)
        goalDao.deleteById(id)
    }

    override suspend fun createWithTodos(goal: GoalEntity, todos: List<TodoEntity>): Long =
        database.withTransaction {
            val goalId = goalDao.insert(goal)
            todos.forEach { todoDao.insert(it.copy(goalId = goalId)) }
            goalId
        }
}