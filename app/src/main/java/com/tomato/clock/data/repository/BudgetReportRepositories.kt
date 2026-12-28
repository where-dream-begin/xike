package com.tomato.clock.data.repository

import com.tomato.clock.data.db.*
import kotlinx.coroutines.flow.Flow

interface BudgetRepository {
    fun observeEntries(start: Long, end: Long): Flow<List<BudgetEntryEntity>>
    /** 无记录时返回 0L */
    suspend fun sumByType(isExpense: Boolean, start: Long, end: Long): Long
    suspend fun addEntry(amountCents: Long, isExpense: Boolean, category: String,
                         note: String, spentAt: Long): Long
    suspend fun updateEntry(entry: BudgetEntryEntity)
    suspend fun removeEntry(id: Long)
    /** 月度限额幂等写入：month 已存在时更新限额 */
    suspend fun setMonthlyLimit(month: String, monthlyLimitCents: Long, createdAt: Long)
    suspend fun getMonthlyPlan(month: String): BudgetPlanEntity?
    fun observeAllPlans(): Flow<List<BudgetPlanEntity>>
}

class BudgetRepositoryImpl(private val dao: BudgetDao) : BudgetRepository {

    override fun observeEntries(start: Long, end: Long): Flow<List<BudgetEntryEntity>> =
        dao.observeEntriesBetween(start, end)

    override suspend fun sumByType(isExpense: Boolean, start: Long, end: Long): Long =
        dao.sumBetween(isExpense, start, end) ?: 0L

    override suspend fun addEntry(amountCents: Long, isExpense: Boolean, category: String,
                                  note: String, spentAt: Long): Long =
        dao.insertEntry(
            BudgetEntryEntity(
                amountCents = amountCents, isExpense = isExpense,
                category = category, note = note, spentAt = spentAt
            )
        )

    override suspend fun updateEntry(entry: BudgetEntryEntity) = dao.updateEntry(entry)

    override suspend fun removeEntry(id: Long) = dao.deleteEntry(id)

    override suspend fun setMonthlyLimit(month: String, monthlyLimitCents: Long, createdAt: Long) {
        val existing = dao.getPlanByMonth(month)
        if (existing == null) {
            dao.insertPlan(BudgetPlanEntity(month = month, monthlyLimitCents = monthlyLimitCents, createdAt = createdAt))
        } else {
            dao.updatePlan(existing.copy(monthlyLimitCents = monthlyLimitCents))
        }
    }

    override suspend fun getMonthlyPlan(month: String): BudgetPlanEntity? = dao.getPlanByMonth(month)

    override fun observeAllPlans(): Flow<List<BudgetPlanEntity>> = dao.observeAllPlans()
}
