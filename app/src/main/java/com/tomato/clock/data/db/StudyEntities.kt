package com.tomato.clock.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 拍照学习笔记表 */
@Entity(tableName = "note_photos", indices = [Index("todoId"), Index("takenAt")])
data class NotePhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val todoId: Long?,              // 关联待办；null=自由拍摄
    val subject: String,             // 学科
    val photoPath: String,           // 相对路径：photos/{id}.jpg（位于 filesDir 下，018 备份据此找到文件）
    val takenAt: Long,
    val aiAnalysis: String?          // AI 分析结果 JSON（schema 见 012 文档）；null=尚未分析
)

/** FSRS 记忆卡片表 */
@Entity(tableName = "review_cards", indices = [Index("dueAt"), Index("subject")])
data class ReviewCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val todoId: Long?,              // 由哪个待办派生；null=手动创建
    val subject: String,
    val front: String,               // 卡片正面（问题）
    val back: String,                // 卡片背面（答案）
    val stability: Double,          // FSRS 稳定性（天）
    val difficulty: Double,          // FSRS 难度 1-10
    val intervalDays: Int,           // 当前复习间隔（天）
    val dueAt: Long,                 // 下次到期时间
    val lastReviewAt: Long,
    val reviewCount: Int,
    val lapses: Int,                 // 遗忘次数
    val phase: Int,                  // 0=新增 1=重学中 2=复习中（对齐内置 FSRS CardPhase.value）
    val createdAt: Long
)

/** 复习日志表 */
@Entity(tableName = "review_logs", indices = [Index("cardId")])
data class ReviewLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long,
    val rating: Int,                 // 1=Again 2=Hard 3=Good 4=Easy
    val reviewedAt: Long,
    val elapsedDays: Int             // 距上次复习的天数
)
