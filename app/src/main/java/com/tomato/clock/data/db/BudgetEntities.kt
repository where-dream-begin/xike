package com.tomato.clock.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 预算流水表（手动记账） */
@Entity(tableName = "budget_entries", indices = [Index("spentAt")])
data class BudgetEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountCents: Long,           // >0
    val isExpense: Boolean,          // true=支出 false=收入
    val category: String,            // 类目（预设枚举字符串，见 016 文档）
    val note: String,                // 备注，可为 ""
    val spentAt: Long
)

/** 月度预算计划表 */
@Entity(tableName = "budget_plans", indices = [Index(value = ["month"], unique = true)])
data class BudgetPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val month: String,               // "yyyy-MM"
    val monthlyLimitCents: Long,
    val createdAt: Long
)

/** 学习状态报告表 */
@Entity(tableName = "study_reports", indices = [Index(value = ["date"], unique = true)])
data class StudyReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,                 // "yyyy-MM-dd"，每日一份
    val subjectSummaries: String,    // 分学科总结 JSON Array（schema 见 014 文档）
    val overallSummary: String,       // 全天总结纯文本
    val score: Int,                  // 学习状态分 0-100
    val classification: String,       // 状态分类标签（枚举字符串，见 011 文档）
    val aiGenerated: Boolean,
    val generatedAt: Long
)
