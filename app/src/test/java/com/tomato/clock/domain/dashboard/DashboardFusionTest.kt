package com.tomato.clock.domain.dashboard

import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.StudyReportEntity
import com.tomato.clock.data.db.TodoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 融合升级：今日专注时间轴 + 看板内嵌报告摘要 的聚合口径。 */
class DashboardFusionTest {

    private val todayStart = 1_700_000_000_000L
    private val day = 86_400_000L

    private fun todo(id: Long, title: String, subject: String) = TodoEntity(
        id = id, title = title, subject = subject, detail = "", priority = 2,
        estimatedMinutes = 25, startTime = null, status = 0, aiGenerated = false,
        sortWeight = 0.0, createdAt = todayStart, updatedAt = todayStart, completedAt = null
    )

    private fun session(id: Long, todoId: Long?, start: Long, end: Long?, completed: Boolean) =
        PomodoroSessionEntity(id = id, todoId = todoId, startedAt = start, endedAt = end, plannedMinutes = 25, completed = completed)

    private fun report(date: String, score: Int, cls: String, summary: String, generatedAt: Long) = StudyReportEntity(
        date = date, subjectSummaries = "[]", overallSummary = summary,
        score = score, classification = cls, aiGenerated = true, generatedAt = generatedAt
    )

    @Test
    fun todayTimeline_onlyToday_sortedWithTodoMetadata() {
        val todos = listOf(todo(7, "背单词", "英语"), todo(8, "刷题", "数学"))
        val sessions = listOf(
            session(1, 7, todayStart + 2 * 3_600_000, todayStart + 2 * 3_600_000 + 25 * 60_000, completed = true),
            session(2, 8, todayStart + 3_600_000, todayStart + 3_600_000 + 10 * 60_000, completed = false),
            session(3, null, todayStart - day, todayStart - day + 25 * 60_000, completed = true),
            session(4, null, todayStart + 5 * 3_600_000, null, completed = false)
        )
        val timeline = DashboardAggregator.todayTimeline(sessions, todos, todayStart)
        assertEquals(3, timeline.size)
        // 按 startAt 升序
        assertEquals(listOf(2L, 1L, 4L), timeline.map { it.id })
        assertEquals("刷题", timeline[0].label)
        assertEquals("数学", timeline[0].subject)
        assertEquals(10, timeline[0].minutes)
        assertFalse(timeline[0].completed)
        assertEquals("背单词", timeline[1].label)
        assertEquals("英语", timeline[1].subject)
        assertEquals(25, timeline[1].minutes)
        assertTrue(timeline[1].completed)
        // 无待办的会话归「自由专注」；进行中 endAt=startAt → 0 分钟
        assertEquals("自由专注", timeline[2].label)
        assertEquals(0, timeline[2].minutes)
    }

    @Test
    fun todayTimeline_boundaryRespectsDayStart() {
        val sessions = listOf(
            session(1, null, todayStart - 1, todayStart + 10 * 60_000, completed = true),
            session(2, null, todayStart, todayStart + 5 * 60_000, completed = true)
        )
        val timeline = DashboardAggregator.todayTimeline(sessions, emptyList(), todayStart)
        assertEquals(1, timeline.size)
        assertEquals(2L, timeline[0].id)
        assertEquals(5, timeline[0].minutes)
    }

    @Test
    fun todayTimeline_ongoingSessionUpdatesLiveWithNow() {
        val start = todayStart + 5 * 3_600_000
        val sessions = listOf(session(9, null, start, null, completed = false))
        val atStart = DashboardAggregator.todayTimeline(sessions, emptyList(), todayStart, now = start)
        assertTrue(atStart.single().ongoing)
        assertEquals(0, atStart.single().minutes)

        val liveNow = start + 12 * 60_000 + 30_000
        val live = DashboardAggregator.todayTimeline(sessions, emptyList(), todayStart, now = liveNow)
        assertTrue(live.single().ongoing)
        assertEquals(12, live.single().minutes)
        assertEquals(liveNow, live.single().endAt)
    }

    @Test
    fun reportBriefs_sortedByDateDesc_andKeepsLatestThreeInView() {
        val list = listOf(
            report("2026-12-24", 70, "平稳", "旧报告", 3),
            report("2026-12-26", 88, "稳定推进", "今日总结：状态不错", 9),
            report("2026-12-25", 80, "稳定推进", "昨日总结", 5)
        )
        val briefs = DashboardAggregator.reportBriefs(list)
        assertEquals(listOf("2026-12-26", "2026-12-25", "2026-12-24"), briefs.map { it.date })
        assertEquals(88, briefs[0].score)
        assertEquals("稳定推进", briefs[0].classification)
        assertEquals("今日总结：状态不错", briefs[0].summary)
        assertEquals("今日总结：状态不错", briefs.take(3)[0].summary)
    }

    @Test
    fun reportBriefs_emptyReturnsEmpty() {
        assertTrue(DashboardAggregator.reportBriefs(emptyList()).isEmpty())
    }
}
