package com.tomato.clock.domain.budget

import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetDraftParserTest {

    private val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
        .parse("2026-12-28 12:00:00")!!.time

    @Test
    fun parsesSimpleExpense() {
        val d = BudgetDraftParser.parse("午饭 32 元", now)!!
        assertEquals(3200L, d.amountCents)
        assertTrue(d.isExpense)
        assertEquals("餐饮", d.category)
        assertEquals("午饭", d.note)
        assertEquals(now, d.spentAt)
        assertEquals("本地规则", d.source)
    }

    @Test
    fun parsesYesterdayWithTransportCategory() {
        val d = BudgetDraftParser.parse("昨天打车 18.5", now)!!
        assertEquals(1850L, d.amountCents)
        assertEquals("交通", d.category)
        assertEquals(now - 86_400_000L, d.spentAt)
    }

    @Test
    fun parsesDayBeforeYesterday() {
        val d = BudgetDraftParser.parse("前天买书 96 块", now)!!
        assertEquals(9600L, d.amountCents)
        assertEquals("学习资料", d.category)
        assertEquals(now - 2 * 86_400_000L, d.spentAt)
    }

    @Test
    fun detectsIncome() {
        val d = BudgetDraftParser.parse("工资到账 8000", now)!!
        assertEquals(800000L, d.amountCents)
        assertTrue(!d.isExpense)
        assertEquals("其他", d.category)
    }

    @Test
    fun prefersNumberWithUnit() {
        // 「3 本书」不是金额，应取带「元」的那个
        assertEquals(9500L, BudgetDraftParser.extractAmountCents("买了3本书 95 元"))
        assertEquals(1200L, BudgetDraftParser.extractAmountCents("¥12 咖啡"))
        assertNull(BudgetDraftParser.extractAmountCents("今天没花钱"))
    }

    @Test
    fun returnsNullWithoutAmount() {
        assertNull(BudgetDraftParser.parse("今天心情不错", now))
        assertNull(BudgetDraftParser.parse("   ", now))
    }

    @Test
    fun stripsAmountAndFillersFromNote() {
        assertEquals("午饭", BudgetDraftParser.stripAmount("花了 32 元 午饭"))
        assertEquals("打车", BudgetDraftParser.stripAmount("打车 18.5 元"))
    }

    @Test
    fun zeroAmountIsRejected() {
        assertNull(BudgetDraftParser.parse("午饭 0 元", now))
    }

    @Test
    fun noteIsNeverBlank() {
        val d = BudgetDraftParser.parse("120", now)
        assertNotNull(d)
        assertTrue(d!!.note.isNotBlank())
    }
}
