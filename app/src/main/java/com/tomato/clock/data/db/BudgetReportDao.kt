package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {
    @Insert
    suspend fun insertEntry(entry: BudgetEntryEntity): Long

    @Update
    suspend fun updateEntry(entry: BudgetEntryEntity)

    @Query("DELETE FROM budget_entries WHERE id = :id")
    suspend fun deleteEntry(id: Long)

    @Query("SELECT * FROM budget_entries WHERE spentAt >= :start AND spentAt < :end ORDER BY spentAt DESC")
    fun observeEntriesBetween(start: Long, end: Long): Flow<List<BudgetEntryEntity>>

    /** 无匹配行时返回 null（调用方按 0 处理） */
    @Query("SELECT SUM(amountCents) FROM budget_entries WHERE isExpense = :isExpense AND spentAt >= :start AND spentAt < :end")
    suspend fun sumBetween(isExpense: Boolean, start: Long, end: Long): Long?

    @Insert
    suspend fun insertPlan(plan: BudgetPlanEntity): Long

    @Update
    suspend fun updatePlan(plan: BudgetPlanEntity)

    @Query("SELECT * FROM budget_plans WHERE month = :month LIMIT 1")
    suspend fun getPlanByMonth(month: String): BudgetPlanEntity?

    @Query("SELECT * FROM budget_plans ORDER BY month ASC")
    fun observeAllPlans(): Flow<List<BudgetPlanEntity>>

    // 018 T2 契约扩展：备份导出/恢复（entry 与 plan 各一组）
    @Query("SELECT * FROM budget_entries")
    suspend fun getAllEntries(): List<BudgetEntryEntity>

    @Query("DELETE FROM budget_entries")
    suspend fun clearAllEntries()

    @Query("SELECT * FROM budget_plans")
    suspend fun getAllPlans(): List<BudgetPlanEntity>

    @Query("DELETE FROM budget_plans")
    suspend fun clearAllPlans()
}

@Dao
interface StudyReportDao {
    @Query("SELECT * FROM study_reports WHERE date = :date LIMIT 1")
    suspend fun getByDate(date: String): StudyReportEntity?

    @Query("SELECT * FROM study_reports ORDER BY generatedAt DESC LIMIT 1")
    fun observeLatest(): Flow<StudyReportEntity?>

    @Query("SELECT * FROM study_reports ORDER BY generatedAt DESC")
    fun observeAll(): Flow<List<StudyReportEntity>>

    @Insert
    suspend fun insert(report: StudyReportEntity): Long

    @Update
    suspend fun update(report: StudyReportEntity)

    // 018 T2 契约扩展：备份导出/恢复
    @Query("SELECT * FROM study_reports")
    suspend fun getAll(): List<StudyReportEntity>

    @Query("DELETE FROM study_reports")
    suspend fun clearAll()
}
