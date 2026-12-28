package com.tomato.clock.domain.goal

/** 020 §3.4 拆解输入与产物（纯模型，无 Android 依赖） */
data class DecomposeInput(
    val title: String,
    val description: String,
    val deadlineAt: Long?,
    val dailyMinutes: Int,
    val now: Long
)

data class PlannedTodo(
    val title: String,
    val estimatedMinutes: Int,
    val startAt: Long?,            // null=未排期（由 scheduleByDeadline 落位）
    val priority: Int,             // 1-3
    val difficulty: Int,           // 1 易 2 中 3 难
    /** 该任务覆盖的知识点（021 扩展：待办细分到知识点） */
    val knowledgePoint: String = "",
    /** 计划内第几天（0 起；仅用于预览与落库排期） */
    val dayOffset: Int = 0,
    /** 2026-12-27 分层拆解：任务所属子目标（空 = 未分层） */
    val subGoal: String = "",
    /** 2026-12-27 项目式学习：任务所属实践项目（空 = 非项目任务） */
    val project: String = "",
    /** 0.4.6：无固定时间时，当天 21:00 截止提醒的时刻 */
    val deadlineAt: Long? = null,
    /** 0.4.6：startAt 是否作为开始提醒；false = 只在 deadlineAt 报截止 */
    val startReminder: Boolean = true
)

/**
 * 2026-12-27 目标规划器新增模型：
 * 能力测评 → 总时长估算 → 每日拆分 → 知识点分配。
 */

/** 一道能力测评题（level 递增 = 难度递增） */
data class ProbeQuestion(
    val level: Int,
    val question: String,
    val hint: String = ""
)

/** 用户对一道题的回答 */
data class ProbeAnswer(
    val level: Int,
    val question: String,
    val answer: String
)

/**
 * 2026-12-27 对话式澄清问题：AI 生成题面与 A-D 选项，
 * 前端另加「E 其他」供用户自由填写。
 */
data class ClarifyQuestion(
    val question: String,
    val options: List<String> = emptyList()
)

/** 能力评估结果（当前能力 / 目标能力 / 差距结论 / 总时长估算） */
data class AbilityAssessment(
    val currentScore: Int,          // 0-100 当前能力
    val targetScore: Int,           // 0-100 目标能力
    val summary: String,            // 一句话结论
    val strengths: List<String> = emptyList(),
    val gaps: List<String> = emptyList(),
    val estimatedTotalMinutes: Int = 0,
    val historyNote: String = ""    // 参考了哪些历史记录
)

/** 计划中的一天 */
data class PlanDay(
    val dayOffset: Int,             // 0 = 今天
    val dateAt: Long,               // 当天 0 点
    val minutes: Int,
    val focus: String = "",         // 当日主题
    val knowledgePoints: List<String> = emptyList(),
    /** 2026-12-27 结构化输出：当天推荐的学习资源（链接/书名/课程） */
    val resources: List<String> = emptyList(),
    /** 2026-12-27 结构化输出：当天要达成的里程碑 */
    val milestone: String = ""
)

/** 完整规划草案（预览确认前零写库） */
data class GoalPlanDraft(
    val assessment: AbilityAssessment,
    val dailyMinutes: Int,
    val deadlineAt: Long?,
    val days: List<PlanDay>,
    val todos: List<PlannedTodo>,
    val rationale: String = "",
    /** 2026-12-27：联网检索/AI 给出的知识点与每个知识点的建议学习时长 */
    val knowledgePoints: List<KnowledgePoint> = emptyList(),
    /** 知识点是否来自联网检索（false = AI 自身知识或本地大纲） */
    val online: Boolean = false,
    /** 知识点来源说明，展示在界面（联网来源 / 未联网） */
    val knowledgeNote: String = ""
)

/**
 * 2026-12-27 联网检索得到并分配的学习知识点。
 * @param suggestedMinutes 该知识点建议投入的分钟数
 * @param source 来源标题或链接（未联网时为空）
 */
data class KnowledgePoint(
    val name: String,
    val suggestedMinutes: Int,
    val source: String = "",
    val note: String = "",
    /** 2026-12-27 v9：前置知识点名称（AI 输出，落库时映射为 id） */
    val prerequisites: List<String> = emptyList()
)

/** 知识点检索结果（含是否联网与来源说明） */
data class KnowledgeResearch(
    val points: List<KnowledgePoint>,
    val online: Boolean,
    val note: String
)

/** 2026-12-27 AI 分配结果：任务 + 每日结构化信息（资源 / 里程碑） */
data class AllocatedPlan(
    val todos: List<PlannedTodo>,
    val days: List<PlanDay>,
    val rationale: String = ""
)
