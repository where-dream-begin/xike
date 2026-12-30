package com.tomato.clock.domain.budget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

/** 016 T7：BudgetCalc 纯函数单测（spec §6 用例要求 ≥7） */
class BudgetCalcTest {

    @Test
    fun parseYuanValid() {
        assertEquals(1250L, BudgetCalc.parseYuanToCents("12.5"))
        assertEquals(1250L, BudgetCalc.parseYuanToCents("12.50"))
        assertEquals(1L, BudgetCalc.parseYuanToCents("0.01"))
        assertEquals(10000L, BudgetCalc.parseYuanToCents("100"))
    }

    /** 0.4.68（E-231）回归：toDouble()*100 浮点截断会让这些金额少记 1 分 */
    @Test
    fun parseYuanNoFloatTruncation() {
        assertEquals(435L, BudgetCalc.parseYuanToCents("4.35"))
        assertEquals(205L, BudgetCalc.parseYuanToCents("2.05"))
        assertEquals(29L, BudgetCalc.parseYuanToCents("0.29"))
        assertEquals(886L, BudgetCalc.parseYuanToCents("8.86"))
        assertEquals(168601L, BudgetCalc.parseYuanToCents("1686.01"))
        assertEquals(10L, BudgetCalc.parseYuanToCents("0.1"))
        assertEquals(1L, BudgetCalc.parseYuanToCents("0.01"))
    }

    @Test
    fun parseYuanInvalid() {
        assertNull(BudgetCalc.parseYuanToCents("12.345"))
        assertNull(BudgetCalc.parseYuanToCents("-5"))
        assertNull(BudgetCalc.parseYuanToCents("abc"))
        assertNull(BudgetCalc.parseYuanToCents(""))
        assertNull(BudgetCalc.parseYuanToCents("0"))
    }

    @Test
    fun statusOver() {
        assertEquals(BudgetCalc.BudgetStatus.OVER, BudgetCalc.statusOf(100, 100))
        assertEquals(BudgetCalc.BudgetStatus.OVER, BudgetCalc.statusOf(150, 100))
    }

    @Test
    fun statusNear() {
        assertEquals(BudgetCalc.BudgetStatus.NEAR, BudgetCalc.statusOf(80, 100))
        assertEquals(BudgetCalc.BudgetStatus.OK, BudgetCalc.statusOf(79, 100))
    }

    @Test
    fun statusNoLimit() {
        assertEquals(BudgetCalc.BudgetStatus.OK, BudgetCalc.statusOf(99999, null))
        assertEquals(BudgetCalc.BudgetStatus.OK, BudgetCalc.statusOf(99999, 0L))
    }

    @Test
    fun centsToYuanDisplay() {
        assertEquals("12.50", BudgetCalc.centsToYuanDisplay(1250))
        assertEquals("0.01", BudgetCalc.centsToYuanDisplay(1))
    }

    @Test
    fun monthRangeFirstDay() {
        val cal = Calendar.getInstance()
        cal.set(2026, Calendar.DECEMBER, 26, 15, 30, 45)
        cal.set(Calendar.MILLISECOND, 123)
        val (start, end) = BudgetCalc.monthRange(cal.timeInMillis)
        val s = Calendar.getInstance().apply { timeInMillis = start }
        assertEquals(2026, s.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, s.get(Calendar.MONTH))
        assertEquals(1, s.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, s.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, s.get(Calendar.MINUTE))
        assertEquals(0, s.get(Calendar.SECOND))
        assertEquals(0, s.get(Calendar.MILLISECOND))
        assertEquals(31L * 86_400_000L, end - start)
    }
}
