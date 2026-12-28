package com.tomato.clock.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 2026-12-27（v7）知识点实体：
 * 目标拆解产生的知识点独立存储，带掌握度与建议时长，便于按知识点精准重排/复用到其他目标。
 */
@Entity(tableName = "knowledge_points", indices = [Index("goalId"), Index("name")])
data class KnowledgePointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long,
    val name: String,
    val subject: String = "",
    val estimatedMinutes: Int,
    /** 掌握度 0-100：初始 40，每日自测与负反馈修正 */
    val masteryScore: Int = 40,
    val source: String = "",
    val note: String = "",
    /** 最近一次复习/自测时刻（0 = 未知，不做时间衰减） */
    val lastReviewedAt: Long = 0,
    /** 2026-12-27 v9：前置知识点 id（CSV）。重排时作为硬约束：前置未完成不排到前面 */
    val prerequisiteIds: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

/** 待办 ↔ 知识点 多对多关联（一条待办可覆盖多个知识点） */
@Entity(
    tableName = "todo_knowledge",
    primaryKeys = ["todoId", "knowledgePointId"],
    indices = [Index("knowledgePointId")]
)
data class TodoKnowledgeEntity(
    val todoId: Long,
    val knowledgePointId: Long
)

/** 重排日志：让用户看到「计划为什么变了」 */
@Entity(tableName = "replan_logs", indices = [Index("goalId")])
data class ReplanLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long,
    val at: Long,
    val reason: String,
    val beforeCount: Int,
    val afterCount: Int,
    val movedCount: Int,
    val minutesBefore: Int,
    val minutesAfter: Int
)
