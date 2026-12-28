package com.tomato.clock.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 宏观目标表（020，000 §4.2 v1.6 权威定义） */
@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,                    // 宏观目标标题，非空
    val description: String,             // 目标描述与约束（如「每天 3 小时」），可为 ""
    val deadlineAt: Long?,               // 截止时刻；null=无明确限制（AI 按难度排程）
    val priority: Int,                   // 1=高 2=中 3=低
    val status: Int,                     // 0=进行中 1=已完成 2=已放弃
    val createdAt: Long,
    val updatedAt: Long
)

/** 对话消息表（021 三层记忆：scope=user|goal|todo） */
@Entity(tableName = "chat_messages", indices = [Index("scopeType", "scopeId"), Index("createdAt")])
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scopeType: Int,                   // 0=用户级(总管家) 1=目标级 2=待办级
    val scopeId: Long,                    // 目标 id / 待办 id；用户级恒 0
    val role: Int,                        // 0=user 1=assistant 2=system
    val content: String,                  // 消息正文（工具调用结果回显在此）
    val compressed: Boolean,              // true=已被压缩态取代（原消息仅归档）
    val createdAt: Long,
    /** AI 思维链（流式 reasoning_content；空串 = 无 / 非推理模型）；不进入上下文请求 */
    val reasoning: String = "",
    /** 本条回复消耗的输出 token（completion_tokens；0 = 旧消息/未统计） */
    val completionTokens: Int = 0,
    /** 其中思维链消耗的 token（reasoning_tokens；0 = 无或未统计） */
    val reasoningTokens: Int = 0,
    /** 本条 assistant 消息触发过的工具调用记录（ChatToolTraces JSON；空串 = 无） */
    val toolTrace: String = "",
    /** 0.4.7：讲题 / 播客回到对话后的「再听一次」动作类型：lecture / podcast / 空 */
    val replayKind: String = "",
    /** 0.4.7：再听一次所需的 LectureLesson 或 PodcastScript 的 JSON，按消息单独保存 */
    val replayPayload: String = ""
)

/** 对话压缩态（021 B3：超阈值压缩后的 JSON 状态，同 scopeKey 覆盖更新） */
@Entity(tableName = "chat_summaries")
data class ChatSummaryEntity(
    @PrimaryKey val scopeKey: String,     // "user:0" / "goal:{id}" / "todo:{id}"
    val stateJson: String,                // {summary, progress, weak_points, next_step}
    val updatedAt: Long
)

/** 用户画像（022 个人状态模型：单行存储，六维度 JSON） */
@Entity(tableName = "user_state")
data class UserStateEntity(
    @PrimaryKey val id: Int = 1,          // 恒为 1 的单行
    val stateJson: String,                // 六维度画像（目标/待办/专注/表现/能力/约束）
    val updatedAt: Long
)

/** Termux 命令审计（024 F2；本机运维数据，不入备份） */
@Entity(tableName = "cmd_audit", indices = [Index("createdAt")])
data class CmdAuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val command: String,                  // 实际拟执行的命令
    val riskLevel: Int,                   // 0=低(自动) 1=中(确认) 2=高(拒绝/人工)
    val executed: Boolean,                // 是否实际执行
    val success: Boolean?,                // 执行结果；null=未执行
    val durationMs: Long?,                // 耗时毫秒；null=未执行
    val createdAt: Long
)