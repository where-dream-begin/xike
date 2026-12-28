package com.tomato.clock.ui.screens.goal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.di.appContainer
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.InkSegmented
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 020 T5 目标列表：进行中/已完成/已放弃 + 叶子完成进度 */
@Composable
fun GoalListScreen(
    onClose: () -> Unit,
    onOpenDetail: (Long) -> Unit,
    onNewGoal: () -> Unit
) {
    val container = LocalContext.current.appContainer
    val goals by container.pomodoroContainer.goalRepository.observeAll()
        .collectAsState(initial = emptyList())
    val todos by container.pomodoroContainer.todoRepository.observeTodos()
        .collectAsState(initial = emptyList())
    var tab by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var deleteTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val scope = rememberCoroutineScope()
    val filtered = goals.filter { it.status == tab }
    val p = rememberGlassPalette()
    // 2026-12-27 v9：学习周报（纯展示层，数据来自已有完成率/时长/掌握度/重排日志）
    var reportBusy by remember { mutableStateOf(false) }
    var reportText by remember { mutableStateOf<String?>(null) }
    var reportSaved by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        GlassTopbar(
            title = "目标",
            subtitle = "进行中 / 已完成 / 已放弃",
            onBack = onClose,
            trailing = { GlassPillButton(text = "新建", onClick = onNewGoal, leadingGlyph = "＋") }
        )
        Box(Modifier.padding(horizontal = 14.dp)) {
            InkSegmented(options = listOf("进行中", "已完成", "已放弃", "已归档"), selected = tab, onSelect = { tab = it })
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("学习轨迹", fontSize = 12.sp, color = p.muted, modifier = Modifier.weight(1f))
            GlassPillButton(
                text = if (reportBusy) "汇总中…" else "本周周报",
                onClick = {
                    if (reportBusy) return@GlassPillButton
                    reportBusy = true
                    reportSaved = null
                    scope.launch {
                        reportText = buildWeeklyReport(container)
                        reportBusy = false
                    }
                }
            )
        }
        if (filtered.isEmpty()) {
            Text(
                text = when (tab) {
                    0 -> "还没有进行中的目标，点右上角「新建」"
                    3 -> "暂无归档目标（目标详情里可归档并保留学习轨迹）"
                    else -> "暂无记录"
                },
                fontSize = 13.sp,
                color = p.muted,
                modifier = Modifier.padding(16.dp)
            )
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(filtered, key = { it.id }) { goal ->
                val goalTodos = todos.filter { it.goalId == goal.id }
                val childParents = goalTodos.mapNotNull { it.parentId }.toSet()
                val leaves = goalTodos.filter { it.id !in childParents }
                val done = leaves.count { it.status == 2 }
                val pct = if (leaves.isEmpty()) 0 else done * 100 / leaves.size
                val now = System.currentTimeMillis()
                val todayStart = startOfDayLocal(now)
                val todayPending = goalTodos.count {
                    it.status != 2 && it.status != 3 && it.startTime != null &&
                        it.startTime!! in todayStart until todayStart + 86_400_000L
                }
                val isExpanded = goal.id in expanded
                GlassSurface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                        .clickable {
                            expanded = if (isExpanded) expanded - goal.id else expanded + goal.id
                        },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = goal.title,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                modifier = Modifier.weight(1f)
                            )
                            GlassTag(
                                text = when (goal.status) {
                                    1 -> "已完成"; 2 -> "已放弃"; 3 -> "已归档"; else -> "进行中"
                                },
                                kind = when (goal.status) {
                                    1 -> InkToneKind.Success
                                    2 -> InkToneKind.Neutral
                                    3 -> InkToneKind.Info
                                    else -> InkToneKind.Accent
                                }
                            )
                        }
                        Text(
                            text = goal.deadlineAt?.let { "截止 " + SimpleDateFormat("MM-dd", Locale.CHINA).format(Date(it)) } ?: "无明确截止",
                            fontSize = 12.sp,
                            color = p.muted,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.weight(1f).height(6.dp).padding(top = 8.dp)
                                    .background(p.chipFill, RoundedCornerShape(50))
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(fraction = pct / 100f).height(6.dp)
                                        .background(p.accent, RoundedCornerShape(50))
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                            Text(
                                text = "已完成 $done/${leaves.size} 项 · $pct%",
                                fontSize = 12.sp, color = p.muted, modifier = Modifier.weight(1f)
                            )
                            if (goal.status == 0 && todayPending > 0) {
                                GlassTag("今日待完成 $todayPending", InkToneKind.Warning)
                            }
                            Text(
                                if (isExpanded) "  收起日历" else "  展开日历",
                                fontSize = 11.sp, color = p.accent
                            )
                            // 2026-12-27：删除目标（二次确认 + 5 秒等待）
                            IconButton(onClick = { deleteTarget = goal.id to goal.title }) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "删除目标",
                                    tint = p.muted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (isExpanded) {
                            GlassHairline()
                            Spacer(Modifier.height(6.dp))
                            GoalCalendar(goalTodos, goal.deadlineAt, now)
                            GlassPillButton(
                                text = "查看目标详情",
                                onClick = { onOpenDetail(goal.id) },
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // 2026-12-27：删除目标确认（5 秒等待，避免误触）
    deleteTarget?.let { (id, title) ->
        GoalDeleteDialog(
            goalTitle = title,
            todoCount = todos.count { it.goalId == id },
            onDismiss = { deleteTarget = null },
            onConfirm = {
                deleteTarget = null
                scope.launch { container.pomodoroContainer.goalRepository.remove(id) }
            }
        )
    }

    // 2026-12-27 v9：学习周报预览 + 保存为 Markdown
    reportText?.let { text ->
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { reportText = null },
            title = { Text("本周学习周报", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    Modifier.heightIn(max = 420.dp)
                        .verticalScroll(androidx.compose.foundation.rememberScrollState())
                ) {
                    Text(text, fontSize = 12.5.sp, lineHeight = 20.sp)
                    reportSaved?.let {
                        Text(it, fontSize = 12.sp, color = p.accent, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val dir = java.io.File(
                        context.getExternalFilesDir(null) ?: context.filesDir, "reports"
                    ).apply { mkdirs() }
                    val file = java.io.File(
                        dir,
                        "weekly-" + SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date()) + ".md"
                    )
                    reportSaved = runCatching {
                        file.writeText(text)
                        "已保存：${file.name}"
                    }.getOrElse { "保存失败：${it.message}" }
                }) { Text("保存为 MD") }
            },
            dismissButton = {
                TextButton(onClick = { reportText = null }) { Text("关闭") }
            }
        )
    }
}

/** 2026-12-27 v9：聚合本周数据生成周报 Markdown（纯展示层） */
private suspend fun buildWeeklyReport(container: com.tomato.clock.di.AppContainer): String {
    val now = System.currentTimeMillis()
    val weekStart = now - 7L * 86_400_000L
    val todos = runCatching { container.pomodoroContainer.todoRepository.observeTodos().first() }
        .getOrDefault(emptyList())
    val sessions = runCatching { container.pomodoroContainer.pomodoroRepository.observeSessions().first() }
        .getOrDefault(emptyList())
        .filter { it.startedAt in weekStart..now }
        .map { s ->
            val end = s.endedAt ?: now
            ((end - s.startedAt) / 60_000L).toInt().coerceIn(0, 240)
        }
    val points = runCatching { container.pomodoroContainer.knowledgeRepository.observeAll().first() }
        .getOrDefault(emptyList())
    val goals = runCatching { container.pomodoroContainer.goalRepository.observeAll().first() }
        .getOrDefault(emptyList())
    val replanCount = goals.sumOf { g ->
        runCatching { container.pomodoroContainer.replanLogRepository.get(g.id) }
            .getOrDefault(emptyList()).count { it.at >= weekStart }
    }
    val stats = com.tomato.clock.domain.goal.WeeklyReportBuilder.build(
        weekStart = weekStart,
        weekEnd = now,
        todos = todos.map {
            com.tomato.clock.domain.goal.WeeklyReportBuilder.TodoStat(
                it.status, it.estimatedMinutes, it.startTime, it.completedAt
            )
        },
        sessions = sessions,
        points = points.map { kp ->
            com.tomato.clock.domain.goal.WeeklyReportBuilder.PointStat(
                name = kp.name,
                mastery = kp.masteryScore,
                effective = com.tomato.clock.domain.goal.MasteryDecay
                    .effective(kp.masteryScore, kp.lastReviewedAt, now),
                lastReviewedAt = kp.lastReviewedAt
            )
        },
        replanCount = replanCount
    )
    return com.tomato.clock.domain.goal.WeeklyReportBuilder.toMarkdown(stats)
}

/**
 * 删除目标确认弹窗：展示影响范围（子待办一并删除），
 * 「确认删除」按钮在 5 秒倒计时结束前保持禁用，防止误触。
 */
@Composable
internal fun GoalDeleteDialog(
    goalTitle: String,
    todoCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    var remaining by remember { mutableIntStateOf(5) }
    LaunchedEffect(Unit) {
        while (remaining > 0) {
            delay(1000)
            remaining -= 1
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除目标？", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("「$goalTitle」及它的 $todoCount 项子待办会一起删除，无法恢复。", fontSize = 13.sp)
                if (remaining > 0) {
                    Text("请等待 $remaining 秒后再确认（防止误触）", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = remaining == 0) {
                Text(if (remaining > 0) "等待 ${remaining}s" else "确认删除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * 目标日历（2026-12-27）：从今天一直展示到截止/最后一项任务所在日。
 * 每天显示当日任务与知识点，已完成打勾；无安排的日记为「缓冲 / 复盘」。
 */
@Composable
internal fun GoalCalendar(goalTodos: List<TodoEntity>, deadlineAt: Long?, now: Long) {
    val p = rememberGlassPalette()
    val todayStart = startOfDayLocal(now)
    val grouped = goalTodos.filter { it.startTime != null }.groupBy { startOfDayLocal(it.startTime!!) }
    val lastTodoDay = grouped.keys.maxOrNull() ?: todayStart
    val deadlineDay = deadlineAt?.let { startOfDayLocal(it) } ?: todayStart
    val lastDay = maxOf(lastTodoDay, deadlineDay)
    val totalDays = (((lastDay - todayStart) / 86_400_000L).toInt() + 1).coerceIn(1, 120)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 0 until totalDays) {
            val dayStart = todayStart + i * 86_400_000L
            val list = grouped[dayStart].orEmpty()
            val pending = list.count { it.status != 2 && it.status != 3 }
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.width(58.dp)) {
                    Text(
                        if (i == 0) "今天" else SimpleDateFormat("MM-dd", Locale.CHINA).format(Date(dayStart)),
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        color = if (i == 0) p.accent else p.text
                    )
                    Text(
                        SimpleDateFormat("EEE", Locale.CHINA).format(Date(dayStart)),
                        fontSize = 10.sp, color = p.muted
                    )
                }
                Column(Modifier.weight(1f)) {
                    if (list.isEmpty()) {
                        Text(
                            if (i == totalDays - 1) "收尾 / 复盘" else "缓冲 / 机动",
                            fontSize = 11.sp, color = p.muted
                        )
                    } else {
                        list.sortedBy { it.startTime }.forEach { t ->
                            val done = t.status == 2
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (done) "✓" else "·", fontSize = 12.sp, color = if (done) p.accent else p.muted)
                                Text(
                                    t.title, fontSize = 12.sp, maxLines = 1,
                                    color = if (done) p.muted else p.text,
                                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                                )
                                Text("${t.estimatedMinutes}m", fontSize = 10.sp, color = p.muted)
                            }
                            val kp = t.detail.removePrefix("知识点：").takeIf { t.detail.startsWith("知识点：") }
                            if (!kp.isNullOrBlank()) {
                                Text("  ↳ $kp", fontSize = 10.sp, color = p.muted, maxLines = 1)
                            }
                        }
                        if (pending > 0) {
                            Text("待完成 $pending 项", fontSize = 10.sp, color = p.accent)
                        }
                    }
                }
            }
            if (i < totalDays - 1) GlassHairline()
        }
    }
}

private fun startOfDayLocal(millis: Long): Long {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = millis
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}