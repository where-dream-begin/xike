package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TodoDao {
    /** 主列表：AI 权重降序 → 优先级升序 → 有时间的排前 → 时间升序 */
    @Query("SELECT * FROM todos ORDER BY sortWeight DESC, priority ASC, startTime IS NULL ASC, startTime ASC")
    fun observeAll(): Flow<List<TodoEntity>>

    @Query("SELECT * FROM todos WHERE id = :id")
    suspend fun getById(id: Long): TodoEntity?

    @Query("SELECT * FROM todos WHERE status = :status")
    suspend fun getByStatus(status: Int): List<TodoEntity>

    /** 020 授权追加：目标树读取（002 §3.1 同步） */
    @Query("SELECT * FROM todos WHERE goalId = :goalId ORDER BY id ASC")
    suspend fun getByGoal(goalId: Long): List<TodoEntity>

    @Query("SELECT * FROM todos WHERE completedAt >= :dayStart AND completedAt < :dayEnd")
    suspend fun getByCompletedRange(dayStart: Long, dayEnd: Long): List<TodoEntity>

    /** 将已过截止点的未完成待办标记为过期，返回受影响行数 */
    @Query("UPDATE todos SET status = 4, updatedAt = :now WHERE status = 0 AND startTime IS NOT NULL AND startTime + estimatedMinutes * 60000 <= :now")
    suspend fun markExpired(now: Long): Int

    @Insert
    suspend fun insert(todo: TodoEntity): Long

    @Update
    suspend fun update(todo: TodoEntity)

    @Query("UPDATE todos SET status = :status, completedAt = :completedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: Int, completedAt: Long?, updatedAt: Long)

    @Query("UPDATE todos SET sortWeight = :sortWeight, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateSortWeight(id: Long, sortWeight: Double, updatedAt: Long)

    @Query("DELETE FROM todos WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 2026-12-27：删除目标时级联清掉它的全部子待办 */
    @Query("DELETE FROM todos WHERE goalId = :goalId")
    suspend fun deleteByGoal(goalId: Long)

    /** 0.4.21：读取同一循环组的全部轮次（删除单轮后重排编号用） */
    @Query("SELECT * FROM todos WHERE cycleGroupId = :groupId ORDER BY cycleIndex ASC, id ASC")
    suspend fun getByCycleGroupId(groupId: Long): List<TodoEntity>

    /** 0.4.21：删除整个循环组 */
    @Query("DELETE FROM todos WHERE cycleGroupId = :groupId")
    suspend fun deleteByCycleGroupId(groupId: Long)

    /** 021 授权追加：进度评估写入 progressPercent */
    @Query("UPDATE todos SET progressPercent = :percent, updatedAt = :now WHERE id = :id")
    suspend fun updateProgress(id: Long, percent: Int, now: Long)

    /** 2026-12-27：每日总结负反馈修正预估时长 */
    @Query("UPDATE todos SET estimatedMinutes = :minutes, updatedAt = :now WHERE id = :id")
    suspend fun updateEstimatedMinutes(id: Long, minutes: Int, now: Long)

    // 018 T2 契约扩展：备份导出全量读取
    @Query("SELECT * FROM todos")
    suspend fun getAll(): List<TodoEntity>

    // 018 T2 契约扩展：恢复前清空（单事务内）
    @Query("DELETE FROM todos")
    suspend fun clearAll()
}
