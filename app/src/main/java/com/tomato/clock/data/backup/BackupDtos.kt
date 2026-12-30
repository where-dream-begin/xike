package com.tomato.clock.data.backup

import kotlinx.serialization.Serializable

@Serializable
data class BackupTodoDto(
    val id: Long, val title: String, val subject: String, val detail: String,
    val priority: Int, val estimatedMinutes: Int, val startTime: Long?,
    val status: Int, val aiGenerated: Boolean, val sortWeight: Double,
    val createdAt: Long, val updatedAt: Long, val completedAt: Long?,
    val deadlineAt: Long? = null, val startReminder: Boolean = true,
    // 0.4.18 补齐目标归属 / 子任务父子关系 / 进度；旧备份缺失时按顶层无进度恢复
    val goalId: Long? = null, val parentId: Long? = null, val progressPercent: Int = 0,
    // 0.4.15 番茄循环；旧备份没有这些字段时按普通待办（null/0）恢复
    val cycleGroupId: Long? = null, val cycleIndex: Int = 0,
    val cycleTotal: Int = 0, val cycleBreakMinutes: Int = 0
)

@Serializable
data class BackupPomodoroSessionDto(
    val id: Long, val todoId: Long?, val startedAt: Long, val endedAt: Long?,
    val plannedMinutes: Int, val completed: Boolean
)

@Serializable
data class BackupSleepLogDto(
    val id: Long, val sleepAt: Long, val wakeAt: Long?, val quality: Int
)

@Serializable
data class BackupNotePhotoDto(
    val id: Long, val todoId: Long?, val subject: String, val photoPath: String,
    val takenAt: Long, val aiAnalysis: String?
)

@Serializable
data class BackupReviewCardDto(
    val id: Long, val todoId: Long?, val subject: String, val front: String, val back: String,
    val stability: Double, val difficulty: Double, val intervalDays: Int, val dueAt: Long,
    val lastReviewAt: Long, val reviewCount: Int, val lapses: Int, val phase: Int, val createdAt: Long
)

@Serializable
data class BackupReviewLogDto(
    val id: Long, val cardId: Long, val rating: Int, val reviewedAt: Long, val elapsedDays: Int
)

@Serializable
data class BackupBudgetEntryDto(
    val id: Long, val amountCents: Long, val isExpense: Boolean,
    val category: String, val note: String, val spentAt: Long
)

@Serializable
data class BackupBudgetPlanDto(
    val id: Long, val month: String, val monthlyLimitCents: Long, val createdAt: Long
)

@Serializable
data class BackupStudyReportDto(
    val id: Long, val date: String, val subjectSummaries: String, val overallSummary: String,
    val score: Int, val classification: String, val aiGenerated: Boolean, val generatedAt: Long
)

@Serializable
data class BackupWhitelistAppDto(
    val packageName: String, val label: String, val taskTypeHint: String,
    val autoAdded: Boolean, val addedAt: Long
)

/** settings 白名单：恒 10 个 key（000 §4.5 v1.5），ai_api_key_cipher 永不出现 */
@Serializable
data class BackupSettingsDto(
    val pomodoro_focus_minutes: Int = 25,
    val pomodoro_break_minutes: Int = 5,
    val daily_summary_time: String = "21:30",
    val daily_summary_fallback_time: String = "07:00",
    val daily_summary_auto: Boolean = true,
    val reminder_enabled: Boolean = true,
    val focus_confirm_seconds: Int = 3,
    val focus_capsule_enabled: Boolean = true,
    val todo_sort_mode: Int = 0,
    val budget_alert_date: String = ""
)

@Serializable
data class BackupGoalDto(
    val id: Long, val title: String, val description: String, val deadlineAt: Long?,
    val priority: Int, val status: Int, val createdAt: Long, val updatedAt: Long
)

@Serializable
data class BackupChatMessageDto(
    val id: Long, val scopeType: Int, val scopeId: Long, val role: Int, val content: String,
    val compressed: Boolean, val createdAt: Long,
    val reasoning: String = "", val completionTokens: Int = 0, val reasoningTokens: Int = 0,
    val toolTrace: String = "", val replayKind: String = "", val replayPayload: String = ""
)

@Serializable
data class BackupChatSummaryDto(val scopeKey: String, val stateJson: String, val updatedAt: Long)

@Serializable
data class BackupUserStateDto(val stateJson: String, val updatedAt: Long)

@Serializable
data class BackupWorkspaceDocDto(
    val id: Long, val kind: String, val todoId: Long? = null, val goalId: Long? = null,
    val subject: String = "", val title: String, val content: String, val tags: String = "",
    val sourceName: String = "", val createdAt: Long, val updatedAt: Long,
    val refDocId: Long = 0
)

@Serializable
data class BackupGoalPlanDto(
    val goalId: Long, val currentScore: Int, val targetScore: Int, val summary: String,
    val gapsCsv: String, val strengthsCsv: String, val totalMinutes: Int, val dailyMinutes: Int,
    val deadlineAt: Long?, val planJson: String, val planVersion: Int = 1, val updatedAt: Long
)

@Serializable
data class BackupKnowledgePointDto(
    val id: Long, val goalId: Long, val name: String, val subject: String = "",
    val estimatedMinutes: Int, val masteryScore: Int = 40, val source: String = "",
    val note: String = "", val lastReviewedAt: Long = 0, val prerequisiteIds: String = "",
    val createdAt: Long, val updatedAt: Long
)

@Serializable
data class BackupTodoKnowledgeDto(val todoId: Long, val knowledgePointId: Long)

@Serializable
data class BackupReplanLogDto(
    val id: Long, val goalId: Long, val at: Long, val reason: String,
    val beforeCount: Int, val afterCount: Int, val movedCount: Int,
    val minutesBefore: Int, val minutesAfter: Int
)

@Serializable
data class BackupAiMemoryDto(
    val id: Long, val scopeType: Int, val scopeId: Long, val key: String, val content: String,
    val createdAt: Long, val updatedAt: Long
)

@Serializable
data class BackupSubjectDto(val name: String, val createdAt: Long, val updatedAt: Long)

@Serializable
data class BackupFileDto(
    val schemaVersion: Int = 1,
    val exportedAt: Long,
    val todos: List<BackupTodoDto> = emptyList(),
    val pomodoroSessions: List<BackupPomodoroSessionDto> = emptyList(),
    val sleepLogs: List<BackupSleepLogDto> = emptyList(),
    val notePhotos: List<BackupNotePhotoDto> = emptyList(),
    val reviewCards: List<BackupReviewCardDto> = emptyList(),
    val reviewLogs: List<BackupReviewLogDto> = emptyList(),
    val budgetEntries: List<BackupBudgetEntryDto> = emptyList(),
    val budgetPlans: List<BackupBudgetPlanDto> = emptyList(),
    val studyReports: List<BackupStudyReportDto> = emptyList(),
    val whitelistApps: List<BackupWhitelistAppDto> = emptyList(),
    // 0.4.18：补齐目标 / 聊天记忆 / 学科空间 / 规划 / 知识点 / 长期记忆 / 学科；旧备份缺失时为空
    val goals: List<BackupGoalDto> = emptyList(),
    val chatMessages: List<BackupChatMessageDto> = emptyList(),
    val chatSummaries: List<BackupChatSummaryDto> = emptyList(),
    val userState: BackupUserStateDto? = null,
    val workspaceDocs: List<BackupWorkspaceDocDto> = emptyList(),
    val goalPlans: List<BackupGoalPlanDto> = emptyList(),
    val knowledgePoints: List<BackupKnowledgePointDto> = emptyList(),
    val todoKnowledge: List<BackupTodoKnowledgeDto> = emptyList(),
    val replanLogs: List<BackupReplanLogDto> = emptyList(),
    val aiMemories: List<BackupAiMemoryDto> = emptyList(),
    val subjects: List<BackupSubjectDto> = emptyList(),
    val settings: BackupSettingsDto = BackupSettingsDto()
)
