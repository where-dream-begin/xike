package com.tomato.clock.domain.analyze

import com.tomato.clock.data.repository.AiMemoryRepository
import com.tomato.clock.data.repository.ChatScope

/** 0.4.63：按场景触发的待办复盘四类场景 */
enum class ReviewScenario {
    /** 场景 1：待办顺利完成 */
    COMPLETED_SMOOTH,
    /** 场景 2：待办完成但过程很拖 */
    COMPLETED_DRAGGED,
    /** 场景 3：待办没完成 */
    NOT_COMPLETED,
    /** 场景 4：连续多次失败 */
    REPEATED_FAILURE
}

/** 一次待办复盘所需的事实快照 */
data class TodoReviewContext(
    val todoId: Long,
    val title: String,
    val subject: String,
    val estimatedMinutes: Int,
    val actualMinutes: Int,
    val completed: Boolean,
    val failedAttempts: Int,
    val ageDays: Int,
    val scenario: ReviewScenario
)

/**
 * 0.4.63：教练式复盘模板与本地兜底（AI 不可用时也能完成两轮追问并产出行动规则）。
 * 原则：先给一句观察 → 只问 1 个关键问题 → 用户回答后再追问 → 最后给可执行建议与行动规则。
 */
object ReviewCoach {

    /** 拖沓判定：实际用时超过预估 30% 或超出 15 分钟以上 */
    private const val DRAG_RATIO = 1.3
    private const val DRAG_EXTRA_MINUTES = 15

    fun classify(
        completed: Boolean,
        estimatedMinutes: Int,
        actualMinutes: Int,
        failedAttempts: Int,
        ageDays: Int
    ): ReviewScenario {
        if (!completed) {
            return if (failedAttempts >= 2 || ageDays >= 3) ReviewScenario.REPEATED_FAILURE
            else ReviewScenario.NOT_COMPLETED
        }
        val est = estimatedMinutes.coerceAtLeast(1)
        val dragged = actualMinutes > est * DRAG_RATIO || actualMinutes - est >= DRAG_EXTRA_MINUTES
        return if (failedAttempts >= 2 || dragged) ReviewScenario.COMPLETED_DRAGGED
        else ReviewScenario.COMPLETED_SMOOTH
    }

    /** 教练式开场观察（一句简短观察，不提问） */
    fun observation(ctx: TodoReviewContext): String {
        val est = ctx.estimatedMinutes.coerceAtLeast(0)
        val actual = ctx.actualMinutes.coerceAtLeast(0)
        return when (ctx.scenario) {
            ReviewScenario.COMPLETED_SMOOTH -> {
                val diff = actual - est
                val compare = when {
                    est <= 0 -> "实际专注 $actual 分钟"
                    diff <= -5 -> "实际专注 $actual 分钟，比预估 $est 分钟快了 ${-diff} 分钟"
                    diff >= 5 -> "实际专注 $actual 分钟，比预估 $est 分钟多花了 $diff 分钟"
                    else -> "实际专注 $actual 分钟，和预估 $est 分钟基本一致"
                }
                "「${ctx.title}」完成了，$compare${if (ctx.failedAttempts > 0) "，中途还中断过 ${ctx.failedAttempts} 次" else ""}。"
            }
            ReviewScenario.COMPLETED_DRAGGED -> {
                val extra = (actual - est).coerceAtLeast(0)
                "「${ctx.title}」虽然完成了，但实际专注 $actual 分钟，比预估 $est 分钟多花了 $extra 分钟" +
                    (if (ctx.failedAttempts > 0) "，中途中断 ${ctx.failedAttempts} 次" else "") + "。"
            }
            ReviewScenario.NOT_COMPLETED ->
                "「${ctx.title}」今天还没完成，累计专注 $actual 分钟" +
                    (if (ctx.failedAttempts > 0) "、中断 ${ctx.failedAttempts} 次" else "") + "。"
            ReviewScenario.REPEATED_FAILURE ->
                "「${ctx.title}」已经多次没推进（中断 ${ctx.failedAttempts} 次，创建 ${ctx.ageDays} 天）。"
        }
    }

    /** 第一轮只问 1 个关键问题（不要一口气抛问卷） */
    fun firstQuestion(scenario: ReviewScenario): String = when (scenario) {
        ReviewScenario.COMPLETED_SMOOTH -> "这次完成得比预期快/慢，主要因为什么？"
        ReviewScenario.COMPLETED_DRAGGED -> "你是在哪一步开始拖延的？当时是任务太难、太模糊，还是状态不好？"
        ReviewScenario.NOT_COMPLETED -> "这个待办今天没完成，是优先级变了，还是执行受阻？"
        ReviewScenario.REPEATED_FAILURE -> "这个任务是不是比看起来更大，或者缺少前置条件？"
    }

    /** 用户回答后的第二轮追问（根据回答里的关键词做轻量分支） */
    fun followUpQuestion(scenario: ReviewScenario, firstAnswer: String, ctx: TodoReviewContext): String {
        val a = firstAnswer.trim()
        return when (scenario) {
            ReviewScenario.COMPLETED_SMOOTH -> {
                if (a.any { it in "顺快专注效" } || a.contains("专注") || a.contains("顺利"))
                    "哪个步骤最顺？下次类似任务要不要沿用同样的时间安排，并把这次做法保存为模板？"
                else
                    "下次类似任务，要不要沿用这次的时间安排，或把有效做法保存为模板？"
            }
            ReviewScenario.COMPLETED_DRAGGED -> {
                if (a.contains("开始") || a.contains("启动") || a.contains("拖") || a.contains("不想"))
                    "如果下次把它拆成两个小任务，会不会更容易开始？第一步要不要缩小成「打开文件并写 3 行」？"
                else
                    "如果下次把它拆成两个小任务，会不会更容易开始？要不要把下次的第一步改得更小？"
            }
            ReviewScenario.NOT_COMPLETED ->
                "如果明天继续，最小可执行版本是什么？要不要把它移到更适合的时间段？"
            ReviewScenario.REPEATED_FAILURE ->
                "要不要先降低标准（比如从「完成」改成「推进 10 分钟」），或把它放进项目计划？"
        }
    }

    /** 本地兜底的最终可执行建议 */
    fun localAdvice(
        ctx: TodoReviewContext,
        firstAnswer: String,
        followAnswer: String
    ): String {
        val est = ctx.estimatedMinutes.coerceAtLeast(20)
        return when (ctx.scenario) {
            ReviewScenario.COMPLETED_SMOOTH ->
                "保留这次的时间安排，下次同类任务直接沿用；把「${ctx.title.take(18)}」的有效做法存成模板，下次直接用。"
            ReviewScenario.COMPLETED_DRAGGED ->
                "把「${ctx.title.take(18)}」拆成两个小待办：第一步只做最小动作（打开资料并列出 3 个 TODO，约 10 分钟）；" +
                    "预估时长先上调到 ${ctx.actualMinutes.coerceAtLeast(est)} 分钟左右。"
            ReviewScenario.NOT_COMPLETED ->
                "明天先做最小可执行版本：只推进 10 分钟；如果连续两天还不想开始，就把它延后或删除，或换到更合适的时间段。"
            ReviewScenario.REPEATED_FAILURE ->
                "这个任务比看起来更大或缺少前置条件：先降低标准为「推进 10 分钟」，或拆成项目计划并补上前置资料收集。"
        }
    }

    /** 本地兜底的行动规则（复盘结束自动沉淀，反哺下次 AI 待办规划） */
    fun localRule(
        ctx: TodoReviewContext,
        firstAnswer: String,
        followAnswer: String
    ): String {
        val title = ctx.title.take(18)
        val subject = ctx.subject.ifBlank { "同类" }
        return when (ctx.scenario) {
            ReviewScenario.COMPLETED_SMOOTH ->
                "规则：${subject}类任务可沿用「$title」的做法：预估 ${ctx.estimatedMinutes.coerceAtLeast(1)} 分钟，一次专注完成。"
            ReviewScenario.COMPLETED_DRAGGED ->
                "规则：预计超过 ${ctx.estimatedMinutes.coerceAtLeast(30)} 分钟或容易拖延的任务，先列 3 个 TODO，并拆成两个待办再开始。"
            ReviewScenario.NOT_COMPLETED ->
                "规则：未完成的「$title」，下次先做最小可执行版本：只推进 10 分钟。"
            ReviewScenario.REPEATED_FAILURE ->
                "规则：连续 3 天没开始或多次中断的任务，自动降低任务粒度为「推进 10 分钟」，或移入项目计划。"
        }
    }

    /** 场景对应的中文标签（用于复盘结果展示） */
    fun scenarioLabel(scenario: ReviewScenario): String = when (scenario) {
        ReviewScenario.COMPLETED_SMOOTH -> "顺利完成"
        ReviewScenario.COMPLETED_DRAGGED -> "完成但有拖延"
        ReviewScenario.NOT_COMPLETED -> "今天未完成"
        ReviewScenario.REPEATED_FAILURE -> "连续多次受阻"
    }
}

/**
 * 0.4.63：行动规则存取（存进现有长期记忆表 ai_memories 的 USER 级）。
 * 下一次 AI 拆解/规划待办前读取这些规则注入提示词，形成复盘 → 规划的闭环。
 */
object ActionRuleStore {
    const val KEY_PREFIX = "行动规则#"
    const val MAX_INJECT = 5

    fun key(todoId: Long, title: String): String =
        KEY_PREFIX + todoId + " " + title.trim().take(20).ifBlank { "待办" }

    suspend fun save(
        repository: AiMemoryRepository?,
        todoId: Long,
        title: String,
        rule: String,
        now: Long
    ): Boolean {
        val repo = repository ?: return false
        val content = rule.trim()
        if (content.isEmpty()) return false
        return runCatching {
            repo.save(ChatScope.USER, 0L, key(todoId, title), content.take(200), now)
            true
        }.getOrDefault(false)
    }

    suspend fun loadRules(repository: AiMemoryRepository?, limit: Int = MAX_INJECT): List<String> {
        val repo = repository ?: return emptyList()
        return runCatching {
            repo.recent(ChatScope.USER, 0L, 100)
                .filter { it.key.startsWith(KEY_PREFIX) && it.content.isNotBlank() }
                .sortedByDescending { it.updatedAt }
                .map { it.content.trim() }
                .distinct()
                .take(limit)
        }.getOrDefault(emptyList())
    }
}
