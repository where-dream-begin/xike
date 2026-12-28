package com.tomato.clock.domain.state

import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.repository.AiMemoryRepository
import com.tomato.clock.data.repository.BudgetRepository
import com.tomato.clock.data.repository.KnowledgeRepository
import com.tomato.clock.data.repository.ReviewCardRepository
import com.tomato.clock.data.repository.ReviewLogRepository
import com.tomato.clock.data.repository.GoalRepository
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.domain.budget.BudgetCalc
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 0.4.10 用户画像实时重建器：把 [UserStateJson] 的六个维度全部从事实源重新推导出来。
 * - 事件驱动（StateUpdater.onEvent）与读取前重建（ContextAssembler）共用同一套规则；
 * - performance.weakPoints 来自 AI 对话压缩，是唯一保留式字段，重建不覆盖；
 * - 未接线的仓储（旧测试构造传 null）对应维度保留 base 值，行为向后兼容。
 */
object UserStateModeler {

    private const val DAY_MS = 86_400_000L

    /**
     * 从各事实源重建画像。now 之后发生的事不算，保证幂等可重放。
     * @param goalRepository null → goalState 保留 base；sleep/budget 同理。
     */
    suspend fun build(
        base: UserStateJson,
        todoRepository: TodoRepository,
        pomodoroRepository: PomodoroRepository,
        goalRepository: GoalRepository? = null,
        sleepRepository: SleepRepository? = null,
        budgetRepository: BudgetRepository? = null,
        now: Long,
        /** 0.4.12 记忆 / 能力 / 综合评定的事实源（null = 旧测试构造，维度保留 base） */
        knowledgeRepository: KnowledgeRepository? = null,
        reviewCardRepository: ReviewCardRepository? = null,
        reviewLogRepository: ReviewLogRepository? = null,
        memoryRepository: AiMemoryRepository? = null
    ): UserStateJson {
        val todos = todoRepository.observeTodos().first()
        val open = todos.filter { it.status == 0 || it.status == 1 }
        val sessions = runCatching { pomodoroRepository.observeSessions().first() }.getOrDefault(emptyList())

        // 0.4.12：记忆 / 能力 / 综合评定的事实源
        val knowledgePoints = if (knowledgeRepository == null) null else runCatching { knowledgeRepository.observeAll().first() }.getOrNull()
        val reviewCards = if (reviewCardRepository == null) null else runCatching { reviewCardRepository.getAll() }.getOrNull()
        val reviewLogs = if (reviewLogRepository == null) null else runCatching { reviewLogRepository.getByRange(now - 30 * DAY_MS, now) }.getOrNull()
        val memories = if (memoryRepository == null) null else runCatching { memoryRepository.all(500) }.getOrNull()
        val hasMemorySources = knowledgePoints != null || reviewCards != null || reviewLogs != null || memories != null
        val kps = knowledgePoints.orEmpty()
        val cards = reviewCards.orEmpty()
        val logs = reviewLogs.orEmpty()
        val mems = memories.orEmpty()

        // ① 目标：进行中数量 / 最近截止天数 / 3 天内截止的风险项
        val goalState = if (goalRepository == null) base.goalState else runCatching {
            val active = goalRepository.observeAll().first().filter { it.status == 0 }
            val dated = active.mapNotNull { g -> g.deadlineAt?.let { d -> g to d } }
            GoalStateJson(
                active = active.size,
                nearestDeadlineDays = dated.minOfOrNull { (_, d) -> daysLeft(d, now) } ?: -1,
                atRisk = dated.filter { (_, d) -> d - now <= 3 * DAY_MS }
                    .sortedBy { it.second }.map { it.first.title }.take(5)
            )
        }.getOrDefault(base.goalState)

        // ② 待办：近 7 天完成数 / 逾期标题 / 近 14 天放弃 ≥2 次的「反复跳过」
        val in7 = (now - 7 * DAY_MS)..now
        val done7d = todos.count { it.status == 2 && it.completedAt != null && it.completedAt in in7 }
        val overdue = open.mapNotNull { t ->
            val d = t.deadlineAt ?: return@mapNotNull null
            if (d < now) t.title else null
        }.distinct().take(10)
        val abandoned = sessions.filter {
            !it.completed && it.todoId != null && it.endedAt != null && it.endedAt!! >= now - 14 * DAY_MS
        }.groupingBy { it.todoId!! }.eachCount()
        val repeatedSkip = open.filter { (abandoned[it.id] ?: 0) >= 2 }
            .map { it.title }.distinct().take(10)
        val todoState = base.todoState.copy(done7d = done7d, overdue = overdue, repeatedSkip = repeatedSkip)

        // ③ 专注：近 7 天滚动窗口（无会话则归零，保持「最近 7 天」语义）
        val inWindow = sessions.filter { s ->
            val end = s.endedAt ?: s.startedAt
            end in (now - 7 * DAY_MS)..now
        }
        val focus = if (inWindow.isEmpty()) FocusStateJson() else run {
            val completed = inWindow.count { it.completed }
            val actualMin = inWindow.sumOf { actualMinutes(it).toLong() }.toInt()
            val plannedMin = inWindow.sumOf { it.plannedMinutes.toLong() }.toInt()
            val byHour = inWindow.groupBy { hourOf(it.startedAt) }.mapValues { it.value.size }
            val topHour = byHour.entries.sortedWith(
                compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }
            ).firstOrNull()?.key
            FocusStateJson(
                dailyAvgMinutes = actualMin / 7,
                completionRate = completed.toDouble() / inWindow.size,
                peakHours = if (topHour == null) emptyList()
                else listOf(String.format(java.util.Locale.CHINA, "%02d-%02d", topHour, topHour + 2)),
                planVsActual = if (plannedMin <= 0) 0.0
                else (actualMin.toDouble() / plannedMin).coerceIn(0.0, 1.5)
            )
        }

        // ④ 能力：近 14 天已完成会话的「实际/计划」比值 → 偏难 / 偏易（保持 0.4.10 口径）
        val titleById = todos.associateBy { it.id }
        val ratios = sessions.filter {
            it.completed && it.todoId != null && it.endedAt != null && it.endedAt!! >= now - 14 * DAY_MS
        }.groupBy { it.todoId!! }.mapValues { (_, list) ->
            list.map { s -> actualMinutes(s).toDouble() / s.plannedMinutes.coerceAtLeast(1) }.average()
        }
        val tooHardIds = ratios.filterValues { it > 1.4 }.keys
        val masteryAvg = if (kps.isEmpty()) 0 else (kps.sumOf { it.masteryScore }.toDouble() / kps.size).roundToInt()
        val recallRate = if (logs.isEmpty()) 0 else logs.count { it.rating >= 3 } * 100 / logs.size
        val plannedInWindow = inWindow.sumOf { it.plannedMinutes.toLong() }.coerceAtLeast(1L)
        val abilityParts = ArrayList<Pair<Int, Int>>() // weight to score 0-100
        val abilityBasis = ArrayList<String>()
        if (kps.isNotEmpty()) {
            abilityParts += 45 to masteryAvg
            abilityBasis += "知识点掌握 ${masteryAvg}%"
        }
        if (logs.isNotEmpty()) {
            abilityParts += 25 to recallRate
            abilityBasis += "复习正确率 ${recallRate}%"
        }
        if (inWindow.isNotEmpty()) {
            val comp = (focus.completionRate.coerceIn(0.0, 1.0) * 100).roundToInt()
            abilityParts += 20 to comp
            abilityBasis += "专注完成率 ${comp}%"
        }
        if (inWindow.isNotEmpty()) {
            val planRate = (inWindow.sumOf { actualMinutes(it).toLong() }.toDouble() / plannedInWindow * 100).coerceIn(0.0, 100.0).roundToInt()
            abilityParts += 10 to planRate
            abilityBasis += "实际/计划 ${planRate}%"
        }
        val abilityWeightSum = abilityParts.sumOf { it.first }
        val abilityScore = if (abilityWeightSum == 0) 0 else abilityParts.sumOf { it.first.toLong() * it.second } .toInt() / abilityWeightSum
        val abilityLevel = when {
            abilityWeightSum == 0 -> "暂无能力数据"
            abilityScore >= 80 -> "能力突出"
            abilityScore >= 60 -> "能力稳定"
            abilityScore >= 40 -> "稳步提升"
            else -> "能力待提升"
        }
        val ability = if (hasMemorySources) AbilityStateJson(
            tooHard = tooHardIds.mapNotNull { titleById[it]?.title }.distinct().take(8),
            tooEasy = ratios.filterKeys { it !in tooHardIds }.filterValues { it <= 0.5 }.keys
                .mapNotNull { titleById[it]?.title }.distinct().take(8),
            knowledgeMastery = masteryAvg,
            recallRate = recallRate,
            score = abilityScore,
            level = abilityLevel,
            basis = abilityBasis
        ) else base.ability.copy(
            tooHard = tooHardIds.mapNotNull { titleById[it]?.title }.distinct().take(8),
            tooEasy = ratios.filterKeys { it !in tooHardIds }.filterValues { it <= 0.5 }.keys
                .mapNotNull { titleById[it]?.title }.distinct().take(8)
        )
        // ⑤ 约束：睡眠（有闭合记录才覆盖）+ 本月支出（预算仓储是唯一事实源）；设备限制保留 base
        val constraints = base.constraints.copy(
            sleepHours = sleepHours(sleepRepository, base.constraints.sleepHours),
            budgetMonthCents = monthExpense(budgetRepository, now, base.constraints.budgetMonthCents)
        )

        // ⑥ 表现：weakPoints 保留（AI 压缩写入）；strongPoints 并入近 7 天完成学科 top2
        val rankedStrong = todos.filter {
            it.status == 2 && it.completedAt != null && it.completedAt in in7 && it.subject.isNotBlank()
        }.groupBy { it.subject }.mapValues { it.value.size }
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key }.take(2)
        val performance = base.performance.copy(
            strongPoints = (base.performance.strongPoints + rankedStrong).distinct().take(10)
        )

        // ⑦ 记忆（0.4.12）：长期记忆 / FSRS 卡片 / 复习准确率 / 遗忘 / 知识点掌握——合成为可解释的记忆分
        val weakKnowledge = kps.filter { it.masteryScore < 60 }.sortedBy { it.masteryScore }.take(6).map { it.name }
        val strongKnowledge = kps.filter { it.masteryScore >= 80 }.sortedByDescending { it.masteryScore }.take(6).map { it.name }
        val reviewedCards = cards.filter { it.reviewCount > 0 }
        val avgStability = reviewedCards.map { it.stability }.filter { it > 0 }.let { if (it.isEmpty()) 0.0 else it.average() }
        val dueCount = cards.count { it.dueAt <= now }
        val totalLapses = cards.sumOf { it.lapses }
        val memSorted = mems.sortedByDescending { it.updatedAt }
        val memoryTopics = memSorted.take(6).map { it.key.take(30) }.filter { it.isNotBlank() }.distinct()
        val memorySnippets = memSorted.take(3).map { it.content.replace("\n", " ").take(110) }
        val lastReviewAt = maxOf(logs.maxOfOrNull { it.reviewedAt } ?: 0L, cards.maxOfOrNull { it.lastReviewAt } ?: 0L)
        val memoryParts = ArrayList<Pair<Int, Int>>()
        if (kps.isNotEmpty()) memoryParts += 40 to masteryAvg
        if (logs.isNotEmpty()) memoryParts += 30 to recallRate
        if (avgStability > 0) memoryParts += 15 to minOf(100.0, avgStability / 30.0 * 100).roundToInt()
        if (mems.isNotEmpty()) memoryParts += 15 to minOf(100, mems.size * 20)
        val memoryWeightSum = memoryParts.sumOf { it.first }
        val memoryScore = if (memoryWeightSum == 0) 0 else memoryParts.sumOf { it.first.toLong() * it.second }.toInt() / memoryWeightSum
        val memoryLevel = when {
            memoryWeightSum == 0 -> "暂无记忆数据"
            memoryScore >= 80 -> "记忆扎实"
            memoryScore >= 60 -> "记忆稳定"
            memoryScore >= 40 -> "正在巩固"
            else -> "记忆待建立"
        }
        val memory = if (hasMemorySources) MemoryStateJson(
            longTermCount = mems.size, memoryTopics = memoryTopics, memorySnippets = memorySnippets,
            cardCount = cards.size, dueCount = dueCount, reviewLogs30d = logs.size, recallRate = recallRate,
            avgStabilityDays = ((avgStability * 10).roundToInt() / 10.0), totalLapses = totalLapses,
            knowledgeCount = kps.size, knowledgeMastery = masteryAvg,
            weakKnowledge = weakKnowledge, strongKnowledge = strongKnowledge,
            lastReviewAt = lastReviewAt, score = memoryScore, level = memoryLevel
        ) else base.memory

        // ⑧ 多维度综合评定：六个维度加权合成，没有证据的维度不拉低分数（用 confidence 表示覆盖度）
        val focusScore: Int? = if (inWindow.isEmpty()) null else {
            val comp = (focus.completionRate.coerceIn(0.0, 1.0) * 100)
            val volume = (focus.dailyAvgMinutes.toDouble() / 120.0 * 100).coerceIn(0.0, 100.0)
            val plan = (focus.planVsActual.coerceIn(0.0, 1.0) * 100)
            (comp * 0.4 + volume * 0.3 + plan * 0.3).roundToInt().coerceIn(0, 100)
        }
        val workload = done7d + open.size
        val executionScore: Int? = if (todos.isEmpty()) null else {
            (done7d * 100 / workload.coerceAtLeast(1) - overdue.size * 8 - repeatedSkip.size * 5).coerceIn(0, 100)
        }
        val goalScore: Int? = if (goalState.active <= 0) null else {
            (90 - goalState.atRisk.size * 20 - if (goalState.nearestDeadlineDays in 0..2) 10 else 0).coerceIn(20, 100)
        }
        val rhythmScore: Int? = if (constraints.sleepHours <= 0.0) null else {
            (100 - abs(constraints.sleepHours - 8.0) * 20).roundToInt().coerceIn(0, 100)
        }
        val dims = LinkedHashMap<String, Int>()
        focusScore?.let { dims["专注"] = it }
        executionScore?.let { dims["执行"] = it }
        if (memoryWeightSum > 0) dims["记忆"] = memoryScore
        if (abilityWeightSum > 0) dims["能力"] = abilityScore
        goalScore?.let { dims["目标"] = it }
        rhythmScore?.let { dims["节律"] = it }
        val evalWeights = mapOf("专注" to 20, "执行" to 15, "记忆" to 25, "能力" to 25, "目标" to 5, "节律" to 10)
        var weightSum = 0
        var weighted = 0L
        dims.forEach { (k, v) ->
            val w = evalWeights[k] ?: 10
            weightSum += w
            weighted += w.toLong() * v
        }
        val overall = if (weightSum == 0) 0 else (weighted.toDouble() / weightSum).roundToInt()
        val evalLevel = when {
            weightSum < 25 -> "样本还少"
            overall >= 85 -> "全面发展"
            overall >= 70 -> "状态优秀"
            overall >= 55 -> "稳定成长"
            else -> "仍在积累"
        }
        val sortedDims = dims.entries.sortedByDescending { it.value }
        val evaluation = if (!hasMemorySources) base.evaluation else EvaluationStateJson(
            overallScore = overall, level = evalLevel, confidence = weightSum,
            dimensionScores = dims,
            highlights = sortedDims.take(2).map { "${it.key} ${it.value} 分" },
            weakSpots = sortedDims.takeLast(2).map { "${it.key} ${it.value} 分" },
            summary = "综合 $overall 分 · $evalLevel · 数据覆盖 $weightSum%"
        )

        return base.copy(
            goalState = goalState,
            todoState = todoState,
            focus = focus,
            performance = performance,
            ability = ability,
            constraints = constraints,
            memory = memory,
            evaluation = evaluation
        )
    }

    private suspend fun sleepHours(repo: SleepRepository?, fallback: Double): Double {
        if (repo == null) return fallback
        val closed = runCatching { repo.observeRecent(7).first() }
            .getOrDefault(emptyList())
            .firstOrNull { it.wakeAt != null && it.wakeAt > it.sleepAt } ?: return fallback
        val hours = (closed.wakeAt!! - closed.sleepAt) / 3_600_000.0
        return ((hours * 10).toLong() / 10.0).coerceIn(0.0, 24.0)
    }

    private suspend fun monthExpense(repo: BudgetRepository?, now: Long, fallback: Long): Long {
        if (repo == null) return fallback
        val (start, end) = BudgetCalc.monthRange(now)
        return runCatching {
            repo.observeEntries(start, end).first().filter { it.isExpense }.sumOf { it.amountCents }
        }.getOrDefault(fallback)
    }

    private fun actualMinutes(s: PomodoroSessionEntity): Int =
        (((s.endedAt ?: s.startedAt) - s.startedAt) / 60_000L).toInt().coerceAtLeast(0)

    private fun daysLeft(deadlineAt: Long, now: Long): Int =
        ((deadlineAt - now + DAY_MS - 1) / DAY_MS).toInt().coerceAtLeast(0)

    private fun hourOf(millis: Long): Int {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        return cal.get(java.util.Calendar.HOUR_OF_DAY)
    }
}
