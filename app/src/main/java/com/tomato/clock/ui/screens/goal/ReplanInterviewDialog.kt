package com.tomato.clock.ui.screens.goal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.describe
import com.tomato.clock.data.db.KnowledgePointEntity
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.clarify.ClarifyEngine
import com.tomato.clock.domain.clarify.ClarifyScene
import com.tomato.clock.domain.clarify.ClarifyState
import com.tomato.clock.domain.goal.GoalPlanAi
import com.tomato.clock.domain.goal.LocalReplan
import com.tomato.clock.domain.goal.MasteryDecay
import com.tomato.clock.domain.goal.ReplanCandidate
import com.tomato.clock.domain.goal.ReplanDraft
import com.tomato.clock.ui.components.GlassPillButton
import kotlinx.coroutines.launch

/**
 * 2026-12-27 v10 重新规划剩余 · AI 多轮追问：
 * AI 先判断「现有信息够不够」，不够就主动提问（A-D 选项 + E 其他），
 * 拿到回答后再重新生成待办并排序；AI 不可用时用本地规则追问与重排兜底。
 */
@Composable
fun ReplanInterviewDialog(
    goalId: Long,
    goalTitle: String,
    currentScore: Int,
    dailyMinutes: Int,
    deadlineAt: Long?,
    remaining: List<ReplanCandidate>,
    knowledge: List<KnowledgePointEntity>,
    onDismiss: () -> Unit,
    onApplied: (String) -> Unit
) {
    val container = LocalContext.current.appContainer
    val scope = rememberCoroutineScope()
    val engine = remember { ClarifyEngine(container.aiClient) }
    var state by remember { mutableStateOf(ClarifyState(scene = ClarifyScene.GOAL_REPLAN)) }
    var busy by remember { mutableStateOf(false) }
    var drafts by remember { mutableStateOf<List<ReplanDraft>?>(null) }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val now = remember { System.currentTimeMillis() }

    fun contextText(): String = buildString {
        appendLine("目标：$goalTitle（当前能力 $currentScore/100，每天 $dailyMinutes 分钟）")
        appendLine("未完成任务 ${remaining.size} 项：" + remaining.take(8).joinToString("；") {
            "${it.title}(${it.minutes}分钟)"
        })
        if (knowledge.isNotEmpty()) {
            appendLine("知识点掌握度：" + knowledge.take(8).joinToString("；") {
                "${it.name}=${MasteryDecay.effective(it.masteryScore, it.lastReviewedAt, now)}"
            })
        }
    }

    suspend fun generate() {
        busy = true
        error = null
        val daily = LocalReplan.dailyMinutesFrom(state.history, dailyMinutes)
        val kpPairs = knowledge.map {
            it.name to MasteryDecay.effective(it.masteryScore, it.lastReviewedAt, now)
        }
        val result = runCatching {
            GoalPlanAi(container.aiClient).replan(
                goalTitle = goalTitle,
                currentScore = currentScore,
                dailyMinutes = daily,
                deadlineAt = deadlineAt,
                remaining = remaining,
                knowledge = kpPairs,
                answers = state.history,
                now = now
            )
        }.getOrNull()
        if (result is AiResult.Success) {
            drafts = result.data.drafts
            note = result.data.note.ifBlank { "AI 已按你的回答重新安排" }
        } else {
            drafts = LocalReplan.draftsFromRemaining(remaining, daily)
            val reason = (result as? AiResult.Failure)?.describe() ?: "调用异常"
            note = "AI 暂时不可用（$reason），已按本地规则重排（每天 $daily 分钟）"
        }
        busy = false
    }

    suspend fun applyPlan() {
        val plan = drafts ?: return
        busy = true
        val nowMs = System.currentTimeMillis()
        val daily = LocalReplan.dailyMinutesFrom(state.history, dailyMinutes)
        // 1) 移除原有未完成任务（AI 已重新生成，不再叠加）
        remaining.forEach { runCatching { container.pomodoroContainer.todoRepository.remove(it.id) } }
        // 2) 写入新任务并按知识点名回链
        val kpByName = knowledge.associateBy { it.name }
        val planned = LocalReplan.toPlannedTodos(plan, nowMs)
        planned.forEach { todo ->
            val id = container.pomodoroContainer.todoRepository.addGoalTodo(
                goalId = goalId,
                title = todo.title,
                detail = "",
                minutes = todo.estimatedMinutes,
                startTime = todo.startAt,
                priority = todo.priority,
                now = nowMs
            )
            kpByName[todo.knowledgePoint]?.let {
                runCatching { container.pomodoroContainer.knowledgeRepository.linkTodo(id, it.id) }
            }
        }
        runCatching { container.pomodoroContainer.goalPlanRepository.updateDailyMinutes(goalId, daily, nowMs) }
        runCatching {
            container.pomodoroContainer.replanLogRepository.add(
                goalId = goalId,
                reason = "AI 追问 ${state.history.size} 问后重新生成（每天 $daily 分钟）",
                beforeCount = remaining.size,
                afterCount = planned.size,
                movedCount = planned.size,
                minutesBefore = remaining.sumOf { it.minutes },
                minutesAfter = planned.sumOf { it.estimatedMinutes },
                now = nowMs
            )
        }
        busy = false
        onApplied("已按你的回答重新生成 ${planned.size} 项任务（每天 $daily 分钟）")
    }

    // 首次进入：先让 AI 判断信息是否足够
    LaunchedEffect(Unit) {
        state = state.withDecision(engine.ask(ClarifyScene.GOAL_REPLAN, goalTitle, contextText(), state))
    }
    // 判断「足够 / 问满轮数」后自动生成
    LaunchedEffect(state.finished, state.round) {
        if (state.finished && drafts == null && !busy) generate()
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("重新规划剩余", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when {
                    busy -> Row(
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.padding(4.dp), strokeWidth = 2.dp)
                        Text(if (drafts == null) "AI 正在了解你的情况…" else "正在应用新计划…", fontSize = 13.sp)
                    }

                    drafts != null -> {
                        Text(note, fontSize = 12.5.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.primary)
                        drafts!!.groupBy { it.dayOffset }.toSortedMap().forEach { (day, items) ->
                            Text(
                                if (day == 0) "今天" else "第 ${day + 1} 天",
                                fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                            )
                            items.forEach { d ->
                                Text(
                                    "· ${d.title}（${d.minutes} 分钟${if (d.knowledgePoint.isNotBlank()) " · ${d.knowledgePoint}" else ""}）",
                                    fontSize = 12.sp, lineHeight = 18.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        error?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                    }

                    else -> {
                        Text(
                            "为了排得更合适，AI 想先确认几件事（可多轮追问）：",
                            fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        state.questions.forEach { q ->
                            Text(q.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            q.options.chunked(2).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    row.forEach { option ->
                                        GlassPillButton(
                                            text = "${option.key} ${option.label}",
                                            onClick = { state = state.select(q.id, option.label) },
                                            active = state.selected[q.id] == option.label,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                            if (q.allowCustom) {
                                val selectedText = state.selected[q.id].orEmpty()
                                val isOption = q.options.any { it.label == selectedText }
                                OutlinedTextField(
                                    value = if (isOption) "" else selectedText,
                                    onValueChange = { state = state.select(q.id, it) },
                                    placeholder = { Text("E 其他：也可以自己写", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                drafts != null -> TextButton(
                    enabled = !busy,
                    onClick = { scope.launch { applyPlan() } }
                ) { Text("应用新计划") }

                busy -> TextButton(onClick = {}, enabled = false) { Text("请稍候") }

                else -> TextButton(
                    enabled = state.allAnswered && !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            val committed = state.commitRound()
                            val decision = engine.ask(ClarifyScene.GOAL_REPLAN, goalTitle, contextText(), committed)
                            state = committed.withDecision(decision)
                            busy = false
                            // 若判定信息已足够 / 问满轮数，由上面的 LaunchedEffect 统一触发生成，避免重复调用 AI
                        }
                    }
                ) { Text("继续") }
            }
        },
        dismissButton = {
            if (drafts != null) {
                TextButton(onClick = {
                    drafts = null
                    note = ""
                    state = ClarifyState(scene = ClarifyScene.GOAL_REPLAN)
                    scope.launch {
                        state = state.withDecision(engine.ask(ClarifyScene.GOAL_REPLAN, goalTitle, contextText(), state))
                    }
                }) { Text("重新回答") }
            }
            TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") }
        }
    )
}
