package com.tomato.clock.domain.budget

import com.tomato.clock.data.db.BudgetEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetMonthFactsTest {
    private fun e(id: Long, cents: Long, expense: Boolean = true, cat: String = "餐饮", note: String = "备注$id", at: Long = 1_800_000_000_000L + id) =
        BudgetEntryEntity(id = id, amountCents = cents, isExpense = expense, category = cat, note = note, spentAt = at)

    @Test fun listsEveryBillOfMonthNotOnlyLatest25() {
        val entries = (1L..40L).map { e(it, 100L + it, note = "MERCHANT-$it") }
        val text = BudgetMonthFacts.details("2026-12", entries, 0L)
        assertTrue(text.contains("共 40 笔记录"))
        assertTrue(text.contains("本月全部账单明细（按时间倒序，共 40 笔，全部列出无省略）"))
        for (i in 1L..40L) assertTrue("missing MERCHANT-$i", text.contains("MERCHANT-$i"))
        assertEquals(40, Regex("｜支出｜").findAll(text).count())
        assertFalse(text.contains("最近 25"))
        assertFalse(text.contains("以上为最近"))
    }

    @Test fun includesIncomeAndNeverTruncatesNote() {
        val longNote = "长备注:" + "x".repeat(180)
        val entries = listOf(e(1, 5000, false, "工资", longNote), e(2, 2500, true, "学习资料", "买书"))
        val text = BudgetMonthFacts.details("2026-12", entries, 5000)
        assertTrue(text.contains("收入 ¥50.00"))
        assertTrue(text.contains("长备注:" + "x".repeat(180)))
        assertTrue(text.contains("｜学习资料｜买书"))
        assertTrue(text.contains("月度限额 ¥50.00"))
    }

    @Test fun newestBillComesFirst() {
        val old = e(1, 100, note = "OLD-NEWEST", at = 1000L)
        val new = e(2, 100, note = "NEWEST", at = 2000L)
        val text = BudgetMonthFacts.details("2026-12", listOf(old, new), 0)
        assertTrue(text.indexOf("NEWEST") < text.indexOf("OLD-NEWEST"))
    }
}
