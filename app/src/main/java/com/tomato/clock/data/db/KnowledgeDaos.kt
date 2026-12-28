package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** 知识点与「待办↔知识点」关联 DAO（2026-12-27 v7） */
@Dao
interface KnowledgeDao {

    @Query("SELECT * FROM knowledge_points WHERE goalId = :goalId ORDER BY id ASC")
    fun observeByGoal(goalId: Long): Flow<List<KnowledgePointEntity>>

    @Query("SELECT * FROM knowledge_points WHERE goalId = :goalId ORDER BY id ASC")
    suspend fun getByGoal(goalId: Long): List<KnowledgePointEntity>

    @Query("SELECT * FROM knowledge_points ORDER BY id ASC")
    fun observeAll(): Flow<List<KnowledgePointEntity>>

    @Query("SELECT * FROM knowledge_points ORDER BY id ASC")
    suspend fun getAllOnce(): List<KnowledgePointEntity>

    @Query("SELECT * FROM knowledge_points WHERE id = :id")
    suspend fun getById(id: Long): KnowledgePointEntity?

    @Insert
    suspend fun insert(point: KnowledgePointEntity): Long

    @Query("UPDATE knowledge_points SET masteryScore = :score, lastReviewedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun updateMastery(id: Long, score: Int, now: Long)

    @Query("UPDATE knowledge_points SET estimatedMinutes = :minutes, updatedAt = :now WHERE id = :id")
    suspend fun updateMinutes(id: Long, minutes: Int, now: Long)

    @Query("UPDATE knowledge_points SET prerequisiteIds = :csv, updatedAt = :now WHERE id = :id")
    suspend fun updatePrerequisites(id: Long, csv: String, now: Long)

    @Query("DELETE FROM knowledge_points WHERE goalId = :goalId")
    suspend fun deleteByGoal(goalId: Long)

    @Query("DELETE FROM knowledge_points")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun link(ref: TodoKnowledgeEntity)

    @Query("SELECT * FROM todo_knowledge WHERE todoId = :todoId")
    suspend fun refsForTodo(todoId: Long): List<TodoKnowledgeEntity>

    @Query("SELECT * FROM todo_knowledge WHERE knowledgePointId = :knowledgePointId")
    suspend fun refsForPoint(knowledgePointId: Long): List<TodoKnowledgeEntity>

    @Query("SELECT * FROM todo_knowledge")
    suspend fun allRefs(): List<TodoKnowledgeEntity>

    @Query("DELETE FROM todo_knowledge WHERE todoId = :todoId")
    suspend fun unlinkTodo(todoId: Long)

    @Query("DELETE FROM todo_knowledge WHERE knowledgePointId = :knowledgePointId")
    suspend fun unlinkPoint(knowledgePointId: Long)

    @Query("DELETE FROM todo_knowledge")
    suspend fun clearRefs()
}

/** 重排日志 DAO（2026-12-27 v7） */
@Dao
interface ReplanLogDao {

    @Query("SELECT * FROM replan_logs WHERE goalId = :goalId ORDER BY at DESC LIMIT 20")
    fun observeByGoal(goalId: Long): Flow<List<ReplanLogEntity>>

    @Query("SELECT * FROM replan_logs WHERE goalId = :goalId ORDER BY at DESC LIMIT 20")
    suspend fun getByGoal(goalId: Long): List<ReplanLogEntity>

    @Insert
    suspend fun insert(log: ReplanLogEntity)

    @Query("DELETE FROM replan_logs WHERE goalId = :goalId")
    suspend fun deleteByGoal(goalId: Long)

    @Query("DELETE FROM replan_logs")
    suspend fun clearAll()

    /** 0.4.18：备份导出 */
    @Query("SELECT * FROM replan_logs ORDER BY id ASC")
    suspend fun getAll(): List<ReplanLogEntity>
}
