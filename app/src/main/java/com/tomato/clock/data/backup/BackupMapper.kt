package com.tomato.clock.data.backup

import com.tomato.clock.data.db.*

object BackupMapper {
    fun toEntity(dto: BackupTodoDto) = TodoEntity(
        id = dto.id, title = dto.title, subject = dto.subject, detail = dto.detail,
        priority = dto.priority, estimatedMinutes = dto.estimatedMinutes, startTime = dto.startTime,
        status = dto.status, aiGenerated = dto.aiGenerated, sortWeight = dto.sortWeight,
        createdAt = dto.createdAt, updatedAt = dto.updatedAt, completedAt = dto.completedAt,
        deadlineAt = dto.deadlineAt, startReminder = dto.startReminder,
        goalId = dto.goalId, parentId = dto.parentId, progressPercent = dto.progressPercent,
        cycleGroupId = dto.cycleGroupId, cycleIndex = dto.cycleIndex,
        cycleTotal = dto.cycleTotal, cycleBreakMinutes = dto.cycleBreakMinutes
    )
    fun toDto(e: TodoEntity) = BackupTodoDto(e.id, e.title, e.subject, e.detail, e.priority,
        e.estimatedMinutes, e.startTime, e.status, e.aiGenerated, e.sortWeight,
        e.createdAt, e.updatedAt, e.completedAt, e.deadlineAt, e.startReminder,
        goalId = e.goalId, parentId = e.parentId, progressPercent = e.progressPercent,
        cycleGroupId = e.cycleGroupId, cycleIndex = e.cycleIndex,
        cycleTotal = e.cycleTotal, cycleBreakMinutes = e.cycleBreakMinutes)

    fun toEntity(dto: BackupPomodoroSessionDto) = PomodoroSessionEntity(
        dto.id, dto.todoId, dto.startedAt, dto.endedAt, dto.plannedMinutes, dto.completed)
    fun toDto(e: PomodoroSessionEntity) = BackupPomodoroSessionDto(
        e.id, e.todoId, e.startedAt, e.endedAt, e.plannedMinutes, e.completed)

    fun toEntity(dto: BackupSleepLogDto) = SleepLogEntity(dto.id, dto.sleepAt, dto.wakeAt, dto.quality)
    fun toDto(e: SleepLogEntity) = BackupSleepLogDto(e.id, e.sleepAt, e.wakeAt, e.quality)

    fun toEntity(dto: BackupNotePhotoDto) = NotePhotoEntity(
        dto.id, dto.todoId, dto.subject, dto.photoPath, dto.takenAt, dto.aiAnalysis)
    fun toDto(e: NotePhotoEntity) = BackupNotePhotoDto(
        e.id, e.todoId, e.subject, e.photoPath, e.takenAt, e.aiAnalysis)

    fun toEntity(dto: BackupReviewCardDto) = ReviewCardEntity(
        dto.id, dto.todoId, dto.subject, dto.front, dto.back, dto.stability, dto.difficulty,
        dto.intervalDays, dto.dueAt, dto.lastReviewAt, dto.reviewCount, dto.lapses, dto.phase, dto.createdAt)
    fun toDto(e: ReviewCardEntity) = BackupReviewCardDto(
        e.id, e.todoId, e.subject, e.front, e.back, e.stability, e.difficulty, e.intervalDays,
        e.dueAt, e.lastReviewAt, e.reviewCount, e.lapses, e.phase, e.createdAt)

    fun toEntity(dto: BackupReviewLogDto) = ReviewLogEntity(dto.id, dto.cardId, dto.rating, dto.reviewedAt, dto.elapsedDays)
    fun toDto(e: ReviewLogEntity) = BackupReviewLogDto(e.id, e.cardId, e.rating, e.reviewedAt, e.elapsedDays)

    fun toEntity(dto: BackupBudgetEntryDto) = BudgetEntryEntity(
        dto.id, dto.amountCents, dto.isExpense, dto.category, dto.note, dto.spentAt)
    fun toDto(e: BudgetEntryEntity) = BackupBudgetEntryDto(
        e.id, e.amountCents, e.isExpense, e.category, e.note, e.spentAt)

    fun toEntity(dto: BackupBudgetPlanDto) = BudgetPlanEntity(dto.id, dto.month, dto.monthlyLimitCents, dto.createdAt)
    fun toDto(e: BudgetPlanEntity) = BackupBudgetPlanDto(e.id, e.month, e.monthlyLimitCents, e.createdAt)

    fun toEntity(dto: BackupStudyReportDto) = StudyReportEntity(
        dto.id, dto.date, dto.subjectSummaries, dto.overallSummary, dto.score,
        dto.classification, dto.aiGenerated, dto.generatedAt)
    fun toDto(e: StudyReportEntity) = BackupStudyReportDto(
        e.id, e.date, e.subjectSummaries, e.overallSummary, e.score, e.classification, e.aiGenerated, e.generatedAt)

    fun toEntity(dto: BackupWhitelistAppDto) = WhitelistAppEntity(
        dto.packageName, dto.label, dto.taskTypeHint, dto.autoAdded, dto.addedAt)
    fun toDto(e: WhitelistAppEntity) = BackupWhitelistAppDto(
        e.packageName, e.label, e.taskTypeHint, e.autoAdded, e.addedAt)

    // —— 0.4.18 新表：目标 / 聊天记忆 / 学科空间 / 规划 / 知识点 / 长期记忆 / 学科 ——

    fun toEntity(dto: BackupGoalDto) = GoalEntity(
        id = dto.id, title = dto.title, description = dto.description, deadlineAt = dto.deadlineAt,
        priority = dto.priority, status = dto.status, createdAt = dto.createdAt, updatedAt = dto.updatedAt
    )
    fun toDto(e: GoalEntity) = BackupGoalDto(
        e.id, e.title, e.description, e.deadlineAt, e.priority, e.status, e.createdAt, e.updatedAt
    )

    fun toEntity(dto: BackupChatMessageDto) = ChatMessageEntity(
        id = dto.id, scopeType = dto.scopeType, scopeId = dto.scopeId, role = dto.role,
        content = dto.content, compressed = dto.compressed, createdAt = dto.createdAt,
        reasoning = dto.reasoning, completionTokens = dto.completionTokens,
        reasoningTokens = dto.reasoningTokens, toolTrace = dto.toolTrace,
        replayKind = dto.replayKind, replayPayload = dto.replayPayload
    )
    fun toDto(e: ChatMessageEntity) = BackupChatMessageDto(
        e.id, e.scopeType, e.scopeId, e.role, e.content, e.compressed, e.createdAt,
        e.reasoning, e.completionTokens, e.reasoningTokens, e.toolTrace, e.replayKind, e.replayPayload
    )

    fun toEntity(dto: BackupChatSummaryDto) = ChatSummaryEntity(dto.scopeKey, dto.stateJson, dto.updatedAt)
    fun toDto(e: ChatSummaryEntity) = BackupChatSummaryDto(e.scopeKey, e.stateJson, e.updatedAt)

    fun toEntity(dto: BackupUserStateDto) = UserStateEntity(id = 1, stateJson = dto.stateJson, updatedAt = dto.updatedAt)
    fun toDto(e: UserStateEntity) = BackupUserStateDto(e.stateJson, e.updatedAt)

    fun toEntity(dto: BackupWorkspaceDocDto) = WorkspaceDocEntity(
        id = dto.id, kind = dto.kind, todoId = dto.todoId, goalId = dto.goalId, subject = dto.subject,
        title = dto.title, content = dto.content, tags = dto.tags, sourceName = dto.sourceName,
        refDocId = dto.refDocId, createdAt = dto.createdAt, updatedAt = dto.updatedAt
    )
    fun toDto(e: WorkspaceDocEntity) = BackupWorkspaceDocDto(
        e.id, e.kind, e.todoId, e.goalId, e.subject, e.title, e.content, e.tags,
        e.sourceName, e.createdAt, e.updatedAt, e.refDocId
    )

    fun toEntity(dto: BackupGoalPlanDto) = GoalPlanEntity(
        goalId = dto.goalId, currentScore = dto.currentScore, targetScore = dto.targetScore,
        summary = dto.summary, gapsCsv = dto.gapsCsv, strengthsCsv = dto.strengthsCsv,
        totalMinutes = dto.totalMinutes, dailyMinutes = dto.dailyMinutes, deadlineAt = dto.deadlineAt,
        planJson = dto.planJson, planVersion = dto.planVersion, updatedAt = dto.updatedAt
    )
    fun toDto(e: GoalPlanEntity) = BackupGoalPlanDto(
        e.goalId, e.currentScore, e.targetScore, e.summary, e.gapsCsv, e.strengthsCsv,
        e.totalMinutes, e.dailyMinutes, e.deadlineAt, e.planJson, e.planVersion, e.updatedAt
    )

    fun toEntity(dto: BackupKnowledgePointDto) = KnowledgePointEntity(
        id = dto.id, goalId = dto.goalId, name = dto.name, subject = dto.subject,
        estimatedMinutes = dto.estimatedMinutes, masteryScore = dto.masteryScore,
        source = dto.source, note = dto.note, lastReviewedAt = dto.lastReviewedAt,
        prerequisiteIds = dto.prerequisiteIds, createdAt = dto.createdAt, updatedAt = dto.updatedAt
    )
    fun toDto(e: KnowledgePointEntity) = BackupKnowledgePointDto(
        e.id, e.goalId, e.name, e.subject, e.estimatedMinutes, e.masteryScore, e.source,
        e.note, e.lastReviewedAt, e.prerequisiteIds, e.createdAt, e.updatedAt
    )

    fun toEntity(dto: BackupTodoKnowledgeDto) = TodoKnowledgeEntity(dto.todoId, dto.knowledgePointId)
    fun toDto(e: TodoKnowledgeEntity) = BackupTodoKnowledgeDto(e.todoId, e.knowledgePointId)

    fun toEntity(dto: BackupReplanLogDto) = ReplanLogEntity(
        id = dto.id, goalId = dto.goalId, at = dto.at, reason = dto.reason,
        beforeCount = dto.beforeCount, afterCount = dto.afterCount, movedCount = dto.movedCount,
        minutesBefore = dto.minutesBefore, minutesAfter = dto.minutesAfter
    )
    fun toDto(e: ReplanLogEntity) = BackupReplanLogDto(
        e.id, e.goalId, e.at, e.reason, e.beforeCount, e.afterCount, e.movedCount,
        e.minutesBefore, e.minutesAfter
    )

    fun toEntity(dto: BackupAiMemoryDto) = AiMemoryEntity(
        id = dto.id, scopeType = dto.scopeType, scopeId = dto.scopeId, key = dto.key,
        content = dto.content, createdAt = dto.createdAt, updatedAt = dto.updatedAt
    )
    fun toDto(e: AiMemoryEntity) = BackupAiMemoryDto(
        e.id, e.scopeType, e.scopeId, e.key, e.content, e.createdAt, e.updatedAt
    )

    fun toEntity(dto: BackupSubjectDto) = SubjectEntity(dto.name, dto.createdAt, dto.updatedAt)
    fun toDto(e: SubjectEntity) = BackupSubjectDto(e.name, e.createdAt, e.updatedAt)
}
