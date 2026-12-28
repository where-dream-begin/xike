package com.tomato.clock.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import com.tomato.clock.data.repository.BudgetRepositoryImpl
import com.tomato.clock.data.repository.StudyReportRepositoryImpl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BudgetReportDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var budgetDao: BudgetDao
    private lateinit var reportDao: StudyReportDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        budgetDao = db.budgetDao()
        reportDao = db.studyReportDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun entry(amount: Long, isExpense: Boolean, spentAt: Long) = BudgetEntryEntity(
        amountCents = amount, isExpense = isExpense, category = "餐饮", note = "", spentAt = spentAt
    )

    @Test
    fun sumBetweenEmptyTableReturnsNull() = runTest {
        assertNull(budgetDao.sumBetween(isExpense = true, start = 0L, end = 1000L))
    }

    @Test
    fun sumBetweenFiltersByRangeAndType() = runTest {
        budgetDao.insertEntry(entry(1000, isExpense = true, spentAt = 100))
        budgetDao.insertEntry(entry(500, isExpense = false, spentAt = 100))
        budgetDao.insertEntry(entry(700, isExpense = true, spentAt = 200))

        // 区间 [150, 300) 仅命中第三笔支出
        assertEquals(700L, budgetDao.sumBetween(isExpense = true, start = 150L, end = 300L))
        // 全区间支出合计 = 1700（收入不计）
        assertEquals(1700L, budgetDao.sumBetween(isExpense = true, start = 0L, end = 1000L))
        // 全区间收入合计 = 500
        assertEquals(500L, budgetDao.sumBetween(isExpense = false, start = 0L, end = 1000L))
    }

    @Test
    fun setMonthlyLimitIsIdempotentPerMonth() = runTest {
        val repo = BudgetRepositoryImpl(budgetDao)
        repo.setMonthlyLimit(month = "2026-12", monthlyLimitCents = 100_000, createdAt = 1L)
        repo.setMonthlyLimit(month = "2026-12", monthlyLimitCents = 150_000, createdAt = 2L)

        val plans = db.budgetDao().observeAllPlans().first()
        assertEquals(1, plans.size)
        assertEquals(150_000L, plans[0].monthlyLimitCents)
        assertEquals(1L, plans[0].createdAt)
    }

    @Test
    fun upsertByDateIsIdempotentPerDate() = runTest {
        val repo = StudyReportRepositoryImpl(reportDao)
        val first = StudyReportEntity(
            date = "2026-12-25", subjectSummaries = "[]", overallSummary = "旧总结",
            score = 60, classification = "平稳", aiGenerated = true, generatedAt = 1L
        )
        val firstId = repo.upsertByDate(first)
        val second = first.copy(overallSummary = "新总结", score = 90, generatedAt = 2L)
        val secondId = repo.upsertByDate(second)

        assertEquals(firstId, secondId)
        val loaded = repo.getByDate("2026-12-25")!!
        assertEquals("新总结", loaded.overallSummary)
        assertEquals(90, loaded.score)
        assertNotNull(repo.getByDate("2026-12-25"))
    }
}
