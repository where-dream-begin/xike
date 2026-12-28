package com.tomato.clock.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 2026-12-27 目标规划表（v6）：一个目标一条，保存能力评估与每日计划快照。
 * planJson = [{"dayOffset":0,"dateAt":...,"minutes":60,"focus":"","knowledgePoints":["..."]}]
 */
@Entity(tableName = "goal_plans")
data class GoalPlanEntity(
    @PrimaryKey val goalId: Long,
    val currentScore: Int,        // 当前能力 0-100
    val targetScore: Int,         // 目标能力 0-100
    val summary: String,          // 评估结论
    val gapsCsv: String,          // 能力短板（顿号分隔）
    val strengthsCsv: String,     // 优势（顿号分隔）
    val totalMinutes: Int,        // 估算总投入
    val dailyMinutes: Int,        // 每日可投入
    val deadlineAt: Long?,        // 用户确认的截止
    val planJson: String,         // 每日计划（含知识点）
    /** 2026-12-27：planJson 结构版本（1 = 当前结构），读取端按版本兼容 */
    val planVersion: Int = 1,
    val updatedAt: Long
)
