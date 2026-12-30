package com.tomato.clock.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TodoEntity::class,
        PomodoroSessionEntity::class,
        SleepLogEntity::class,
        NotePhotoEntity::class,
        ReviewCardEntity::class,
        ReviewLogEntity::class,
        BudgetEntryEntity::class,
        BudgetPlanEntity::class,
        StudyReportEntity::class,
        WhitelistAppEntity::class,
        // —— M12 / 020（000 §4.2 v1.6）——
        GoalEntity::class,
        ChatMessageEntity::class,
        ChatSummaryEntity::class,
        UserStateEntity::class,
        CmdAuditEntity::class,
        // —— 融合升级：待办 todospace / subjectspace / 全局知识库 ——
        WorkspaceDocEntity::class,
        // —— 2026-12-27：目标能力评估与每日计划 ——
        GoalPlanEntity::class,
        // —— 2026-12-27：知识点独立实体 + 待办关联 + 重排日志 ——
        KnowledgePointEntity::class,
        TodoKnowledgeEntity::class,
        ReplanLogEntity::class,
        // —— 2026-12-27 v9：检索缓存 + AI 用量 ——
        SearchCacheEntity::class,
        AiUsageEntity::class,
        // —— 2026-12-27 0.2.11：AI 长期记忆 ——
        AiMemoryEntity::class,
        // —— 0.4.9：可编辑的空学科 / 文件拖放归类 ——
        SubjectEntity::class
    ],
    version = 16,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun todoDao(): TodoDao
    abstract fun pomodoroDao(): PomodoroDao
    abstract fun sleepDao(): SleepDao
    abstract fun notePhotoDao(): NotePhotoDao
    abstract fun reviewCardDao(): ReviewCardDao
    abstract fun reviewLogDao(): ReviewLogDao
    abstract fun budgetDao(): BudgetDao
    abstract fun studyReportDao(): StudyReportDao
    abstract fun whitelistDao(): WhitelistDao
    abstract fun goalDao(): GoalDao
    abstract fun chatDao(): ChatDao
    abstract fun chatSummaryDao(): ChatSummaryDao
    abstract fun userStateDao(): UserStateDao
    abstract fun cmdAuditDao(): CmdAuditDao
    abstract fun workspaceDao(): WorkspaceDao
    abstract fun goalPlanDao(): GoalPlanDao
    abstract fun knowledgeDao(): KnowledgeDao
    abstract fun replanLogDao(): ReplanLogDao
    abstract fun searchCacheDao(): SearchCacheDao
    abstract fun aiUsageDao(): AiUsageDao
    abstract fun aiMemoryDao(): AiMemoryDao
    abstract fun subjectDao(): SubjectDao

    companion object {
        /** v1→v2：020 目标集（000 §4.2 v1.6）——新建 5 表 + todos 追加 3 列 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `deadlineAt` INTEGER, `priority` INTEGER NOT NULL, `status` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `scopeType` INTEGER NOT NULL, `scopeId` INTEGER NOT NULL, `role` INTEGER NOT NULL, `content` TEXT NOT NULL, `compressed` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_messages_scopeType_scopeId` ON `chat_messages` (`scopeType`, `scopeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_messages_createdAt` ON `chat_messages` (`createdAt`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `chat_summaries` (`scopeKey` TEXT NOT NULL, `stateJson` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`scopeKey`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `user_state` (`id` INTEGER NOT NULL, `stateJson` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `cmd_audit` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `command` TEXT NOT NULL, `riskLevel` INTEGER NOT NULL, `executed` INTEGER NOT NULL, `success` INTEGER, `durationMs` INTEGER, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cmd_audit_createdAt` ON `cmd_audit` (`createdAt`)")
                db.execSQL("ALTER TABLE todos ADD COLUMN goalId INTEGER")
                db.execSQL("ALTER TABLE todos ADD COLUMN parentId INTEGER")
                db.execSQL("ALTER TABLE todos ADD COLUMN progressPercent INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v2→v3：AI 流式思维链落库（chat_messages 追加 reasoning；旧消息取默认空串） */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN reasoning TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v3→v4：消息级 token 消耗统计（completion / reasoning 两列，旧消息取 0） */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN completionTokens INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN reasoningTokens INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v4→v5：融合升级——新增 workspace_docs（todospace / subjectspace / 全局完成总结知识库） */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `workspace_docs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, `todoId` INTEGER, `goalId` INTEGER, `subject` TEXT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `tags` TEXT NOT NULL, `sourceName` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_docs_todoId` ON `workspace_docs` (`todoId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_docs_subject` ON `workspace_docs` (`subject`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_docs_kind` ON `workspace_docs` (`kind`)")
            }
        }

        /** v5→v6：目标能力评估与每日计划（2026-12-27）——新增 goal_plans 表 */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `goal_plans` (`goalId` INTEGER NOT NULL, `currentScore` INTEGER NOT NULL, `targetScore` INTEGER NOT NULL, `summary` TEXT NOT NULL, `gapsCsv` TEXT NOT NULL, `strengthsCsv` TEXT NOT NULL, `totalMinutes` INTEGER NOT NULL, `dailyMinutes` INTEGER NOT NULL, `deadlineAt` INTEGER, `planJson` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`goalId`))"
                )
            }
        }

        /** v6→v7：知识点独立实体 + 待办关联 + 重排日志；goal_plans 追加 planVersion */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `knowledge_points` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `name` TEXT NOT NULL, `subject` TEXT NOT NULL, `estimatedMinutes` INTEGER NOT NULL, `masteryScore` INTEGER NOT NULL, `source` TEXT NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_points_goalId` ON `knowledge_points` (`goalId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_knowledge_points_name` ON `knowledge_points` (`name`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `todo_knowledge` (`todoId` INTEGER NOT NULL, `knowledgePointId` INTEGER NOT NULL, PRIMARY KEY(`todoId`, `knowledgePointId`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_todo_knowledge_knowledgePointId` ON `todo_knowledge` (`knowledgePointId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `replan_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `at` INTEGER NOT NULL, `reason` TEXT NOT NULL, `beforeCount` INTEGER NOT NULL, `afterCount` INTEGER NOT NULL, `movedCount` INTEGER NOT NULL, `minutesBefore` INTEGER NOT NULL, `minutesAfter` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_replan_logs_goalId` ON `replan_logs` (`goalId`)")
                db.execSQL("ALTER TABLE goal_plans ADD COLUMN planVersion INTEGER NOT NULL DEFAULT 1")
            }
        }

        /** v7→v8：知识点追加 lastReviewedAt，用于掌握度的遗忘曲线时间衰减 */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE knowledge_points ADD COLUMN lastReviewedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v8→v9：知识点前置依赖 + 检索缓存 + AI 用量 */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE knowledge_points ADD COLUMN prerequisiteIds TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `search_cache` (`queryKey` TEXT NOT NULL, `payload` TEXT NOT NULL, `provider` TEXT NOT NULL, `hitsCount` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`queryKey`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_usage` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `model` TEXT NOT NULL, `promptTokens` INTEGER NOT NULL, `completionTokens` INTEGER NOT NULL, `ok` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_usage_at` ON `ai_usage` (`at`)")
            }
        }

        /** v9→v10：AI 长期记忆（偏好/复盘结论，按 scope 隔离，关键词检索） */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_memories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `scopeType` INTEGER NOT NULL, `scopeId` INTEGER NOT NULL, `key` TEXT NOT NULL, `content` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_memories_scopeType_scopeId` ON `ai_memories` (`scopeType`, `scopeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_memories_key` ON `ai_memories` (`key`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_memories_updatedAt` ON `ai_memories` (`updatedAt`)")
            }
        }

        /** v10→v11：Dsh 式单气泡 Agent 轨迹——assistant 消息追加 toolTrace（已调用工具名/结果 JSON） */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN toolTrace TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v11→v12（0.4.6）：目标习惯学习时段 → 当天待办 21:00 截止提醒 / 开始提醒开关 */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todos ADD COLUMN deadlineAt INTEGER")
                db.execSQL("ALTER TABLE todos ADD COLUMN startReminder INTEGER NOT NULL DEFAULT 1")
            }
        }

        /** v12→v13（0.4.7）：讲题/播客结果消息的「再听一次」动作与快照（原稿 JSON） */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN replayKind TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN replayPayload TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v13→v14（0.4.9）：可选/可重命名的学科，回填已有文档、待办、笔记、复习卡中的学科名。 */
        /** v14→v15（0.4.15）：番茄循环拆解。旧待办默认 cycleGroupId=null / 0，不是循环任务。 */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todos ADD COLUMN cycleGroupId INTEGER")
                db.execSQL("ALTER TABLE todos ADD COLUMN cycleIndex INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE todos ADD COLUMN cycleTotal INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE todos ADD COLUMN cycleBreakMinutes INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v15→v16（0.4.70）：跨待办引用副本记住源文档 id，源文档编辑后可同步副本 */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workspace_docs ADD COLUMN refDocId INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `subjects` (`name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`name`))")
                listOf("workspace_docs", "todos", "note_photos", "review_cards").forEach { table ->
                    db.execSQL(
                        "INSERT OR IGNORE INTO subjects(name, createdAt, updatedAt) " +
                            "SELECT DISTINCT trim(subject), 0, 0 FROM $table WHERE trim(subject) <> ''"
                    )
                }
            }
        }
    }
}