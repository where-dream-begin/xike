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
