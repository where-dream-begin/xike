package com.tomato.clock.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 待办事项表 */
@Entity(tableName = "todos", indices = [Index("status"), Index("startTime")])
data class TodoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,              // 标题，非空
    val subject: String,             // 学科分类，如 "英语"；无分类时为 ""
    val detail: String,              // 补充说明，可为 ""
    val priority: Int,               // 1=高 2=中 3=低
    val estimatedMinutes: Int,       // 预估时长（分钟），>0
    val startTime: Long?,           // 计划开始时间；null=未排入时间轴
    val status: Int,                 // 0=待办 1=进行中 2=已完成 3=已取消 4=已过期
    val aiGenerated: Boolean,       // true=由 AI 生成
    val sortWeight: Double,         // AI 排序权重，越大越靠前；本地规则排序时填 0.0
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long?,          // 完成时刻；未完成为 null
    // —— 020 目标集（000 §4.2 v1.6）——
    val goalId: Long? = null,        // 所属宏观目标 id；null=无目标
    val parentId: Long? = null,      // 父待办 id（AI 拆小的子任务）；null=顶层待办
    val progressPercent: Int = 0,    // 完成度 0-100（021 进度评估写入）
    /** 0.4.6：当天待办的截止提醒时刻（无固定学习时间时 = 当天 21:00） */
    val deadlineAt: Long? = null,
    /** 0.4.6：startTime 是否作为「开始学习」提醒；false = 只在 deadlineAt 报截止 */
    val startReminder: Boolean = true,
    /**
     * 0.4.15 番茄循环：同一长待办拆出的几轮共用 cycleGroupId（第一轮沿用原待办 id）。
     * 普通待办这两个字段为空 / 0，旧数据无需回填。
     */
    val cycleGroupId: Long? = null,
    /** 本轮序号（1 起）；0 = 不是循环待办 */
    val cycleIndex: Int = 0,
    /** 一共拆成几轮；0 = 不是循环待办 */
    val cycleTotal: Int = 0,
    /** 每两轮之间自动休息的分钟数；0 表示不休息 */
    val cycleBreakMinutes: Int = 0
)

/** 番茄钟专注会话表 */
@Entity(tableName = "pomodoro_sessions", indices = [Index("todoId"), Index("startedAt")])
data class PomodoroSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val todoId: Long?,              // 关联待办；null=无主题自由专注
    val startedAt: Long,
    val endedAt: Long?,             // null=进行中（进程被杀后启动时清理为 endedAt=startedAt）
    val plannedMinutes: Int,         // 本段番茄的计划时长
    val completed: Boolean          // true=完整走完一轮番茄（未中途放弃）
)

/** 作息记录表（手动打卡） */
@Entity(tableName = "sleep_logs", indices = [Index("sleepAt")])
data class SleepLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sleepAt: Long,               // 入睡打卡时刻
    val wakeAt: Long?,              // 起床打卡时刻；null=睡眠中
    val quality: Int                 // 主观睡眠质量 1-5，默认 3
)

/** 学习桌面白名单应用表 */
@Entity(tableName = "whitelist_apps")
data class WhitelistAppEntity(
    @PrimaryKey val packageName: String,   // 应用包名，如 "com.eusoft.eudic"
    val label: String,                     // 应用显示名
    val taskTypeHint: String,              // 关联任务类型，如 "背单词"；""=通用
    val autoAdded: Boolean,                // true=倒计时弹窗一键加入（需求 #13）
    val addedAt: Long
)
