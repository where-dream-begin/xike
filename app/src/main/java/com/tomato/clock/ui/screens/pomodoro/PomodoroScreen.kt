package com.tomato.clock.ui.screens.pomodoro

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.di.appContainer
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.domain.pomodoro.PomodoroEngine
import com.tomato.clock.domain.pomodoro.PomodoroFinishRules
import com.tomato.clock.domain.pomodoro.PomodoroPhase
import com.tomato.clock.domain.pomodoro.PomodoroViewModel
import com.tomato.clock.domain.recommend.Recommendation
import com.tomato.clock.domain.recommend.RecommendationEngine
import com.tomato.clock.ui.components.InkKicker
import com.tomato.clock.ui.components.InkMasthead
import com.tomato.clock.ui.components.InkNotice
import com.tomato.clock.ui.components.InkSectionHead
import com.tomato.clock.ui.components.InkTag
import com.tomato.clock.ui.components.InkTone
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.StrictModeCard
import com.tomato.clock.ui.theme.InkButtonShape
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 墨刻番茄钟：报头（masthead）+ 计时环 + 三格统计 + 今日要目 + 学习教练条 */
@Composable
fun PomodoroScreen(
    modifier: Modifier = Modifier,
    onEnterFocus: (() -> Unit)? = null,
    onOpenTodos: (() -> Unit)? = null,
    onOpenSleep: (() -> Unit)? = null,
    onOpenReport: (() -> Unit)? = null,
    onOpenDashboard: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val container = context.appContainer
    // 008 T7 patch ②：改为 activity 作用域，与 FocusScreen 共享同一 PomodoroViewModel 实例
    val vm: PomodoroViewModel = viewModel(viewModelStoreOwner = context as ComponentActivity) {
        PomodoroViewModel(
            pomodoroRepository = container.pomodoroContainer.pomodoroRepository,
            settingsRepository = container.settingsRepository,
            engine = PomodoroEngine { System.currentTimeMillis() }
            , stateUpdater = container.stateUpdater
            , todoRepository = container.pomodoroContainer.todoRepository
            , workspaceArchiver = container.todoWorkspaceArchiver
            , autoTick = true
            , startFocusForeground = { endAt, title, capsule ->
                com.tomato.clock.service.focus.FocusForegroundService.start(context, endAt, title, capsule)
            }
            , stopFocusForeground = { com.tomato.clock.service.focus.FocusForegroundService.stop(context) }
        )
    }

    var countdown by remember { mutableStateOf("--:--") }
    // 023 T2 修正（M12 真机发现）：now 需要是 state，否则「稍后」30 分钟到点后无重组时机、卡片不自动回来
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(vm) {
        while (true) {
            vm.onTick()
            countdown = vm.formatRemaining()
            nowMillis = System.currentTimeMillis()
            delay(500)
        }
    }

    val state by vm.uiState.collectAsState()
    val oneOff by vm.oneOffFocusMinutes.collectAsState()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    var showDurationDialog by remember { mutableStateOf(false) }
    val todoList by remember { container.pomodoroContainer.todoRepository.observeTodos() }
        .collectAsState(initial = emptyList())
    val sessions by remember { container.pomodoroContainer.pomodoroRepository.observeSessions() }
        .collectAsState(initial = emptyList())
    // 023 T2：推荐候选所需的 022 画像 + 目标截止（截止来自 todos.goalId → goals.deadlineAt）
    val userState by remember { container.studyContainer.userStateRepository.observe() }
        .collectAsState(initial = null)
    val goals by remember { container.pomodoroContainer.goalRepository.observeAll() }
        .collectAsState(initial = emptyList())
    // 推荐态纯内存：轮换下标留在本页；「稍后」冷却到点在 Activity 级 VM 中（切页签不丢，进程重启归零）
    var recIndex by remember { mutableStateOf(0) }
    val snoozeUntil by vm.snoozeUntil.collectAsState()

    // 008 T7 patch ③：进入 FOCUS 自动跳学习桌面页（前台服务启停已由 VM 统一同步）
    LaunchedEffect(state.phase) {
        if (state.phase == PomodoroPhase.FOCUS) {
            onEnterFocus?.invoke()
        }
    }

    val now = nowMillis
    val dayStart = remember {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val focusMinutesToday = sessions.filter { it.completed && it.startedAt >= dayStart }
        .sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()
    val completedToday = todoList.count { it.status == 2 && (it.completedAt ?: 0L) >= dayStart }
    val totalOpen = todoList.count { it.status == 0 || it.status == 1 }

    val phaseTotal = (state.phaseEndAt - state.phaseStartAt).coerceAtLeast(1L)
    val remainingMs = (state.phaseEndAt - now).coerceAtLeast(0L)
    val progress = if (state.phase == PomodoroPhase.IDLE) 0f
    else ((phaseTotal - remainingMs).toFloat() / phaseTotal).coerceIn(0f, 1f)
    val elapsed = (phaseTotal - remainingMs).coerceAtLeast(0L)
    val currentTitle = state.todoId?.let { id -> todoList.firstOrNull { it.id == id }?.title }.orEmpty()
    val cycleCompleted = if (state.cycleTotal > 1) {
        todoList.count { it.cycleGroupId == state.cycleGroupId && it.status == 2 }
    } else 0
    val cycleRemaining = if (state.cycleTotal > 1) {
        todoList.count { it.cycleGroupId == state.cycleGroupId && (it.status == 0 || it.status == 1) }
    } else 0
    val dateLine = remember {
        SimpleDateFormat("yyyy-MM-dd · EEEE", Locale.CHINA).format(Date(now))
    }
    val deadlineByTodo = remember(goals, todoList) {
        val deadlineByGoal = goals.mapNotNull { g -> g.deadlineAt?.let { g.id to it } }.toMap()
        todoList.mapNotNull { t ->
            t.goalId?.let { gid -> deadlineByGoal[gid]?.let { t.id to it } }
        }.toMap()
    }
    val minuteBucket = now / 60_000L
    val candidates = remember(todoList, userState?.stateJson, deadlineByTodo, state.phase, minuteBucket) {
        if (state.phase == PomodoroPhase.IDLE)
            RecommendationEngine.candidates(todoList, userState?.stateJson, deadlineByTodo, now)
        else emptyList()
    }
    val showRecommendation = state.phase == PomodoroPhase.IDLE &&
        candidates.isNotEmpty() && now >= snoozeUntil

    Column(modifier = modifier.fillMaxSize()) {
        InkMasthead(
            dateLine = dateLine,
            subtitle = "今日第 ${state.focusCountToday + 1} 个番茄",
            currentIndex = 0,
            items = listOf(
                "番茄钟" to {},
                "待办" to { onOpenTodos?.invoke() },
                "健康" to { onOpenSleep?.invoke() },
                "报告" to { onOpenReport?.invoke() }
            )
        )

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // —— 计时环 ——
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(modifier = Modifier.size(232.dp), contentAlignment = Alignment.Center) {
                    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
                    val accent = InkTone.Accent
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 3.dp.toPx()
                        val inset = stroke / 2f
                        drawArc(
                            color = outlineVariant,
                            startAngle = 0f, sweepAngle = 360f, useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = Size(size.width - stroke, size.height - stroke),
                            style = Stroke(width = 1.dp.toPx())
                        )
                        if (progress > 0f) {
                            drawArc(
                                color = accent,
                                startAngle = -90f, sweepAngle = 360f * progress, useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = Size(size.width - stroke, size.height - stroke),
                                style = Stroke(width = stroke, cap = StrokeCap.Butt)
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        InkKicker(
                            when (state.phase) {
                                PomodoroPhase.FOCUS -> "专注中"
                                PomodoroPhase.BREAK -> "休息中"
                                PomodoroPhase.IDLE -> "待机"
                            } + if (currentTitle.isNotBlank()) (if (state.phase == PomodoroPhase.BREAK) " · 接下来 $currentTitle" else " · $currentTitle") else ""
                        )
                        Text(
                            text = countdown,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 64.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(6.dp).background(InkTone.Accent, RoundedCornerShape(50))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (state.phase == PomodoroPhase.IDLE) "准备开始一轮专注"
                        else "已专注 ${mmss(elapsed)} · 还剩 ${mmss(remainingMs)}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.cycleTotal > 1 && state.cycleIndex > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "番茄循环 ${state.cycleIndex}/${state.cycleTotal} · 已完成 $cycleCompleted 轮 · 还剩 $cycleRemaining 轮" +
                            (if (state.cycleBreakMinutes > 0) " · 轮间休息 ${state.cycleBreakMinutes} 分钟" else ""),
                        fontSize = 12.5.sp, color = InkTone.Accent, textAlign = TextAlign.Center
                    )
                }
                if (state.phase == PomodoroPhase.IDLE) {
                    TextButton(onClick = { showDurationDialog = true }) {
                        Text("本次 ${oneOff ?: settings.pomodoroFocusMinutes} 分钟 · 修改", fontSize = 12.sp)
                    }
                }
            }

            // —— 023 当前推荐卡（仅 IDLE、有候选、不在「稍后」冷却中；自由专注入口仍保留） ——
            if (showRecommendation) {
                val rec = candidates[recIndex % candidates.size]
                RecommendationCard(
                    rec = rec,
                    index = recIndex % candidates.size,
                    total = candidates.size,
                    onStart = { vm.startFocus(todoId = rec.todoId) },
                    onNext = { recIndex = (recIndex + 1) % candidates.size },
                    onLater = { vm.snoozeRecommendation(now) }
                )
            }

            // —— 操作 ——
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    shape = InkButtonShape,
                    onClick = {
                        if (state.phase == PomodoroPhase.IDLE) vm.startFocus(todoId = null)
                        else onEnterFocus?.invoke()
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(
                        text = when (state.phase) {
                            PomodoroPhase.IDLE -> "开始番茄"
                            PomodoroPhase.FOCUS -> "继续专注"
                            PomodoroPhase.BREAK -> "查看休息"
                        },
                        fontSize = 15.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        shape = InkButtonShape,
                        onClick = {
                            // 0.4.62：非严格模式专注 → 提前结束（满 1 分钟计入，不足 1 分钟丢弃）；严格模式仍按放弃；休息 → 退出休息/循环
                            if (state.phase == PomodoroPhase.FOCUS) {
                                if (PomodoroFinishRules.earlyFinishAllowed(settings.strictModeEnabled)) vm.finishFocusEarly()
                                else vm.giveUp()
                            } else vm.giveUp()
                        },
                        enabled = state.phase != PomodoroPhase.IDLE,
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Text(
                            when {
                                state.phase == PomodoroPhase.BREAK && state.cycleTotal > 1 -> "退出循环"
                                state.phase == PomodoroPhase.FOCUS && settings.strictModeEnabled -> "放弃本轮"
                                else -> "提前结束"
                            },
                            fontSize = 14.sp
                        )
                    }
                    OutlinedButton(
                        shape = InkButtonShape,
                        onClick = { onEnterFocus?.invoke() },
                        enabled = state.phase != PomodoroPhase.IDLE,
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) { Text("切出桌面", fontSize = 14.sp) }
                }
            }

            // —— 三格统计 ——
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                InkStat(state.focusCountToday.toString(), "今日番茄")
                InkStat("$focusMinutesToday", "专注分钟")
                InkStat("$completedToday/${completedToday + totalOpen}", "待办完成")
            }

            // —— 今日要目 ——
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InkSectionHead(title = "今日要目", trailing = {
                    TextButton(onClick = { onOpenTodos?.invoke() }) {
                        Text("全部待办 →", fontSize = 12.sp, color = InkTone.Accent)
                    }
                })
                val openItems = todoList.filter { it.status == 0 || it.status == 1 }
                    .sortedBy { it.priority }.take(3)
                if (openItems.isEmpty()) {
                    Text(
                        "还没有待办。去「待办」页记下今天要做的事。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    openItems.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onOpenTodos?.invoke() }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    fontFamily = FontFamily.Serif,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = listOf(
                                        item.subject, "${item.estimatedMinutes} 分钟",
                                        when (item.priority) { 1 -> "高"; 2 -> "中"; else -> "低" }
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (item.status == 1) InkTag("专注中", InkToneKind.Accent)
                            else InkTag("待办")
                        }
                    }
                }
            }

            // —— 0.4.2 严格模式开关（首页与设置共用同一卡片） ——
            StrictModeCard(dense = true)

            InkNotice(
                title = "学习教练",
                text = "专注期间可一键拉起白名单应用；切出超过 30 秒返回会问你要不要把它加进来。",
                kind = InkToneKind.Info,
                actionText = "去排程",
                onAction = { onOpenTodos?.invoke() }
            )
            Spacer(Modifier.height(8.dp))
        }
    }
    if (showDurationDialog) {
        FocusDurationDialog(
            currentMinutes = if (state.phase == PomodoroPhase.FOCUS) {
                ((state.phaseEndAt - state.phaseStartAt) / 60_000L).toInt().coerceAtLeast(1)
            } else oneOff ?: settings.pomodoroFocusMinutes,
            onPick = { minutes ->
                if (state.phase == PomodoroPhase.FOCUS) vm.updateCurrentFocusMinutes(minutes)
                else vm.selectOneOffFocusMinutes(minutes)
                showDurationDialog = false
            },
            onDismiss = { showDurationDialog = false }
        )
    }
}

@Composable
private fun RecommendationCard(
    rec: Recommendation,
    index: Int,
    total: Int,
    onStart: () -> Unit,
    onNext: () -> Unit,
    onLater: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InkKicker("当前推荐")
            Spacer(Modifier.width(8.dp))
            InkTag("约 ${rec.estimatedMinutes} 分钟", InkToneKind.Accent)
            Spacer(Modifier.weight(1f))
            if (total > 1) {
                Text(
                    "${index + 1} / $total",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            text = rec.title,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = rec.reason,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Button(
                shape = InkButtonShape,
                onClick = onStart,
                modifier = Modifier.weight(1f).height(42.dp)
            ) { Text("开始专注", fontSize = 14.sp) }
            TextButton(onClick = onNext) { Text("换一个", fontSize = 13.sp) }
            TextButton(onClick = onLater) { Text("稍后", fontSize = 13.sp) }
        }
    }
}

@Composable
private fun InkStat(value: String, label: String) {
    Column {
        Text(
            text = value,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(text = label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun mmss(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
