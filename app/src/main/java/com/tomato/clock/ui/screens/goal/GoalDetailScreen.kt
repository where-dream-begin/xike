package com.tomato.clock.ui.screens.goal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.data.repository.GoalPlanRepositoryImpl
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.goal.GoalPlanner
import com.tomato.clock.ui.components.GlassButton
import com.tomato.clock.ui.components.GlassOutlineButton
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.InkHairline
import com.tomato.clock.ui.components.InkNotice
import com.tomato.clock.ui.components.InkSectionHead
import com.tomato.clock.ui.components.InkTag
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.InkTopbar
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 020 T5 目标详情树：进度汇总 + 风险提示 + goal→父待办→叶子展开（每项状态/progressPercent）。
 */
@Composable
fun GoalDetailScreen(goalId: Long, onClose: () -> Unit, onOpenGoalChat: (Long) -> Unit = {}) {
    val container = LocalContext.current.appContainer
    val goals by container.pomodoroContainer.goalRepository.observeAll()
        .collectAsState(initial = emptyList())
    val todos by container.pomodoroContainer.todoRepository.observeTodos()
        .collectAsState(initial = emptyList())
    val goal = goals.find { it.id == goalId }
    val plan by container.pomodoroContainer.goalPlanRepository.observe(goalId)
        .collectAsState(initial = null)
    // 2026-12-27 v7：知识点掌握度 / 重排日志
    val knowledgePoints by container.pomodoroContainer.knowledgeRepository.observeByGoal(goalId)
        .collectAsState(initial = emptyList<com.tomato.clock.data.db.KnowledgePointEntity>())
    val replanLogs by container.pomodoroContainer.replanLogRepository.observe(goalId)
        .collectAsState(initial = emptyList<com.tomato.clock.data.db.ReplanLogEntity>())
    var pendingReplan by remember { mutableStateOf<PendingReplan?>(null) }
    var selfTestNotice by remember { mutableStateOf<String?>(null) }
    // 2026-12-27 v9：自测客观项 + 重排人话解释
    var pendingSelf by remember { mutableStateOf<com.tomato.clock.domain.goal.MasteryFeedback.SelfReport?>(null) }
    var replanExplanation by remember { mutableStateOf<String?>(null) }
    var explaining by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var replanNotice by remember { mutableStateOf<String?>(null) }
    var replanning by remember { mutableStateOf(false) }
    // 2026-12-27 v10：AI 追问式重排
    var showReplanInterview by remember { mutableStateOf(false) }
    var refining by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    // 2026-12-27：planJson v2 的每日资源与里程碑
    val planDays = remember(plan?.planJson, plan?.planVersion) {
        plan?.let { GoalPlanRepositoryImpl.decodeDays(it.planJson, it.planVersion) }.orEmpty()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        InkTopbar(title = goal?.title ?: "目标详情", onBack = onClose)
        if (goal == null) {
            Text(
                text = "目标不存在或已删除", fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)
            )
        } else {
            val goalTodos = todos.filter { it.goalId == goal.id }
            val childParents = goalTodos.mapNotNull { it.parentId }.toSet()
            val leaves = goalTodos.filter { it.id !in childParents }
            val doneLeaves = leaves.count { it.status == 2 }
            val pct = if (leaves.isEmpty()) 0 else doneLeaves * 100 / leaves.size
            // 按期=已完成且在计划结束（startTime+estimated）之前；逾期=未完成且已过计划结束
            val onTime = leaves.count { leaf ->
                leaf.status == 2 && leaf.completedAt != null && leaf.startTime != null &&
                    leaf.completedAt!! <= leaf.startTime + leaf.estimatedMinutes * 60_000L
            }
            val overdue = leaves.count { leaf ->
                (leaf.status == 0 || leaf.status == 1) && leaf.startTime != null &&
                    now > leaf.startTime + leaf.estimatedMinutes * 60_000L
            }
            // 2026-12-27 v7：重排统一入口——写回时间 + 记录原因，让用户可追溯
            suspend fun applyReplan(
                moves: Map<Long, Long>,
                reason: String,
                moved: Int,
                total: Int
            ) {
                val nowMs = System.currentTimeMillis()
                moves.forEach { (id, start) ->
                    container.pomodoroContainer.todoRepository.reschedule(id, start, nowMs)
                }
                runCatching {
                    container.pomodoroContainer.replanLogRepository.add(
                        goalId = goal.id,
                        reason = reason,
                        beforeCount = total,
                        afterCount = total,
                        movedCount = moved,
                        minutesBefore = goalTodos.sumOf { it.estimatedMinutes },
                        minutesAfter = goalTodos.sumOf { it.estimatedMinutes },
                        now = nowMs
                    )
                }
                replanNotice = "$reason（移动 $moved 项）"
            }

            // 2026-12-27 v8：掌握度按遗忘曲线时间衰减；重排时薄弱/久未复习的知识点优先前置
            val effectiveById = knowledgePoints.associate { kp ->
                kp.id to com.tomato.clock.domain.goal.MasteryDecay
                    .effective(kp.masteryScore, kp.lastReviewedAt, now)
            }
            suspend fun reviewPriority(todoId: Long, links: Map<Long, List<Long>>): Int {
                val ids = links[todoId].orEmpty()
                if (ids.isEmpty()) return 100
                return ids.mapNotNull { effectiveById[it] }.minOrNull() ?: 100
            }
            suspend fun linksByTodo(): Map<Long, List<Long>> =
                runCatching { container.pomodoroContainer.knowledgeRepository.linksForGoal(goal.id) }
                    .getOrDefault(emptyMap())

            // 2026-12-27 v9：前置依赖是硬约束——前置知识点未完成的待办不会被排到前面
            suspend fun dependencyOrder(
                prioritized: List<com.tomato.clock.data.db.TodoEntity>,
                links: Map<Long, List<Long>>
            ): List<com.tomato.clock.data.db.TodoEntity> {
                if (prioritized.isEmpty()) return prioritized
                val prereq = runCatching {
                    container.pomodoroContainer.knowledgeRepository.prerequisites(goal.id)
                }.getOrDefault(emptyMap())
                val byId = prioritized.associateBy { it.id }
                return com.tomato.clock.domain.goal.KnowledgeGraph
                    .orderTodos(prioritized.map { it.id }, links, prereq)
                    .mapNotNull { byId[it] }
            }

            // 2026-12-27：动态日程——打开目标时若存在过期未完成任务，按当前能力与每日预算重排；
            // 变更幅度 ≥30% 时先询问用户，避免计划被静默改掉
            var autoReplanned by remember(goalId) { mutableStateOf(false) }
            LaunchedEffect(goal.id, plan?.updatedAt, goalTodos.size) {
                if (!autoReplanned && plan != null && goal.status == 0) {
                    val remaining = goalTodos.filter {
                        (it.status == 0 || it.status == 1) && it.startTime != null &&
                            it.startTime!! < GoalPlanner.startOfDay(now)
                    }
                    if (remaining.isNotEmpty()) {
                        val daily = plan!!.dailyMinutes
                        val links = linksByTodo()
                        val priorities = remaining.associate { it.id to reviewPriority(it.id, links) }
                        val ordered = dependencyOrder(
                            remaining.sortedWith(
                                compareBy({ priorities[it.id] ?: 100 }, { it.startTime ?: Long.MAX_VALUE })
                            ),
                            links
                        )
                        val map = GoalPlanner.replanRemaining(
                            ordered.map { it.id to it.estimatedMinutes },
                            daily, goal.deadlineAt, now
                        )
                        val moved = map.count { (id, start) ->
                            remaining.firstOrNull { it.id == id }?.startTime != start
                        }
                        val ratio = moved * 100 / remaining.size
                        val reason = "打开目标自动重排（能力 ${plan!!.currentScore} 分 / 每天 $daily 分钟 · 薄弱知识点优先）"
                        if (remaining.size >= 3 && ratio >= 30) {
                            pendingReplan = PendingReplan(
                                moves = map,
                                reason = reason,
                                moved = moved,
                                total = remaining.size,
                                ratio = ratio
                            )
                        } else {
                            applyReplan(map, reason, moved, remaining.size)
                        }
                    }
                    autoReplanned = true
                }
            }
            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                // —— 进度汇总（020 §1 C3）——
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "$pct",
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black,
                        fontSize = 48.sp, color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "%", fontSize = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp, start = 2.dp)
                    )
                    Text(
                        text = "  已完成叶子 $doneLeaves/${leaves.size} · 按期 $onTime · 逾期 $overdue",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
                Text(
                    text = goal.deadlineAt?.let { "截止 " + SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(it)) } ?: "无明确截止",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // 2026-12-27：能力评估与每日节奏（来自 goal_plans）
                plan?.let { pl ->
                    Row(
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        GlassTag("当前能力 ${pl.currentScore} 分", InkToneKind.Info)
                        GlassTag("目标 ${pl.targetScore} 分", InkToneKind.Success)
                        GlassTag("每日 ${pl.dailyMinutes} 分钟", InkToneKind.Neutral)
                    }
                    Text(
                        text = pl.summary,
                        fontSize = 12.sp, lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    // 2026-12-27：今日里程碑与推荐资源（来自 AI 结构化输出）
                    val todayPlan = planDays.firstOrNull { it.dateAt == GoalPlanner.startOfDay(now) }
                    if (todayPlan != null && (todayPlan.milestone.isNotBlank() || todayPlan.resources.isNotEmpty())) {
                        Column(Modifier.padding(top = 8.dp)) {
                            if (todayPlan.milestone.isNotBlank()) {
                                Text("今日里程碑：${todayPlan.milestone}", fontSize = 12.sp, lineHeight = 19.sp)
                            }
                            if (todayPlan.resources.isNotEmpty()) {
                                Text(
                                    "推荐资源：${todayPlan.resources.joinToString("；")}",
                                    fontSize = 11.sp, lineHeight = 17.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "目标级 AI · 可索引本目标全部待办与资料",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    GlassPillButton(
                        text = "目标 AI 对话",
                        onClick = { onOpenGoalChat(goal.id) },
                        leadingGlyph = "✦"
                    )
                }
                // —— 风险提示 ——
                val pastDeadline = goal.deadlineAt != null && goal.status == 0 && now > goal.deadlineAt!!
                if (pastDeadline) {
                    InkNotice(title = "已过截止", text = "目标已超过截止日期，建议拆小或改期", kind = InkToneKind.Warning)
                }
                if (overdue > 0) {
                    InkNotice(
                        title = "连续未达标",
                        text = "$overdue 项子待办已过计划时间未完成",
                        kind = InkToneKind.Warning
                    )
                }
                if (goal.deadlineAt != null && goalTodos.isNotEmpty() && !pastDeadline) {
                    val total = goal.deadlineAt!! - now
                    val elapsedPct = if (total + 0 <= 0) 100 else {
                        val all = goal.deadlineAt!! - (goalTodos.minOfOrNull { it.createdAt } ?: now)
                        if (all <= 0) 0 else ((all - total) * 100 / all).toInt().coerceIn(0, 100)
                    }
                    if (elapsedPct > pct + 10) {
                        InkNotice(
                            title = "进度落后",
                            text = "时间已过 $elapsedPct%，完成度仅 $pct%",
                            kind = InkToneKind.Info
                        )
                    }
                }
                // —— 2026-12-27：目标日历（一直显示到截止/完成）+ 动态重排 ——
                InkSectionHead(
                    title = "目标日历",
                    trailing = {
                        // 2026-12-27 v10：先多轮追问，再由 AI 重新生成待办并排序
                        GlassPillButton(
                            text = "重新规划剩余",
                            onClick = { showReplanInterview = true }
                        )
                    }
                )
                GoalCalendar(goalTodos, goal.deadlineAt, now)
                replanNotice?.let {
                    InkNotice(title = "已重排", text = it, kind = InkToneKind.Success)
                }
                // 2026-12-27：滚动规划——只细化未来 7 天，执行后再滚动安排更远的任务
                GlassOutlineButton(
                    text = if (refining) "细化中…" else "滚动细化未来 7 天",
                    onClick = {
                        if (refining) return@GlassOutlineButton
                        refining = true
                        scope.launch {
                            val daily = plan?.dailyMinutes ?: 60
                            val todayBase = GoalPlanner.startOfDay(System.currentTimeMillis())
                            val horizon = todayBase + 7 * GoalPlanner.DAY_MS
                            val window = goalTodos.filter {
                                (it.status == 0 || it.status == 1) && it.startTime != null && it.startTime!! < horizon
                            }
                            if (window.isEmpty()) {
                                replanNotice = "未来 7 天没有需要细化的任务"
                            } else {
                                val links = linksByTodo()
                                val priorities = window.associate { it.id to reviewPriority(it.id, links) }
                                val ordered = dependencyOrder(
                                    window.sortedWith(
                                        compareBy(
                                            { priorities[it.id] ?: 100 },
                                            { it.startTime ?: Long.MAX_VALUE }
                                        )
                                    ),
                                    links
                                )
                                val map = GoalPlanner.replanRemaining(
                                    ordered.map { it.id to it.estimatedMinutes },
                                    daily,
                                    minOf(goal.deadlineAt ?: horizon, horizon),
                                    System.currentTimeMillis()
                                )
                                val moved = map.count { (id, start) ->
                                    window.firstOrNull { it.id == id }?.startTime != start
                                }
                                applyReplan(
                                    map,
                                    "滚动规划：只细化未来 7 天（每天 $daily 分钟）",
                                    moved,
                                    window.size
                                )
                            }
                            refining = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
                Text(
                    "不必一次性排到底：先细化近 7 天，完成后再滚动安排后面的任务。",
                    fontSize = 11.sp, lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )

                // —— 树 ——
                InkSectionHead(title = "子待办（${goalTodos.size}）")
                if (goalTodos.isEmpty()) {
                    Text(
                        text = "尚无子待办：新建目标时由 AI 拆解生成", fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val tops = goalTodos.filter { it.parentId == null }
                val childrenBy = goalTodos.filter { it.parentId != null }.groupBy { it.parentId }
                tops.forEach { top ->
                    TodoNodeRow(top, now)
                    childrenBy[top.id]?.forEach { child ->
                        Box(Modifier.padding(start = 24.dp)) { TodoNodeRow(child, now) }
                    }
                    InkHairline()
                }

                // —— 2026-12-27 v8：知识点掌握度（按遗忘曲线折算为「当前有效掌握度」）——
                InkSectionHead(title = "知识点掌握度（${knowledgePoints.size}）")
                Text(
                    "掌握度按最近复习时间做时间衰减：越久没碰，有效掌握度越低，重排时会优先安排复习。",
                    fontSize = 11.sp, lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                if (knowledgePoints.isEmpty()) {
                    Text(
                        text = "本目标还没有独立知识点（0.1.5 之前创建的目标）。重新规划后可生成。",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    knowledgePoints.forEach { kp ->
                        val effective = com.tomato.clock.domain.goal.MasteryDecay
                            .effective(kp.masteryScore, kp.lastReviewedAt, now)
                        val decayed = com.tomato.clock.domain.goal.MasteryDecay
                            .isDecayed(kp.masteryScore, effective)
                        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    kp.name, fontSize = 13.sp, maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                InkTag("建议 ${kp.estimatedMinutes}m")
                                Box(Modifier.padding(start = 6.dp)) {
                                    InkTag(
                                        when {
                                            effective < 40 -> "薄弱 $effective"
                                            effective < 70 -> "一般 $effective"
                                            else -> "已掌握 $effective"
                                        } + if (decayed) "（原 ${kp.masteryScore}）" else "",
                                        kind = when {
                                            effective < 40 -> InkToneKind.Warning
                                            effective < 70 -> InkToneKind.Info
                                            else -> InkToneKind.Success
                                        }
                                    )
                                }
                            }
                            Box(
                                Modifier.fillMaxWidth().padding(top = 4.dp).height(4.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(fraction = effective / 100f).height(4.dp)
                                        .background(
                                            if (effective < 40) MaterialTheme.colorScheme.error
                                            else MaterialTheme.colorScheme.primary,
                                            RoundedCornerShape(50)
                                        )
                                )
                            }
                        }
                    }
                }

                // —— 2026-12-27 v7：今日快速自测（取「有效掌握度」最低的知识点）——
                val focusKp = knowledgePoints.minByOrNull {
                    com.tomato.clock.domain.goal.MasteryDecay
                        .effective(it.masteryScore, it.lastReviewedAt, now)
                }
                if (goal.status == 0 && focusKp != null) {
                    InkSectionHead(title = "今日快速自测")
                    GlassSurface(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                "先别翻书：用自己的话讲讲「${focusKp.name}」，并举一个例子。然后如实选择掌握程度。",
                                fontSize = 13.sp, lineHeight = 21.sp
                            )
                            Row(
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 10.dp)
                            ) {
                                listOf(
                                    com.tomato.clock.domain.goal.MasteryFeedback.SelfReport.PROFICIENT,
                                    com.tomato.clock.domain.goal.MasteryFeedback.SelfReport.AVERAGE,
                                    com.tomato.clock.domain.goal.MasteryFeedback.SelfReport.WEAK
                                ).forEach { self ->
                                    GlassPillButton(
                                        text = self.label,
                                        onClick = { pendingSelf = self },
                                        active = pendingSelf == self
                                    )
                                }
                            }
                            // 2026-12-27 v9：客观校准——自评之后再看「口述题结果」，两者合并才回写
                            pendingSelf?.let { self ->
                                Text(
                                    "刚才的口述题，实际结果如何？",
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 10.dp)
                                )
                                Row(
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 6.dp)
                                ) {
                                    listOf(
                                        com.tomato.clock.domain.goal.MasteryFeedback.AnswerResult.CORRECT,
                                        com.tomato.clock.domain.goal.MasteryFeedback.AnswerResult.WRONG,
                                        com.tomato.clock.domain.goal.MasteryFeedback.AnswerResult.SKIPPED
                                    ).forEach { result ->
                                        GlassPillButton(
                                            text = result.label,
                                            onClick = {
                                                scope.launch {
                                                    val nowMs = System.currentTimeMillis()
                                                    val delta = com.tomato.clock.domain.goal.MasteryFeedback
                                                        .fromSelfTest(self, result)
                                                    val abilityDelta = com.tomato.clock.domain.goal.MasteryFeedback
                                                        .abilityFromSelfTest(self, result)
                                                    val score = container.pomodoroContainer.knowledgeRepository
                                                        .addMastery(focusKp.id, delta, nowMs)
                                                    plan?.let { pl ->
                                                        container.pomodoroContainer.goalPlanRepository.updateAbility(
                                                            goal.id,
                                                            (pl.currentScore + abilityDelta).coerceIn(0, 100),
                                                            "自测「${focusKp.name}」${self.label}·${result.label} → 掌握度 $score",
                                                            nowMs
                                                        )
                                                    }
                                                    selfTestNotice =
                                                        "已记录：「${focusKp.name}」${self.label}·${result.label}，掌握度 $score（自评 + 客观校准 ${if (delta >= 0) "+" else ""}$delta）"
                                                    pendingSelf = null
                                                }
                                            },
                                            active = false
                                        )
                                    }
                                }
                            }
                            selfTestNotice?.let {
                                Text(
                                    it, fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                    }
                }

                // —— 2026-12-27 v7：重排记录（为什么计划变了）——
                InkSectionHead(title = "重排记录")
                if (replanLogs.isEmpty()) {
                    Text(
                        "暂无重排记录。自动/手动重排都会记录原因与移动数量。",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    replanLogs.take(5).forEach { log ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Text(
                                SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(log.at)) +
                                    " · 移动 ${log.movedCount}/${log.beforeCount} 项",
                                fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                log.reason, fontSize = 11.5.sp, lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    // 2026-12-27 v9：把结构化原因翻成一句人话（AI 失败用本地模板）
                    GlassOutlineButton(
                        text = if (explaining) "解释中…" else "用一句话解释",
                        onClick = {
                            if (explaining) return@GlassOutlineButton
                            explaining = true
                            scope.launch {
                                val lines = replanLogs.take(5).map { log ->
                                    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(log.at)) +
                                        " 移动 ${log.movedCount}/${log.beforeCount} 项：" + log.reason
                                }
                                replanExplanation = com.tomato.clock.domain.goal.ReplanExplainer(container.aiClient)
                                    .explain(lines)
                                explaining = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    )
                    replanExplanation?.let {
                        Text(
                            it, fontSize = 12.5.sp, lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }

                // —— 2026-12-27 v7：归档（保留学习轨迹，不进删除）——
                if (goal.status == 0 || goal.status == 3) {
                    GlassOutlineButton(
                        text = if (goal.status == 3) "恢复为进行中" else "归档目标（保留学习轨迹）",
                        onClick = {
                            scope.launch {
                                container.pomodoroContainer.goalRepository.changeStatus(
                                    goal.id, if (goal.status == 3) 0 else 3, System.currentTimeMillis()
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                    )
                }

                // 2026-12-27：删除目标（二次确认 + 5 秒等待）
                GlassOutlineButton(
                    text = "删除目标",
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                )
            }

            // 2026-12-27 v7：大幅重排先征求用户同意
            pendingReplan?.let { pending ->
                AlertDialog(
                    onDismissRequest = { pendingReplan = null },
                    title = { Text("计划有较大变化", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
                    text = {
                        Text(
                            "${pending.reason}\n\n将有 ${pending.moved}/${pending.total} 项任务换天（${pending.ratio}%）。" +
                                "是否应用新的安排？选择保留则维持原计划。",
                            fontSize = 13.sp, lineHeight = 20.sp
                        )
                    },
                    confirmButton = {
                        Button(onClick = {
                            val p = pending
                            pendingReplan = null
                            scope.launch { applyReplan(p.moves, p.reason, p.moved, p.total) }
                        }) { Text("应用新安排") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            pendingReplan = null
                            replanNotice = "已保留原计划（未应用 ${pending.moved} 项调整）"
                        }) { Text("保留原计划") }
                    }
                )
            }

            // 2026-12-27 v10：AI 多轮追问后重新生成待办
            if (showReplanInterview) {
                ReplanInterviewDialog(
                    goalId = goal.id,
                    goalTitle = goal.title,
                    currentScore = plan?.currentScore ?: 50,
                    dailyMinutes = plan?.dailyMinutes ?: 60,
                    deadlineAt = goal.deadlineAt,
                    remaining = goalTodos
                        .filter { it.status == 0 || it.status == 1 }
                        .map { com.tomato.clock.domain.goal.ReplanCandidate(it.id, it.title, it.estimatedMinutes) },
                    knowledge = knowledgePoints,
                    onDismiss = { showReplanInterview = false },
                    onApplied = { message ->
                        showReplanInterview = false
                        replanNotice = message
                    }
                )
            }

            if (showDeleteDialog) {
                GoalDeleteDialog(
                    goalTitle = goal.title,
                    todoCount = goalTodos.size,
                    onDismiss = { showDeleteDialog = false },
                    onConfirm = {
                        showDeleteDialog = false
                        scope.launch {
                            container.pomodoroContainer.goalRepository.remove(goal.id)
                            onClose()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun TodoNodeRow(todo: com.tomato.clock.data.db.TodoEntity, now: Long) {    val done = todo.status == 2
    // 2026-12-27：detail 里按行存了「子目标/知识点/项目」，这里解析出来用于标签展示
    val subGoal = todo.detail.lineSequence()
        .firstOrNull { it.trim().startsWith("子目标：") }?.substringAfter("子目标：")?.trim().orEmpty()
    val project = todo.detail.lineSequence()
        .firstOrNull { it.trim().startsWith("项目：") }?.substringAfter("项目：")?.trim().orEmpty()
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(18.dp)
                .border(1.5.dp, MaterialTheme.colorScheme.onBackground, RoundedCornerShape(2.dp))
                .background(if (done) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.surface, RoundedCornerShape(2.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (done) {
                Icon(
                    Icons.Filled.Check, contentDescription = "已完成",
                    tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(14.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
            Text(
                text = todo.title, fontSize = 15.sp,
                color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onBackground
            )
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                InkTag(
                    text = when (todo.status) {
                        1 -> "进行中"
                        2 -> "已完成"
                        3 -> "已取消"
                        4 -> "已过期"
                        else -> "待办"
                    },
                    kind = when (todo.status) {
                        2 -> InkToneKind.Success
                        1 -> InkToneKind.Accent
                        4 -> InkToneKind.Warning
                        else -> InkToneKind.Neutral
                    }
                )
                InkTag("${todo.estimatedMinutes} 分钟")
                if (todo.progressPercent > 0) {
                    InkTag("进度 ${todo.progressPercent}%", kind = InkToneKind.Info)
                }
                if (project.isNotBlank()) {
                    InkTag("项目", kind = InkToneKind.Info)
                }
            }
            if (subGoal.isNotBlank()) {
                Text(
                    "子目标：$subGoal", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/** 2026-12-27 v7：待确认的大幅重排（≥30% 任务换天） */
private data class PendingReplan(
    val moves: Map<Long, Long>,
    val reason: String,
    val moved: Int,
    val total: Int,
    val ratio: Int
)