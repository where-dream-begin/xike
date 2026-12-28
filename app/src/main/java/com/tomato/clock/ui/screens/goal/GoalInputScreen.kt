package com.tomato.clock.ui.screens.goal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.ai.describe
import com.tomato.clock.data.db.GoalEntity
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.goal.AbilityAssessment
import com.tomato.clock.domain.goal.ClarifyQuestion
import com.tomato.clock.domain.goal.GoalPlanAi
import com.tomato.clock.domain.goal.GoalHabitSchedule
import com.tomato.clock.domain.goal.GoalPlanDraft
import com.tomato.clock.domain.goal.GoalPlanner
import com.tomato.clock.domain.goal.ProbeAnswer
import com.tomato.clock.domain.goal.ProbeQuestion
import com.tomato.clock.ui.components.GlassButton
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassOutlineButton
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSectionHead
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.InkNotice
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 2026-12-27 目标向导（4 步，替代旧「自己填每日分钟 + 截止」表单）：
 * 1 目标 → 2 AI 递进式能力测评 → 3 总时长估算 + 用户确认每日范围/截止 → 4 知识点与每日任务预览落库。
 */
@Composable
fun GoalInputScreen(onClose: () -> Unit, prefillTodoId: Long = -1L) {
    val context = LocalContext.current
    val container = context.appContainer
    val scope = rememberCoroutineScope()
    val p = rememberGlassPalette()

    var step by remember { mutableStateOf(0) }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var questions by remember { mutableStateOf<List<ProbeQuestion>>(emptyList()) }
    val answers = remember { mutableStateListOf<String>() }
    var assessment by remember { mutableStateOf<AbilityAssessment?>(null) }
    var dailyText by remember { mutableStateOf("60") }
    var deadlineText by remember { mutableStateOf("") }
    // 0.4.6：目标 AI 的学习习惯时间问询（null = 尚未回答）
    var habitChoice by remember { mutableStateOf<Boolean?>(null) }
    var habitStart by remember { mutableStateOf("20:00") }
    var habitEnd by remember { mutableStateOf("21:00") }
    var draft by remember { mutableStateOf<GoalPlanDraft?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var aiUsed by remember { mutableStateOf(false) }
    // 2026-12-27：分阶段进度文案 + 可取消任务
    var progressText by remember { mutableStateOf("") }
    var planJob by remember { mutableStateOf<Job?>(null) }
    // 2026-12-27：对话式需求收集（AI 生成 A-D 选项 + E 其他自填）
    var clarifyQuestions by remember { mutableStateOf<List<ClarifyQuestion>>(emptyList()) }
    val clarifyChoices = remember { mutableStateListOf<Int>() }   // -1 未选；= options.size 表示「其他」
    val clarifyCustom = remember { mutableStateListOf<String>() }
    var clarifyLoading by remember { mutableStateOf(false) }
    var extraNotes by remember { mutableStateOf("") }
    // 2026-12-27 v10.2：AI 失败原因（额度/网络/Key），不再静默回退
    var aiNotice by remember { mutableStateOf<String?>(null) }

    suspend fun historyFacts(): String {
        val done = runCatching { container.pomodoroContainer.todoRepository.getByStatus(2) }
            .getOrDefault(emptyList()).takeLast(30)
        // 2026-12-27：时效衰减（7 天内 1.0 / 30 天内 0.7 / 更早 0.3）+ 与目标关键词相关性过滤
        val items = done.map {
            com.tomato.clock.domain.goal.GoalHistory.Item(
                title = it.title, subject = it.subject,
                minutes = it.estimatedMinutes,
                completedAt = it.completedAt ?: it.updatedAt
            )
        }
        return com.tomato.clock.domain.goal.GoalHistory
            .summarize(title.trim(), description.trim(), items, System.currentTimeMillis())
            .text
    }

    fun startProbe() {
        if (title.isBlank()) { error = "请先填写宏观目标标题"; return }
        error = null; loading = true
        scope.launch {
            val history = historyFacts()
            aiUsed = container.aiClient.isConfigured()
            val ai = if (aiUsed) GoalPlanAi(container.aiClient) else null
            questions = GoalPlanner.probe(title.trim(), description.trim(), history, ai)
            answers.clear()
            questions.forEach { answers.add("") }
            step = 1
            loading = false
        }
    }

    fun submitAssessment() {
        loading = true; error = null
        scope.launch {
            val history = historyFacts()
            val ai = if (aiUsed) GoalPlanAi(container.aiClient) else null
            val list = questions.mapIndexed { i, q -> ProbeAnswer(q.level, q.question, answers.getOrElse(i) { "" }) }
            val result = GoalPlanner.assess(title.trim(), description.trim(), list, history, ai)
            assessment = result
            // AI 给出的总时长 → 每日/截止建议（用户仍可在下一步调整）
            val daily = GoalPlanner.suggestDailyMinutes(result.estimatedTotalMinutes, System.currentTimeMillis(), null)
            dailyText = daily.toString()
            val deadline = GoalPlanner.suggestDeadline(result.estimatedTotalMinutes, daily, System.currentTimeMillis())
            deadlineText = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(deadline))
            step = 2
            loading = false
        }
    }

    fun buildPlan() {
        val a = assessment ?: return
        val daily = dailyText.toIntOrNull()
        if (daily == null || daily < 15) { error = "每日可投入至少 15 分钟"; return }
        val deadline = if (deadlineText.isBlank()) null else parseDeadline(deadlineText)
        if (deadlineText.isNotBlank() && deadline == null) { error = "截止格式应为 yyyy-MM-dd"; return }
        // 0.4.6：必须回答「是否想养成固定学习时间的习惯」；有固定时段则校验时段长度
        val wantHabit = habitChoice ?: run { error = "请先回答：是否期望养成固定学习时间的习惯？"; return }
        val startMinute = GoalHabitSchedule.parseClock(habitStart)
        val endMinute = GoalHabitSchedule.parseClock(habitEnd)
        if (wantHabit) {
            if (startMinute == null || endMinute == null) { error = "学习时段格式应为 HH:mm，例如 20:00 到 21:00"; return }
            GoalHabitSchedule.validate(true, startMinute, endMinute, daily)?.let { error = it; return }
        }
        error = null; loading = true; progressText = "准备开始规划…"
        planJob?.cancel()
        planJob = scope.launch {
            val ai = if (aiUsed) GoalPlanAi(container.aiClient) else null
            val now = System.currentTimeMillis()
            val result: GoalPlanDraft? = withTimeoutOrNull(300_000) {
                // 阶段 1：联网检索知识点与建议时长（失败自动回退）
                progressText = "① 联网检索权威大纲与知识点…"
                val research = GoalPlanner.research(
                    title.trim(), description.trim(), a,
                    if (aiUsed) container.webSearchClient else null, ai
                )
                // 阶段 2：整理知识点与建议学习时间
                progressText = "② 整理知识点与每个知识点的建议学习时长…"
                val total = maxOf(a.estimatedTotalMinutes, research.points.sumOf { it.suggestedMinutes })
                // 阶段 3：分层 + 项目式分配每日任务
                progressText = "③ 拆分目标并分配每日任务…"
                GoalPlanner.allocate(
                    title.trim(), description.trim(), a.copy(estimatedTotalMinutes = total),
                    daily, deadline, now, ai,
                    knowledge = research.points,
                    online = research.online,
                    knowledgeNote = research.note
                )
            }
            when {
                result == null -> {
                    error = "规划超过 5 分钟仍未完成，已自动停止。可重试，或在设置里降低检索/模型负担。"
                    progressText = ""
                }
                else -> {
                    draft = GoalHabitSchedule.apply(
                        result, wantHabit, startMinute ?: 0, endMinute ?: 0, now
                    )
                    step = 3
                    progressText = ""
                }
            }
            loading = false
            planJob = null
        }
    }

    fun askClarify() {
        if (title.isBlank()) { error = "请先填写宏观目标标题"; return }
        clarifyLoading = true; error = null; aiNotice = null
        scope.launch {
            aiUsed = container.aiClient.isConfigured()
            val ai = if (aiUsed) GoalPlanAi(container.aiClient) else null
            clarifyQuestions = GoalPlanner.clarify(title.trim(), description.trim(), ai) { failure ->
                aiNotice = "AI 暂时不可用：${failure.describe()}。已改用本地问题，回答后仍可继续规划。"
            }
            clarifyChoices.clear()
            clarifyCustom.clear()
            clarifyQuestions.forEach {
                clarifyChoices.add(-1)
                clarifyCustom.add("")
            }
            clarifyLoading = false
        }
    }

    fun applyClarify() {
        val letters = "ABCDE"
        val qa = clarifyQuestions.mapIndexedNotNull { i, q ->
            val choice = clarifyChoices.getOrElse(i) { -1 }
            if (choice < 0) return@mapIndexedNotNull null
            val answer = if (choice >= q.options.size) {
                val custom = clarifyCustom.getOrElse(i) { "" }.trim()
                if (custom.isBlank()) return@mapIndexedNotNull null
                "E. 其他：$custom"
            } else {
                "${letters.getOrElse(choice) { 'A' }}. ${q.options[choice]}"
            }
            "${q.question}\n答：$answer"
        }
        val extra = extraNotes.trim().let { if (it.isBlank()) "" else "补充意见：$it" }
        val merged = (qa + listOfNotNull(extra.ifBlank { null }))
        if (merged.isNotEmpty()) {
            description = listOf(description.trim(), merged.joinToString("\n"))
                .filter { it.isNotBlank() }.joinToString("\n")
        }
        clarifyQuestions = emptyList()
        clarifyChoices.clear()
        clarifyCustom.clear()
        extraNotes = ""
        startProbe()
    }

    fun confirmCreate() {
        val plan = draft ?: return
        val now = System.currentTimeMillis()
        scope.launch {
            val goalId = container.pomodoroContainer.goalRepository.createWithTodos(
                goal = GoalEntity(
                    title = title.trim(), description = description.trim(),
                    deadlineAt = plan.deadlineAt, priority = 2, status = 0,
                    createdAt = now, updatedAt = now
                ),
                todos = plan.todos.map { t ->
                    TodoEntity(
                        title = t.title,
                        subject = "",
                        detail = buildString {
                            if (t.subGoal.isNotBlank()) append("子目标：${t.subGoal}\n")
                            if (t.knowledgePoint.isNotBlank()) append("知识点：${t.knowledgePoint}\n")
                            if (t.project.isNotBlank()) append("项目：${t.project}")
                        }.trim(),
                        priority = t.priority,
                        estimatedMinutes = t.estimatedMinutes,
                        startTime = t.startAt,
                        deadlineAt = t.deadlineAt, startReminder = t.startReminder,
                        status = 0, aiGenerated = aiUsed, sortWeight = 0.0,
                        createdAt = now, updatedAt = now, completedAt = null
                    )
                }
            )
            if (goalId > 0) {
                container.pomodoroContainer.goalPlanRepository.save(goalId, plan, now)
                // 2026-12-27 v7：知识点独立落库，并按插入顺序把待办与知识点建立多对多关联
                val kpIds = runCatching {
                    container.pomodoroContainer.knowledgeRepository.seedForGoal(
                        goalId, title.trim(), plan.knowledgePoints, now
                    )
                }.getOrDefault(emptyMap())
                if (kpIds.isNotEmpty()) {
                    val created = runCatching {
                        container.pomodoroContainer.todoRepository.getByGoal(goalId)
                    }.getOrDefault(emptyList()).sortedBy { it.id }
                    created.zip(plan.todos).forEach { (todo, planned) ->
                        kpIds[planned.knowledgePoint]?.let { kpId ->
                            runCatching { container.pomodoroContainer.knowledgeRepository.linkTodo(todo.id, kpId) }
                        }
                    }
                }
                onClose()
            } else {
                error = "创建失败，请重试"
            }
        }
    }

    LaunchedEffect(prefillTodoId) {
        if (prefillTodoId > 0) {
            val todo = container.pomodoroContainer.todoRepository.get(prefillTodoId)
            if (todo != null) {
                title = todo.title
                description = if (todo.detail.isNotBlank()) todo.detail else "由待办「${todo.title}」拆解"
                startProbe()
            } else {
                error = "未找到要拆解的待办 #$prefillTodoId"
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        GlassTopbar(
            title = "新建目标",
            subtitle = when (step) {
                0 -> "第 1 / 4 步 · 写下目标"
                1 -> "第 2 / 4 步 · 能力测评"
                2 -> "第 3 / 4 步 · 确认节奏"
                else -> "第 4 / 4 步 · 每日计划"
            },
            onBack = onClose
        )
        StepIndicator(step)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (step) {
                0 -> {
                    StepGoal(title, description, { title = it }, { description = it })
                    // 2026-12-27 v10.2：AI 不可用原因放在问题上方，避免被长列表挤到屏幕外
                    aiNotice?.let { InkNotice(title = "AI 状态", text = it, kind = InkToneKind.Info) }
                    // 2026-12-27：AI 主动询问目标细节，回答后再追加用户自己的意见
                    when {
                        clarifyQuestions.isNotEmpty() ->
                            StepClarify(
                                title.trim(), clarifyQuestions, clarifyChoices, clarifyCustom,
                                extraNotes, { extraNotes = it }
                            )
                        clarifyLoading -> Unit
                        else -> Text(
                            "点「下一步」后，AI 会先针对你的目标主动提问；回答后还可以补充你自己的意见。",
                            fontSize = 12.sp, lineHeight = 19.sp,
                            color = rememberGlassPalette().muted
                        )
                    }
                }
                1 -> StepProbe(questions, answers)
                2 -> {
                    StepPace(assessment, dailyText, deadlineText, { dailyText = it }, { deadlineText = it })
                    StepHabitTime(
                        choice = habitChoice, start = habitStart, end = habitEnd, dailyText = dailyText,
                        onChoice = { habitChoice = it }, onStart = { habitStart = it }, onEnd = { habitEnd = it }
                    )
                }
                else -> StepPreview(draft)
            }
            error?.let { InkNotice(title = "提示", text = it, kind = InkToneKind.Warning) }

            if (loading || clarifyLoading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = p.accent)
                    Text(
                        progressText.ifBlank { if (clarifyLoading) "正在生成追问…" else "正在处理…" },
                        fontSize = 13.sp, color = p.muted, modifier = Modifier.weight(1f)
                    )
                    if (loading && planJob != null) {
                        GlassPillButton(
                            text = "取消",
                            onClick = {
                                planJob?.cancel()
                                planJob = null
                                loading = false
                                progressText = "已取消本次规划"
                            },
                            active = false
                        )
                    }
                }
            }

            when (step) {
                0 -> {
                    if (clarifyQuestions.isNotEmpty()) {
                        GlassButton(
                            text = "补充并开始能力测评",
                            onClick = { applyClarify() },
                            enabled = !loading && !clarifyLoading,
                            modifier = Modifier.fillMaxWidth()
                        )
                        GlassOutlineButton(
                            text = "跳过追问，直接测评",
                            onClick = { clarifyQuestions = emptyList(); startProbe() },
                            enabled = !loading && !clarifyLoading,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        GlassButton(
                            text = if (clarifyLoading) "AI 正在针对目标提问…" else if (loading) "生成测评题…" else "下一步：让 AI 确认目标",
                            onClick = { askClarify() },
                            enabled = !loading && !clarifyLoading,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                1 -> GlassButton(
                    text = if (loading) "评估中…" else "提交，估算我的水平",
                    onClick = { submitAssessment() }, enabled = !loading, modifier = Modifier.fillMaxWidth()
                )
                2 -> GlassButton(
                    text = if (loading) progressText.ifBlank { "联网检索并分配…" } else "检索知识点并生成计划",
                    onClick = { buildPlan() }, enabled = !loading, modifier = Modifier.fillMaxWidth()
                )
                else -> {
                    val plan = draft
                    GlassButton(
                        text = if (plan == null) "确认创建" else "确认创建（${plan.todos.size} 个待办）",
                        onClick = { confirmCreate() },
                        enabled = plan != null && !loading,
                        modifier = Modifier.fillMaxWidth()
                    )
                    GlassOutlineButton(
                        text = "返回调整节奏",
                        onClick = { step = 2 },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StepIndicator(step: Int) {
    val p = rememberGlassPalette()
    val labels = listOf("目标", "测评", "节奏", "计划")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        labels.forEachIndexed { i, label ->
            val active = i <= step
            Box(
                Modifier.size(if (i == step) 10.dp else 8.dp).clip(CircleShape)
                    .background(if (active) p.accent else p.chipFill)
            )
            Text(
                label, fontSize = 11.sp,
                color = if (i == step) p.text else p.muted,
                modifier = Modifier.padding(start = 5.dp, end = 10.dp),
                fontWeight = if (i == step) FontWeight.Bold else FontWeight.Normal
            )
            if (i < labels.lastIndex) {
                Box(Modifier.weight(1f).height(1.dp).background(p.chipBorder))
                Spacer(Modifier.padding(end = 6.dp))
            }
        }
    }
}

@Composable
private fun StepGoal(
    title: String, description: String,
    onTitle: (String) -> Unit, onDesc: (String) -> Unit
) {
    GlassSurface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("你想达成什么目标？", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("不用自己算每天多久、什么时候截止——AI 会先测你的水平，再和你一起定节奏。", fontSize = 12.sp, lineHeight = 20.sp)
            OutlinedTextField(
                value = title, onValueChange = onTitle, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp), label = { Text("宏观目标（必填）") }, singleLine = true
            )
            OutlinedTextField(
                value = description, onValueChange = onDesc, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp), label = { Text("补充说明 / 你的基础（可空）") }, minLines = 2
            )
        }
    }
}

@Composable
private fun StepClarify(
    goalTitle: String,
    questions: List<ClarifyQuestion>,
    choices: MutableList<Int>,
    customs: MutableList<String>,
    extraNotes: String,
    onExtraNotes: (String) -> Unit
) {
    val p = rememberGlassPalette()
    val letters = "ABCDE"
    GlassSurface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("AI 先了解你的目标", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(
                "这是 AI 针对「$goalTitle」主动提出的问题，选一个最贴近的选项；不合适就选「其他」自己写。",
                fontSize = 12.sp, color = p.muted
            )
            GlassHairline()
            questions.forEachIndexed { i, q ->
                val selected = choices.getOrElse(i) { -1 }
                Text(q.question, fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                q.options.forEachIndexed { j, option ->
                    GlassPillButton(
                        text = "${letters.getOrElse(j) { 'A' }}. $option",
                        onClick = { if (i < choices.size) choices[i] = j },
                        active = selected == j,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                GlassPillButton(
                    text = "E. 其他（自己填写）",
                    onClick = { if (i < choices.size) choices[i] = q.options.size },
                    active = selected >= 0 && selected >= q.options.size,
                    modifier = Modifier.fillMaxWidth()
                )
                if (selected >= q.options.size) {
                    OutlinedTextField(
                        value = customs.getOrElse(i) { "" },
                        onValueChange = { if (i < customs.size) customs[i] = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        label = { Text("请填写你的答案") },
                        singleLine = true
                    )
                }
                if (i < questions.lastIndex) GlassHairline()
            }
            GlassHairline()
            Text("你还想补充什么？（可选）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = extraNotes,
                onValueChange = onExtraNotes,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                label = { Text("你自己的意见 / 特殊要求 / 已掌握的内容") },
                minLines = 2
            )
        }
    }
}

@Composable
private fun StepProbe(questions: List<ProbeQuestion>, answers: MutableList<String>) {
    GlassSurface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("能力测评", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("题目会越来越难，按真实情况作答即可，答不上来也可以留空。", fontSize = 12.sp)
            GlassHairline()
            questions.forEachIndexed { i, q ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlassTag("难度 L${q.level}", if (q.level >= 4) InkToneKind.Warning else InkToneKind.Neutral)
                        if (q.hint.isNotBlank()) {
                            Text("  ${q.hint}", fontSize = 11.sp, color = rememberGlassPalette().muted)
                        }
                    }
                    Text(q.question, fontSize = 14.sp, lineHeight = 22.sp)
                    OutlinedTextField(
                        value = answers.getOrElse(i) { "" },
                        onValueChange = { if (i < answers.size) answers[i] = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        label = { Text("你的回答") },
                        minLines = 2
                    )
                }
            }
        }
    }
}

@Composable
private fun StepPace(
    assessment: AbilityAssessment?,
    dailyText: String,
    deadlineText: String,
    onDaily: (String) -> Unit,
    onDeadline: (String) -> Unit
) {
    val p = rememberGlassPalette()
    val a = assessment ?: return
    val daily = dailyText.toIntOrNull() ?: 60
    val total = a.estimatedTotalMinutes.coerceAtLeast(30)
    val days = ((total + daily - 1) / daily).coerceAtLeast(1)
    GlassSurface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("你的水平与差距", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassTag("当前 ${a.currentScore} 分", InkToneKind.Info)
                Text("→", fontSize = 14.sp, color = p.muted)
                GlassTag("目标 ${a.targetScore} 分", InkToneKind.Success)
            }
            Text(a.summary, fontSize = 13.sp, lineHeight = 21.sp)
            if (a.strengths.isNotEmpty()) {
                Text("优势：${a.strengths.joinToString("、")}", fontSize = 12.sp, color = p.muted)
            }
            if (a.gaps.isNotEmpty()) {
                Text("短板：${a.gaps.joinToString("、")}", fontSize = 12.sp, color = p.muted)
            }
            GlassHairline()
            Text("预计总投入约 $total 分钟（约 ${"%.1f".format(total / 60f)} 小时）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("按你每天能拿出的时间，大约 $days 天可以完成。", fontSize = 12.sp, color = p.muted)
            OutlinedTextField(
                value = dailyText,
                onValueChange = { onDaily(it.filter { c -> c.isDigit() }) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                label = { Text("每日可投入（分钟，≥15）") },
                singleLine = true
            )
            OutlinedTextField(
                value = deadlineText,
                onValueChange = onDeadline,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                label = { Text("截止日期 yyyy-MM-dd（可空）") },
                singleLine = true
            )
            if (days > 120) {
                Text("按当前节奏会超过 120 天，建议提高每日时长或放宽截止。", fontSize = 12.sp, color = p.accent)
            }
        }
    }
}

@Composable
private fun StepHabitTime(
    choice: Boolean?, start: String, end: String, dailyText: String,
    onChoice: (Boolean) -> Unit, onStart: (String) -> Unit, onEnd: (String) -> Unit
) {
    val p = rememberGlassPalette()
    val daily = dailyText.toIntOrNull() ?: 0
    val startMinute = GoalHabitSchedule.parseClock(start)
    val endMinute = GoalHabitSchedule.parseClock(end)
    val hint = if (choice == true && startMinute != null && endMinute != null) {
        GoalHabitSchedule.validate(true, startMinute, endMinute, daily)
    } else null
    GlassSurface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("学习习惯时间", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("你期望养成固定时间的学习习惯吗？", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                GlassPillButton(
                    text = "有，固定时段", onClick = { onChoice(true) }, active = choice == true,
                    modifier = Modifier.weight(1f)
                )
                GlassPillButton(
                    text = "没有，按当天待办", onClick = { onChoice(false) }, active = choice == false,
                    modifier = Modifier.weight(1f)
                )
            }
            when (choice) {
                true -> {
                    Text("每天把这个时段留给学习：待办会排进时段内，到开始时间提醒你。", fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = start, onValueChange = { onStart(it.take(5)) },
                            modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                            label = { Text("开始 HH:mm") }, singleLine = true
                        )
                        Text("至", color = p.muted)
                        OutlinedTextField(
                            value = end, onValueChange = { onEnd(it.take(5)) },
                            modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                            label = { Text("结束 HH:mm") }, singleLine = true
                        )
                    }
                    if (hint != null) Text(hint, fontSize = 12.sp, color = p.accent, lineHeight = 18.sp)
                }
                false -> Text(
                    "会设为当天的待办，不设具体时间提醒；当天 21:00 发「今日待办截止提醒」。",
                    fontSize = 12.sp, lineHeight = 19.sp, color = p.muted
                )
                null -> Text("请选择「有」或「没有」，AI 会按你的回答安排待办和提醒。", fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
            }
        }
    }
}

@Composable
private fun StepPreview(draft: GoalPlanDraft?) {
    val p = rememberGlassPalette()
    val plan = draft ?: return
    // 2026-12-27：知识点卡片（每个知识点的建议学习时间 + 来源/是否联网）
    if (plan.knowledgePoints.isNotEmpty()) {
        GlassSurface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassSectionHead("知识点与建议学习时间")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassTag(
                        if (plan.online) "已联网检索" else "未联网",
                        if (plan.online) InkToneKind.Success else InkToneKind.Warning
                    )
                    GlassTag("合计 ${plan.knowledgePoints.sumOf { it.suggestedMinutes }} 分钟", InkToneKind.Neutral)
                }
                if (plan.knowledgeNote.isNotBlank()) {
                    Text(plan.knowledgeNote, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                }
                GlassHairline()
                plan.knowledgePoints.forEachIndexed { i, kp ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Text("${i + 1}.", fontSize = 13.sp, color = p.accent, modifier = Modifier.padding(end = 6.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(kp.name, fontSize = 13.sp, lineHeight = 20.sp)
                            val sub = buildString {
                                if (kp.note.isNotBlank()) append(kp.note)
                                if (kp.source.isNotBlank()) {
                                    if (isNotEmpty()) append(" · ")
                                    append("来源：${kp.source}")
                                }
                            }
                            if (sub.isNotBlank()) Text(sub, fontSize = 11.sp, lineHeight = 17.sp, color = p.muted)
                        }
                        Text("${kp.suggestedMinutes}m", fontSize = 12.sp, color = p.text, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
    // 2026-12-27：分层拆解——子目标概览（任务按子目标分组）
    val subGoals = plan.todos.mapNotNull { it.subGoal.takeIf { s -> s.isNotBlank() } }.distinct()
    if (subGoals.isNotEmpty()) {
        GlassSurface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSectionHead("子目标（${subGoals.size}）")
                Text("目标被拆成递进的小阶段，每日任务都归属其中一个子目标。", fontSize = 11.5.sp, color = p.muted)
                GlassHairline()
                subGoals.forEachIndexed { i, sg ->
                    val items = plan.todos.filter { it.subGoal == sg }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}. $sg", fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                        GlassTag("${items.size} 项 · ${items.sumOf { it.estimatedMinutes }}m", InkToneKind.Neutral)
                    }
                }
            }
        }
    }
    GlassSurface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassSectionHead("每日计划预览")
            val firstScheduled = plan.todos.firstOrNull()
            Text(
                if (plan.todos.any { it.startReminder && it.deadlineAt == null } && firstScheduled?.startAt != null) {
                    "固定学习时段：每天 " + SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(firstScheduled.startAt)) + " 开始 · 到点提醒"
                } else "按日待办 · 不设具体时间提醒 · 当天 21:00 截止提醒",
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.accent
            )
            Text(plan.rationale, fontSize = 12.sp, lineHeight = 20.sp, color = p.muted)
            GlassHairline()
            plan.todos.groupBy { it.dayOffset }.toSortedMap().forEach { (offset, list) ->
                val date = list.firstOrNull()?.startAt?.let {
                    SimpleDateFormat("MM-dd EEE", Locale.CHINA).format(Date(it))
                } ?: "第 ${offset + 1} 天"
                val day = plan.days.firstOrNull { it.dayOffset == offset }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (offset == 0) "今天 · $date" else date,
                            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                            fontSize = 14.sp, color = p.text, modifier = Modifier.weight(1f)
                        )
                        GlassTag("${list.sumOf { it.estimatedMinutes }} 分钟", InkToneKind.Neutral)
                    }
                    if (day != null && day.milestone.isNotBlank()) {
                        Text("里程碑：${day.milestone}", fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                    }
                    list.groupBy { it.subGoal.ifBlank { "其他" } }.forEach { (sg, group) ->
                        if (sg != "其他") {
                            Text("· $sg", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                        }
                        group.forEach { t ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("·", color = p.accent)
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, fontSize = 13.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (t.knowledgePoint.isNotBlank()) {
                                            Text("知识点：${t.knowledgePoint}", fontSize = 11.sp, color = p.muted)
                                        }
                                        if (t.project.isNotBlank()) {
                                            GlassTag("项目", InkToneKind.Info)
                                        }
                                    }
                                    if (t.project.isNotBlank()) {
                                        Text("项目：${t.project}", fontSize = 11.sp, color = p.muted)
                                    }
                                }
                                val scheduleText = if (!t.startReminder && t.deadlineAt != null) "21:00 截止"
                                    else t.startAt?.let { SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(it)) }.orEmpty()
                                if (scheduleText.isNotBlank()) Text(scheduleText, fontSize = 11.sp, color = p.accent)
                                Text("${t.estimatedMinutes}m", fontSize = 11.sp, color = p.muted)
                            }
                        }
                    }
                    if (day != null && day.resources.isNotEmpty()) {
                        Text(
                            "资源：" + day.resources.joinToString("；"),
                            fontSize = 11.sp, lineHeight = 17.sp, color = p.muted
                        )
                    }
                    GlassHairline()
                }
            }
        }
    }
}

private fun parseDeadline(text: String): Long? {
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
    fmt.isLenient = false
    val date = try { fmt.parse(text.trim()) } catch (e: Exception) { return null } ?: return null
    val cal = Calendar.getInstance()
    cal.time = date
    cal.set(Calendar.HOUR_OF_DAY, 23)
    cal.set(Calendar.MINUTE, 59)
    cal.set(Calendar.SECOND, 59)
    cal.set(Calendar.MILLISECOND, 999)
    return cal.timeInMillis
}
