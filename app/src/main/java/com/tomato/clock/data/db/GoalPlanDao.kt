package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** 目标规划 DAO（2026-12-27 v6） */
@Dao
interface GoalPlanDao {

    @Query("SELECT * FROM goal_plans WHERE goalId = :goalId LIMIT 1")
    fun observeByGoal(goalId: Long): Flow<GoalPlanEntity?>

    @Query("SELECT * FROM goal_plans WHERE goalId = :goalId LIMIT 1")
    suspend fun getByGoal(goalId: Long): GoalPlanEntity?

    @Query("SELECT * FROM goal_plans")
    fun observeAll(): Flow<List<GoalPlanEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(plan: GoalPlanEntity)

    @Query("DELETE FROM goal_plans WHERE goalId = :goalId")
    suspend fun deleteByGoal(goalId: Long)

    /** 0.4.18：备份导出/恢复 */
    @Query("SELECT * FROM goal_plans ORDER BY goalId ASC")
    suspend fun getAll(): List<GoalPlanEntity>

    @Query("DELETE FROM goal_plans")
    suspend fun clearAll()
}
