package com.tomato.clock.domain.analyze

import com.tomato.clock.service.reminder.SummaryAlarmReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** 014 T8：SummaryMerger 幂等合并 + nextTriggerAt 双触发排程（spec §6 ≥6 用例） */
class SummaryMergerTest {

    private fun item(subject: String, focus: Int = 0, text: String = "t") = SubjectSummary(
        subject = subject, todoCompleted = 1, focusMinutes = focus,
        cardsReviewed = 0, photosTaken = 0, text = text
    )

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(year, month, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun mergeOverridesSameSubject() {
        val old = SummaryMerger.mergeSubjectSummaries("[]", listOf(item("英语", 10), item("数学", 20)))
        val merged = SummaryMerger.mergeSubjectSummaries(old, listOf(item("英语", 30)))
        val parsed = SummaryMerger.parseOld(merged)
        assertEquals(2, parsed.size)
        assertEquals(30, parsed.first { it.subject == "英语" }.focusMinutes)
        assertEquals(20, parsed.first { it.subject == "数学" }.focusMinutes)
    }

    @Test
    fun mergeAppendsNewSubject() {
        val old = SummaryMerger.mergeSubjectSummaries("[]", listOf(item("英语")))
        val merged = SummaryMerger.mergeSubjectSummaries(old, listOf(item("数学"), item("英语", 99)))
        val parsed = SummaryMerger.parseOld(merged)
        assertEquals(2, parsed.size)
        assertEquals(listOf("数学", "英语"), parsed.map { it.subject })
        assertEquals(99, parsed.first { it.subject == "英语" }.focusMinutes)
    }

    @Test
    fun parseOldMalformedReturnsEmpty() {
        assertTrue(SummaryMerger.parseOld("").isEmpty())
        assertTrue(SummaryMerger.parseOld("{not json").isEmpty())
        assertTrue(SummaryMerger.parseOld("[{\"foo\":1}").isEmpty())
        assertTrue(SummaryMerger.parseOld("[{\"foo\":1}]").isEmpty())
    }

    @Test
    fun mergeSortsBySubject() {
        val merged = SummaryMerger.mergeSubjectSummaries(
            "[]", listOf(item("政治"), item("数学"), item("英语"))
        )
        assertEquals(
            listOf("政治", "数学", "英语"),
            SummaryMerger.parseOld(merged).map { it.subject }
        )
    }

    @Test
    fun nextTriggerAtTodayFuture() {
        val morning = at(2026, Calendar.JUNE, 15, 10, 0)
        val main = SummaryAlarmReceiver.nextTriggerAt("21:30", morning)
        val cal = Calendar.getInstance().apply { timeInMillis = main }
        assertEquals(21, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(Calendar.MINUTE))
        assertEquals(15, cal.get(Calendar.DAY_OF_MONTH))
        // 今天 22:00 已过 21:30 → 明天
        val night = at(2026, Calendar.JUNE, 15, 22, 0)
        val next = SummaryAlarmReceiver.nextTriggerAt("21:30", night)
        val cal2 = Calendar.getInstance().apply { timeInMillis = next }
        assertEquals(16, cal2.get(Calendar.DAY_OF_MONTH))
        assertEquals(21, cal2.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun nextTriggerAtFallbackNextDay() {
        val morning = at(2026, Calendar.JUNE, 15, 8, 0)
        val fallback = SummaryAlarmReceiver.nextTriggerAt("07:00", morning)
        val cal = Calendar.getInstance().apply { timeInMillis = fallback }
        assertEquals(16, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }

    @Test
    fun nextTriggerAtInvalidFallsBackToDefault() {
        val morning = at(2026, Calendar.JUNE, 15, 10, 0)
        val t = SummaryAlarmReceiver.nextTriggerAt("bad", morning)
        val cal = Calendar.getInstance().apply { timeInMillis = t }
        assertEquals(21, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(Calendar.MINUTE))
        assertEquals(15, cal.get(Calendar.DAY_OF_MONTH))
    }
}
