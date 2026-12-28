package com.tomato.clock.data.backup

import com.tomato.clock.data.db.*
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 018 T7：DTO↔Entity 全字段往返（spec §6 用例 ≥6） */
class BackupMapperTest {

    @Test
    fun todoRoundTrip() {
        val full = TodoEntity(7, "t", "s", "d", 1, 45, 123456789L, 2, true, 1.5, 111L, 222L, 333L)
        assertEquals(full, BackupMapper.toEntity(BackupMapper.toDto(full)))
        val nulls = TodoEntity(8, "t2", "", "", 3, 30, null, 0, false, 0.0, 1L, 2L, null)
        assertEquals(nulls, BackupMapper.toEntity(BackupMapper.toDto(nulls)))
    }

    @Test
    fun cardRoundTrip() {
        val e = ReviewCardEntity(
            3, 9L, "英语", "Q", "A", 12.5, 6.25, 90, 1000L, 900L, 4, 2, 2, 500L
        )
        assertEquals(e, BackupMapper.toEntity(BackupMapper.toDto(e)))
    }

    @Test
    fun reportRoundTrip() {
        val e = StudyReportEntity(5, "2026-12-26", "[{}]", "总结", 88, "高效专注", true, 123L)
        assertEquals(e, BackupMapper.toEntity(BackupMapper.toDto(e)))
    }

    @Test
    fun whitelistRoundTrip() {
        val e = WhitelistAppEntity("com.x.y", "应用", "背单词", true, 999L)
        assertEquals(e, BackupMapper.toEntity(BackupMapper.toDto(e)))
    }

    @Test
    fun settingsDefaultsMatch000() {
        val s = BackupSettingsDto()
        assertEquals(25, s.pomodoro_focus_minutes)
        assertEquals(5, s.pomodoro_break_minutes)
        assertEquals("21:30", s.daily_summary_time)
        assertEquals("07:00", s.daily_summary_fallback_time)
        assertEquals(true, s.daily_summary_auto)
        assertEquals(true, s.reminder_enabled)
        assertEquals(3, s.focus_confirm_seconds)
        assertEquals(true, s.focus_capsule_enabled)
        assertEquals(0, s.todo_sort_mode)
        assertEquals("", s.budget_alert_date)
    }

    @Test
    fun dtoHasNoKeyField() {
        val text = Json { ignoreUnknownKeys = true }
            .encodeToString(BackupFileDto.serializer(), BackupFileDto(exportedAt = 1L))
        assertFalse(text.contains("api_key"))
        assertFalse(text.contains("apiKey"))
        assertFalse(text.contains("cipher"))
    }

    @Test
    fun todoKeepsGoalParentAndProgress() {
        val e = TodoEntity(
            7, "t", "数学", "d", 1, 45, 123456789L, 0, true, 1.5, 111L, 222L, null,
            goalId = 9L, parentId = 3L, progressPercent = 65
        )
        val restored = BackupMapper.toEntity(BackupMapper.toDto(e))
        assertEquals(e.goalId, restored.goalId)
        assertEquals(e.parentId, restored.parentId)
        assertEquals(e.progressPercent, restored.progressPercent)
        assertEquals(e, restored)
    }

    @Test
    fun newEntitiesRoundTrip() {
        val goal = GoalEntity(
            id = 1, title = "期末", description = "d", deadlineAt = 1000L,
            priority = 2, status = 0, createdAt = 10L, updatedAt = 20L
        )
        assertEquals(goal, BackupMapper.toEntity(BackupMapper.toDto(goal)))
        val msg = ChatMessageEntity(
            id = 2, scopeType = 0, scopeId = 0L, role = 1, content = "hi",
            compressed = false, createdAt = 10L, reasoning = "r", completionTokens = 3,
            reasoningTokens = 2, toolTrace = "[]", replayKind = "lecture", replayPayload = "{}"
        )
        assertEquals(msg, BackupMapper.toEntity(BackupMapper.toDto(msg)))
        val summary = ChatSummaryEntity(scopeKey = "0:0", stateJson = "{}", updatedAt = 5L)
        assertEquals(summary, BackupMapper.toEntity(BackupMapper.toDto(summary)))
        val userState = UserStateEntity(id = 1, stateJson = "{}", updatedAt = 5L)
        assertEquals(userState, BackupMapper.toEntity(BackupMapper.toDto(userState)))
        val doc = WorkspaceDocEntity(
            id = 3, kind = "note", todoId = 1L, goalId = 2L, subject = "数学", title = "错题",
            content = "正文", tags = "t", sourceName = "a.md", createdAt = 1L, updatedAt = 2L
        )
        assertEquals(doc, BackupMapper.toEntity(BackupMapper.toDto(doc)))
        val plan = GoalPlanEntity(
            goalId = 1L, currentScore = 60, targetScore = 90, summary = "s",
            gapsCsv = "g", strengthsCsv = "st", totalMinutes = 600, dailyMinutes = 60,
            deadlineAt = 999L, planJson = "[]", planVersion = 2, updatedAt = 3L
        )
        assertEquals(plan, BackupMapper.toEntity(BackupMapper.toDto(plan)))
        val kp = KnowledgePointEntity(
            id = 4, goalId = 1L, name = "函数", subject = "数学", estimatedMinutes = 30,
            masteryScore = 55, source = "ai", note = "n", lastReviewedAt = 12L,
            prerequisiteIds = "1,2", createdAt = 1L, updatedAt = 2L
        )
        assertEquals(kp, BackupMapper.toEntity(BackupMapper.toDto(kp)))
        val link = TodoKnowledgeEntity(todoId = 5L, knowledgePointId = 4L)
        assertEquals(link, BackupMapper.toEntity(BackupMapper.toDto(link)))
        val replan = ReplanLogEntity(
            id = 6, goalId = 1L, at = 100L, reason = "r",
            beforeCount = 3, afterCount = 4, movedCount = 2, minutesBefore = 30, minutesAfter = 45
        )
        assertEquals(replan, BackupMapper.toEntity(BackupMapper.toDto(replan)))
        val mem = AiMemoryEntity(
            id = 7, scopeType = 0, scopeId = 0L, key = "k", content = "v",
            createdAt = 1L, updatedAt = 2L
        )
        assertEquals(mem, BackupMapper.toEntity(BackupMapper.toDto(mem)))
        val subject = SubjectEntity(name = "数学", createdAt = 1L, updatedAt = 2L)
        assertEquals(subject, BackupMapper.toEntity(BackupMapper.toDto(subject)))
    }

    @Test
    fun oldBackupWithoutNewFieldsStillDecodes() {
        val json = Json { ignoreUnknownKeys = true }
        val decoded = json.decodeFromString(BackupFileDto.serializer(), """{"exportedAt":123}""")
        assertEquals(123L, decoded.exportedAt)
        assertEquals(0, decoded.goals.size)
        assertEquals(0, decoded.chatMessages.size)
        assertEquals(0, decoded.workspaceDocs.size)
        assertEquals(0, decoded.knowledgePoints.size)
        assertEquals(0, decoded.subjects.size)
        assertEquals(null, decoded.userState)
    }

    @Test
    fun remainingEntitiesRoundTrip() {
        val session = PomodoroSessionEntity(1, 2L, 100L, 200L, 25, true)
        assertEquals(session, BackupMapper.toEntity(BackupMapper.toDto(session)))
        val sleep = SleepLogEntity(2, 100L, null, 3)
        assertEquals(sleep, BackupMapper.toEntity(BackupMapper.toDto(sleep)))
        val photo = NotePhotoEntity(3, 4L, "数学", "photos/3.jpg", 100L, null)
        assertEquals(photo, BackupMapper.toEntity(BackupMapper.toDto(photo)))
        val log = ReviewLogEntity(4, 5L, 3, 100L, 7)
        assertEquals(log, BackupMapper.toEntity(BackupMapper.toDto(log)))
        val entry = BudgetEntryEntity(5, 1250L, true, "餐饮", "午饭", 100L)
        assertEquals(entry, BackupMapper.toEntity(BackupMapper.toDto(entry)))
        val plan = BudgetPlanEntity(6, "2026-12", 100000L, 100L)
        assertEquals(plan, BackupMapper.toEntity(BackupMapper.toDto(plan)))
    }
}
