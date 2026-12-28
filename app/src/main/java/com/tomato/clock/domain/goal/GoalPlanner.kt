package com.tomato.clock.domain.goal

import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.describe
import com.tomato.clock.ai.web.SearchOutcome
import com.tomato.clock.ai.web.WebSearchClient
import com.tomato.clock.ai.web.toPromptContext
import java.util.Calendar

/**
 * 2026-12-27 目标规划器（纯函数优先，可单测）：
 * 能力测评 → 总时长估算 → 每日拆分 → 知识点/任务分配 → 每日上限归一 → 剩余重排。
 */
object GoalPlanner {

    const val DAY_MS = 86_400_000L
    private const val MAX_DAYS = 120

    // —— 1. 能力测评 ——

    /** 本地兜底题目：由浅入深，覆盖概念 → 应用 → 分析 → 迁移 → 综合 */
    fun localQuestions(goalTitle: String): List<ProbeQuestion> = listOf(
        ProbeQuestion(1, "用一句话说说「$goalTitle」目前你掌握到什么程度？", "自我定位", ),
        ProbeQuestion(2, "针对「$goalTitle」，你能独立完成哪一类具体任务或题目？", "基础应用"),
        ProbeQuestion(3, "遇到这类任务时，最常卡住你的是哪一步？为什么？", "薄弱环节"),
        ProbeQuestion(4, "如果换一个更复杂或更陌生的场景，你会怎么迁移已有方法？", "迁移能力"),
        ProbeQuestion(5, "你希望达到的最终水平是什么样？能举一个「达标」的具体例子吗？", "目标画像")
    )

    /** 本地兜底评估：按作答完整度粗估能力分；总时长 = 差距 × 9 分钟（下限 300） */
    fun localAssess(answers: List<ProbeAnswer>, historyNote: String = ""): AbilityAssessment {
        val answered = answers.count { it.answer.trim().length >= 6 }
        val depth = answers.sumOf { it.answer.trim().length.coerceAtMost(120) }
        val current = (25 + answered * 10 + depth / 30).coerceIn(20, 80)
        val gap = 100 - current
        val total = (gap * 9).coerceAtLeast(300)
        return AbilityAssessment(
            currentScore = current,
            targetScore = 100,
            summary = "已作答 $answered/${answers.size} 题，当前约 $current 分，距离目标还有 $gap 分差距。",
            strengths = if (answered >= 3) listOf("对基础概念有初步掌握") else emptyList(),
            gaps = listOf("复杂场景的迁移与应用", "稳定输出与复盘习惯"),
            estimatedTotalMinutes = total,
            historyNote = historyNote
        )
    }

    // —— 2. 每日时间与截止建议 ——

    /** 建议每日分钟：按总时长和剩余天数摊平，30 分钟为一档，30..240 */
    fun suggestDailyMinutes(totalMinutes: Int, now: Long, deadlineAt: Long?): Int {
        val total = totalMinutes.coerceAtLeast(30)
        return if (deadlineAt == null) {
            60
        } else {
            val days = remainingDays(now, deadlineAt).coerceAtLeast(1)
            val per = (total + days - 1) / days
            roundUpTo30(per).coerceIn(30, 240)
        }
    }

    /** 建议截止：总时长 / 每日分钟，向上取整到天（23:59） */
    fun suggestDeadline(totalMinutes: Int, dailyMinutes: Int, now: Long): Long {
        val daily = dailyMinutes.coerceAtLeast(15)
        val days = ((totalMinutes.coerceAtLeast(30) + daily - 1) / daily).coerceIn(1, MAX_DAYS)
        return endOfDay(now) + (days - 1) * DAY_MS
    }

    /** 从今天到截止还剩几天（含今天） */
    fun remainingDays(now: Long, deadlineAt: Long): Int {
        val a = startOfDay(now)
        val b = startOfDay(deadlineAt)
        return (((b - a) / DAY_MS).toInt() + 1).coerceAtLeast(1)
    }

    // —— 3. 知识点与任务分配（本地兜底） ——

    fun localPlan(
        goalTitle: String,
        assessment: AbilityAssessment,
        dailyMinutes: Int,
        deadlineAt: Long?,
        now: Long,
        knowledge: List<KnowledgePoint> = emptyList()
    ): GoalPlanDraft {
        val daily = dailyMinutes.coerceIn(15, 480)
        val gap = (assessment.targetScore - assessment.currentScore).coerceAtLeast(5)
        val points = knowledge.ifEmpty { localKnowledge(goalTitle, assessment) }
        val kpNames = points.map { it.name }.distinct().ifEmpty { listOf(goalTitle) }
        // 知识点建议时长之和作为总投入下限，保证每个知识点都有时间被覆盖
        val totalMinutes = maxOf(
            assessment.estimatedTotalMinutes,
            points.sumOf { it.suggestedMinutes }
        ).coerceAtLeast(daily)
        val dayCount = if (deadlineAt != null) {
            remainingDays(now, deadlineAt).coerceAtMost(((totalMinutes + daily - 1) / daily).coerceAtLeast(1))
        } else {
            ((totalMinutes + daily - 1) / daily).coerceIn(1, MAX_DAYS)
        }
        val perDayTasks = ((daily / 45).coerceIn(1, 4))
        val todos = mutableListOf<PlannedTodo>()
        val days = mutableListOf<PlanDay>()
        var kpCursor = 0
        for (d in 0 until dayCount) {
            val dayKps = (0 until 2).map {
                kpNames[(kpCursor++) % kpNames.size]
            }.distinct()
            val focus = dayKps.firstOrNull().orEmpty()
            val dayBase = startOfDay(now) + d * DAY_MS
            var used = 0
            repeat(perDayTasks) { i ->
                val isLast = i == perDayTasks - 1
                val minutes = if (isLast) (daily - used).coerceAtLeast(10) else (daily / perDayTasks)
                if (minutes < 5) return@repeat
                val kp = dayKps.getOrElse(i) { dayKps.firstOrNull().orEmpty() }
                todos += PlannedTodo(
                    title = "${verbFor(i)}：$kp",
                    estimatedMinutes = minutes,
                    startAt = dayBase + used * 60_000L,
                    priority = if (i == 0) 1 else 2,
                    difficulty = if (gap > 50) 3 else 2,
                    knowledgePoint = kp,
                    dayOffset = d,
                    subGoal = focus,
                    project = if (i >= 2) "$kp · 实践项目" else ""
                )
                used += minutes
            }
            days += PlanDay(
                dayOffset = d,
                dateAt = dayBase,
                minutes = daily,
                focus = focus,
                knowledgePoints = dayKps,
                milestone = if (focus.isBlank()) "完成当日任务" else "掌握「$focus」并完成 1 次小练习"
            )
        }
        return GoalPlanDraft(
            assessment = assessment,
            dailyMinutes = daily,
            deadlineAt = deadlineAt,
            days = days,
            todos = normalizeDailyCap(todos, daily, deadlineAt, now),
            rationale = "按当前 ${assessment.currentScore} 分 → 目标 ${assessment.targetScore} 分，共 $dayCount 天、每天 $daily 分钟，逐日覆盖 ${kpNames.size} 个知识点。",
            knowledgePoints = points,
            online = false,
            knowledgeNote = "本地大纲（未联网）"
        )
    }

    /** 本地知识点兜底：目标关键词 + 短板 + 学习闭环，时长按总投入均摊 */
    fun localKnowledge(goalTitle: String, assessment: AbilityAssessment): List<KnowledgePoint> {
        val names = buildKnowledgePoints(goalTitle, assessment).take(8)
        val total = assessment.estimatedTotalMinutes.coerceAtLeast(names.size * 15)
        val per = (total / names.size.coerceIn(1, 8)).coerceIn(15, 240)
        return names.map { KnowledgePoint(name = it, suggestedMinutes = per) }
    }

    // —— 0. 知识点调研（联网检索 → AI 归纳 → 本地兜底） ——

    /**
     * 2026-12-27：先联网检索权威大纲（[search] 已配置时），把资料交给 AI 归纳成
     * 「知识点 + 建议学习时长 + 来源」；任一步失败都回退，绝不阻塞目标创建。
     */
    suspend fun research(
        goalTitle: String,
        description: String,
        assessment: AbilityAssessment,
        search: WebSearchClient?,
        ai: GoalPlanAi?
    ): KnowledgeResearch {
        val query = "$goalTitle 学习路线 知识大纲 知识点 建议学习时间"
        val local = localKnowledge(goalTitle, assessment)
        val planAi = ai ?: return KnowledgeResearch(local, false, "未启用 AI，使用本地大纲")
        var webContext = ""
        var online = false
        var note = "未配置联网搜索"
        if (search != null) {
            when (val r = search.search(query, 6)) {
                is SearchOutcome.Ok -> {
                    webContext = r.hits.toPromptContext()
                    online = r.hits.isNotEmpty()
                    note = "已联网检索（${r.provider} · ${r.hits.size} 条来源）"
                }
                is SearchOutcome.Failed -> note = "联网检索失败（${r.reason.take(40)}），改用 AI 知识估算"
                SearchOutcome.Disabled -> note = "联网搜索未配置或未填 Key"
            }
        }
        return when (val r = planAi.researchKnowledge(goalTitle, description, assessment, webContext, online)) {
            is AiResult.Success -> KnowledgeResearch(
                points = r.data,
                online = online,
                note = if (online) note else "$note · 以下知识点未经联网验证"
            )
            is AiResult.Failure -> KnowledgeResearch(local, false, "$note · AI 归纳失败（${r.describe()}），已回退本地大纲")
        }
    }

    /** 知识点拆解：目标关键词 + 能力短板 + 固定学习闭环 */
    fun buildKnowledgePoints(goalTitle: String, assessment: AbilityAssessment): List<String> {
        val base = listOf(
            "$goalTitle · 基础概念与术语",
            "$goalTitle · 核心方法与流程",
            "$goalTitle · 典型例题/场景",
            "$goalTitle · 易错点辨析",
            "$goalTitle · 综合应用",
            "$goalTitle · 复盘与查漏"
        )
        val fromGaps = assessment.gaps.map { "$goalTitle · $it" }
        return (base + fromGaps).distinct()
    }

    // —— 4. 每日上限归一 ——

    /**
     * 保证任意一天总分钟 ≤ dailyMinutes：超出部分顺延到后面的天（不早于今天，不晚于截止）。
     * 纯函数，返回重排 startAt 后的任务列表（保持顺序）。
     */
    fun normalizeDailyCap(
        todos: List<PlannedTodo>,
        dailyMinutes: Int,
        deadlineAt: Long?,
        now: Long
    ): List<PlannedTodo> {
        if (todos.isEmpty()) return emptyList()
        val daily = dailyMinutes.coerceAtLeast(15)
        val dayBase = startOfDay(now)
        val deadlineDay = deadlineAt?.let { (startOfDay(it) - dayBase) / DAY_MS }?.toInt()
        var day = 0
        var used = 0
        return todos.map { t ->
            var remaining = t.estimatedMinutes
            // 跳过放不下的当天
            while (used + remaining > daily && remaining > 0) {
                // 把当前任务整块放到下一天（不拆任务，避免碎片化）
                if (used > 0) { day += 1; used = 0 } else break
            }
            if (deadlineDay != null && day > deadlineDay) day = deadlineDay
            val startAt = dayBase + day * DAY_MS + used * 60_000L
            used += t.estimatedMinutes
            t.copy(startAt = startAt, dayOffset = day)
        }
    }

    // —— 5. 剩余任务重排（能力变化后动态调整） ——

    /**
     * 重排剩余未完成任务：从今天起按每日预算顺序前置，已完成的不动。
     * 返回 id → 新 startAt。
     */
    fun replanRemaining(
        remaining: List<Pair<Long, Int>>,   // (todoId, minutes)
        dailyMinutes: Int,
        deadlineAt: Long?,
        now: Long
    ): Map<Long, Long> {
        val daily = dailyMinutes.coerceAtLeast(15)
        val dayBase = startOfDay(now)
        val deadlineDay = deadlineAt?.let { (startOfDay(it) - dayBase) / DAY_MS }?.toInt()
        var day = 0
        var used = 0
        val out = mutableMapOf<Long, Long>()
        remaining.forEach { (id, minutes) ->
            while (used + minutes > daily && used > 0) { day += 1; used = 0 }
            if (deadlineDay != null && day > deadlineDay) day = deadlineDay
            out[id] = dayBase + day * DAY_MS + used * 60_000L
            used += minutes
        }
        return out
    }

    // —— 编排入口（AI → 本地回退） ——

    suspend fun probe(
        goalTitle: String,
        description: String,
        history: String,
        ai: GoalPlanAi?
    ): List<ProbeQuestion> {
        if (ai == null) return localQuestions(goalTitle)
        return when (val r = ai.probeQuestions(goalTitle, description, history)) {
            is AiResult.Success -> r.data
            is AiResult.Failure -> localQuestions(goalTitle)
        }
    }

    suspend fun assess(
        goalTitle: String,
        description: String,
        answers: List<ProbeAnswer>,
        history: String,
        ai: GoalPlanAi?
    ): AbilityAssessment {
        if (ai == null) return localAssess(answers, history)
        return when (val r = ai.assess(goalTitle, description, answers, history)) {
            is AiResult.Success -> r.data
            is AiResult.Failure -> localAssess(answers, history)
        }
    }

    suspend fun allocate(
        goalTitle: String,
        description: String,
        assessment: AbilityAssessment,
        dailyMinutes: Int,
        deadlineAt: Long?,
        now: Long,
        ai: GoalPlanAi?,
        knowledge: List<KnowledgePoint> = emptyList(),
        online: Boolean = false,
        knowledgeNote: String = ""
    ): GoalPlanDraft {
        val fallback = localPlan(goalTitle, assessment, dailyMinutes, deadlineAt, now, knowledge)
            .copy(online = online, knowledgeNote = knowledgeNote.ifBlank { "本地大纲（未联网）" })
        if (ai == null) return fallback
        return when (val r = ai.allocate(goalTitle, description, assessment, knowledge, dailyMinutes, deadlineAt, now)) {
            is AiResult.Success -> {
                // 2026-12-27 解析容错：AI 给出的知识点名常与调研结果略有差异，统一归一化后再排期
                val matched = normalizeKnowledgeNames(r.data.todos, knowledge)
                val normalized = normalizeDailyCap(matched, dailyMinutes, deadlineAt, now)
                val days = buildDays(normalized, dailyMinutes).map { d ->
                    val meta = r.data.days.firstOrNull { it.dayOffset == d.dayOffset }
                    if (meta == null) d else d.copy(
                        focus = d.focus.ifBlank { meta.focus },
                        resources = meta.resources,
                        milestone = meta.milestone
                    )
                }
                fallback.copy(
                    todos = normalized,
                    days = days,
                    rationale = r.data.rationale.ifBlank {
                        "AI 已按 ${assessment.currentScore} 分 → 目标 ${assessment.targetScore} 分，" +
                            "把 ${knowledge.size.coerceAtLeast(days.size)} 个知识点拆到 ${days.size} 天" +
                            if (online) "（知识点来自联网检索）。" else "。"
                    }
                )
            }
            is AiResult.Failure -> fallback.copy(
                knowledgeNote = fallback.knowledgeNote +
                    " · AI 规划失败（${r.describe()}），已用本地规则分日"
            )
        }
    }

    /**
     * 2026-12-27 知识点归一化匹配：去空格/标点后做相等或包含匹配，
     * 把 AI 写出的变体名映射回调研得到的规范知识点名（用于落库关联与掌握度回写）。
     */
    fun normalizeKnowledgeNames(
        todos: List<PlannedTodo>,
        knowledge: List<KnowledgePoint>
    ): List<PlannedTodo> {
        if (knowledge.isEmpty()) return todos
        val names = knowledge.map { it.name }
        return todos.map { t ->
            if (t.knowledgePoint.isBlank()) t
            else t.copy(knowledgePoint = matchKnowledgeName(t.knowledgePoint, names) ?: t.knowledgePoint)
        }
    }

    fun matchKnowledgeName(raw: String, candidates: List<String>): String? {
        val target = normalizeName(raw)
        if (target.isEmpty()) return null
        candidates.firstOrNull { normalizeName(it) == target }?.let { return it }
        candidates.firstOrNull {
            val c = normalizeName(it)
            c.isNotEmpty() && (c.contains(target) || target.contains(c))
        }?.let { return it }
        // 归一化后仍差个别虚词（如「递归回溯」vs「递归与回溯」）：按字符覆盖率兜底
        if (target.length < 2) return null
        return candidates.firstOrNull { charCoverage(normalizeName(it), target) >= 0.8f }
    }

    private fun charCoverage(container: String, target: String): Float {
        if (container.isEmpty() || target.isEmpty()) return 0f
        val pool = container.toMutableList()
        var matched = 0
        target.forEach { ch ->
            val idx = pool.indexOf(ch)
            if (idx >= 0) {
                pool.removeAt(idx)
                matched++
            }
        }
        return matched.toFloat() / target.length
    }

    private fun normalizeName(s: String): String =
        s.lowercase().filter { it.isLetterOrDigit() }

    /** 对话式澄清（AI 追问，失败回退本地问题）；[onFailure] 供 UI 展示真实失败原因 */
    suspend fun clarify(
        goalTitle: String,
        description: String,
        ai: GoalPlanAi?,
        onFailure: (AiResult.Failure) -> Unit = {}
    ): List<ClarifyQuestion> {
        if (ai == null) return localClarify(goalTitle)
        return when (val r = ai.clarify(goalTitle, description)) {
            is AiResult.Success -> r.data
            is AiResult.Failure -> {
                onFailure(r)
                localClarify(goalTitle)
            }
        }
    }

    fun localClarify(goalTitle: String): List<ClarifyQuestion> = listOf(
        ClarifyQuestion(
            "你希望「$goalTitle」达到什么水平？",
            listOf("能看懂并修改现成示例", "能独立完成一个小项目", "能通过考试/面试", "能优化、排错并教别人")
        ),
        ClarifyQuestion(
            "你目前的基础如何？",
            listOf("零基础，从没接触过", "看过教程但没动手", "做过练习或小项目", "有实际项目经验")
        ),
        ClarifyQuestion(
            "你每周能投入多少时间？",
            listOf("每天 30 分钟以内", "每天 1 小时左右", "每周 3-4 次，每次 1 小时", "周末集中学习")
        )
    )

    /** 由任务列表汇总每日计划（供预览与日历） */
    fun buildDays(todos: List<PlannedTodo>, dailyMinutes: Int): List<PlanDay> {
        if (todos.isEmpty()) return emptyList()
        return todos.groupBy { it.dayOffset }.toSortedMap().map { (offset, list) ->
            val first = list.first()
            val focus = list.firstOrNull()?.knowledgePoint.orEmpty()
            PlanDay(
                dayOffset = offset,
                dateAt = startOfDay(first.startAt ?: 0L),
                minutes = list.sumOf { it.estimatedMinutes }.coerceAtMost(dailyMinutes),
                focus = focus,
                knowledgePoints = list.mapNotNull { it.knowledgePoint.takeIf { k -> k.isNotBlank() } }.distinct(),
                resources = emptyList(),
                milestone = if (focus.isBlank()) "完成当日学习任务" else "掌握「$focus」并完成对应练习"
            )
        }
    }

    fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun endOfDay(millis: Long): Long = startOfDay(millis) + DAY_MS - 1

    private fun roundUpTo30(minutes: Int): Int = ((minutes + 29) / 30) * 30

    private fun verbFor(index: Int): String = when (index) {
        0 -> "理解"
        1 -> "练习"
        2 -> "应用"
        else -> "复盘"
    }
}
