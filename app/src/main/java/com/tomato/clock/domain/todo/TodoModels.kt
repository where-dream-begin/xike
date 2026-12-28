package com.tomato.clock.domain.todo

/** AI 拆解出的单条待办草稿（写入前经过 §4.3 校验清洗） */
data class GeneratedTodoDraft(
    val title: String,
    val subject: String,
    val detail: String,
    val priority: Int,          // 1=高 2=中 3=低
    val estimatedMinutes: Int,
    val startTimeMillis: Long?  // null=未排入时间轴
)

/** AI 排序请求的输入投影（domain 不直接消费 Room 实体，由 ViewModel 映射） */
data class TodoSortInput(
    val id: Long,
    val title: String,
    val subject: String,
    val priority: Int,
    val estimatedMinutes: Int,
    val startTimeMillis: Long?
)

/** AI 排序输出的单条权重 */
data class TodoSortItem(val id: Long, val sortWeight: Double)

/** 列表页展示模型（ui 只消费本类型，禁止 import data.db） */
data class TodoUiItem(
    val id: Long,
    val title: String,
    val subject: String,
    val detail: String,
    val priority: Int,
    val estimatedMinutes: Int,
    val startTimeMillis: Long?,
    val status: Int,            // 0=待办 1=进行中 2=已完成 3=已取消 4=已过期
    val aiGenerated: Boolean,
    val sortWeight: Double,
    /** 创建时刻：没有排时间的待办按创建日归入今日清单（与严格模式同一口径） */
    val createdAt: Long = 0L,
    /** 0.4.6：当天待办的截止提醒时刻（21:00） */
    val deadlineAt: Long? = null,
    /** 0.4.6：startTime 是否触发「开始学习」提醒；false = 只到 deadlineAt 报截止 */
    val startReminder: Boolean = true,
    /** 0.4.15：番茄循环分组（第一轮沿用原待办 id），0/空 = 普通待办 */
    val cycleGroupId: Long? = null,
    val cycleIndex: Int = 0,
    val cycleTotal: Int = 0,
    val cycleBreakMinutes: Int = 0
)

/** 本地规则排序（AI 失败回退用；确定性，无 AI 参与）：
 *  未完成(status==0)在前 → startTime 非空在前且升序 → priority 升序 → id 升序 */
val TodoLocalComparator = compareBy<TodoUiItem>(
    { it.status != 0 },
    { it.startTimeMillis == null },
    { it.startTimeMillis ?: 0L },
    { it.priority },
    { it.id }
)

enum class TodoSortMode { AI, LOCAL }
