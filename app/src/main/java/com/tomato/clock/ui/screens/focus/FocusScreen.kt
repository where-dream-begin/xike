package com.tomato.clock.ui.screens.focus

import androidx.activity.ComponentActivity
import android.content.Context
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.pomodoro.PomodoroFinishRules
import com.tomato.clock.domain.pomodoro.PomodoroPhase
import com.tomato.clock.domain.pomodoro.PomodoroViewModel
import com.tomato.clock.service.focus.FocusForegroundService
import com.tomato.clock.service.focus.UsageStatsRecentAppProbe
import com.tomato.clock.ui.components.InkKicker
import com.tomato.clock.ui.components.InkSectionHead
import com.tomato.clock.ui.components.InkTag
import com.tomato.clock.ui.components.InkTone
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.InkTopbar
import com.tomato.clock.ui.theme.InkButtonShape
import com.tomato.clock.ui.screens.pomodoro.FocusDurationDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun mmss(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

@Composable
fun FocusScreen(
    onSessionEnd: () -> Unit,
    onManageWhitelist: (() -> Unit)? = null,
    /** 0.4.4：专注中进入当前待办的 AI 对话（同一待办会话，返回仍回到专注页） */
    onOpenTodoChat: ((Long) -> Unit)? = null
) {
    val context = LocalContext.current
    val container = context.appContainer
    val scope = rememberCoroutineScope()
    // activity 作用域：与 PomodoroScreen 取同一 PomodoroViewModel 实例（007 patch 后）
    val vm: PomodoroViewModel = viewModel(viewModelStoreOwner = context as ComponentActivity) {
        PomodoroViewModel(
            pomodoroRepository = container.pomodoroContainer.pomodoroRepository,
            settingsRepository = container.settingsRepository,
            engine = com.tomato.clock.domain.pomodoro.PomodoroEngine { System.currentTimeMillis() }
            , stateUpdater = container.stateUpdater
            , todoRepository = container.pomodoroContainer.todoRepository
            , workspaceArchiver = container.todoWorkspaceArchiver
            , autoTick = true
            , startFocusForeground = { endAt, title, capsule ->
                FocusForegroundService.start(context, endAt, title, capsule)
            }
            , stopFocusForeground = { FocusForegroundService.stop(context) }
        )
    }
    val state by vm.uiState.collectAsState()
    val whitelistApps by container.budgetContainer.whitelistRepository
        .observeAll().collectAsState(initial = emptyList())
    val settings by container.settingsRepository.settings.collectAsState(
        initial = com.tomato.clock.data.datastore.AppSettings()
    )

    var countdown by remember { mutableStateOf("--:--") }
    var confirmExit by remember { mutableStateOf(false) }
    var showDurationDialog by remember { mutableStateOf(false) }
    var candidatePackage by remember { mutableStateOf<String?>(null) }
    var lastPauseAt by remember { mutableLongStateOf(0L) }
    var todoTitle by remember { mutableStateOf("") }

    // 倒计时刷新 + 推进（与 007 同节奏）
    LaunchedEffect(vm) {
        while (true) {
            vm.onTick()
            countdown = vm.formatRemaining()
            delay(500)
        }
    }

    // 报头 kicker 的待办标题
    LaunchedEffect(state.todoId) {
        todoTitle = state.todoId?.let { id ->
            container.pomodoroContainer.todoRepository.get(id)?.title
        }.orEmpty()
    }

    // 0.4.18：前台服务启停已下沉到 PomodoroViewModel（后台自动进入下一轮也能同步通知）

    // 需求 #13：FOCUS 中切出 >30 秒后返回 → 顺手加白名单弹窗
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> lastPauseAt = System.currentTimeMillis()
                Lifecycle.Event.ON_RESUME -> {
                    if (state.phase == PomodoroPhase.FOCUS &&
                        lastPauseAt > 0 && System.currentTimeMillis() - lastPauseAt > 30_000
                    ) {
                        scope.launch {
                            val whitelist = container.budgetContainer.whitelistRepository
                                .getAll().map { it.packageName }.toSet()
                            candidatePackage = UsageStatsRecentAppProbe(context)
                                .topNonWhitelistedApp(lastPauseAt, whitelist)
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val phaseLabel = when (state.phase) {
        PomodoroPhase.FOCUS -> "专注中"
        PomodoroPhase.BREAK -> "休息中"
        PomodoroPhase.IDLE -> "本轮已结束"
    }
    val tagKind = when (state.phase) {
        PomodoroPhase.FOCUS -> InkToneKind.Accent
        PomodoroPhase.BREAK -> InkToneKind.Success
        PomodoroPhase.IDLE -> InkToneKind.Neutral
    }
    // 0.4.4：用本轮真实计划时长（可能来自待办 60/90 分钟，或用户中途改过），不能写死设置值
    val focusTotalMillis = if (state.phase == PomodoroPhase.FOCUS) {
        (state.phaseEndAt - state.phaseStartAt).coerceAtLeast(1L)
    } else settings.pomodoroFocusMinutes * 60_000L
    val nowMillis = System.currentTimeMillis()
    val remainingMillis = (state.phaseEndAt - nowMillis).coerceAtLeast(0L)

    Column(Modifier.fillMaxSize()) {
        InkTopbar(
            title = "学习桌面",
            onBack = {
                if (state.phase == PomodoroPhase.FOCUS) confirmExit = true else onSessionEnd()
            },
            trailing = { InkTag(phaseLabel, tagKind) }
        )
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val chatTodoId = if (state.phase == PomodoroPhase.FOCUS) state.todoId else null
            if (chatTodoId != null && onOpenTodoChat != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    InkKicker(
                        text = "第 ${state.focusCountToday + 1} 个番茄 · ${todoTitle.ifBlank { "自由专注" }}",
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onOpenTodoChat(chatTodoId) }) {
                        Text("和待办对话 ↗", fontSize = 12.sp)
                    }
                }
            } else {
                InkKicker(
                    text = "第 ${state.focusCountToday + 1} 个番茄 · ${todoTitle.ifBlank { "自由专注" }}",
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = countdown,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Black,
                fontSize = 72.sp,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            if (state.cycleTotal > 1 && state.cycleIndex > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "番茄循环 ${state.cycleIndex}/${state.cycleTotal} · 已完成 ${(state.cycleIndex - 1).coerceAtLeast(0)} 轮 · 还剩 ${state.cycleTotal - state.cycleIndex + 1} 轮",
                    fontSize = 14.sp, color = InkTone.Accent, textAlign = TextAlign.Center
                )
                Text(
                    text = if (state.phase == PomodoroPhase.BREAK)
                        "休息结束后自动开始下一轮；点下方「退出循环并返回」会保留已完成轮数并停止后续"
                    else if (state.cycleIndex >= state.cycleTotal)
                        "这是最后一轮，完成后本次循环结束"
                    else "本轮结束后自动休息 ${state.cycleBreakMinutes} 分钟，再进入下一轮",
                    fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center
                )
            }
            if (state.phase == PomodoroPhase.FOCUS) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FocusRing(
                        progress = if (focusTotalMillis > 0) {
                            (focusTotalMillis - remainingMillis).toFloat() / focusTotalMillis
                        } else 0f
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "已专注 ${mmss(focusTotalMillis - remainingMillis)} · 预计 " +
                            SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(state.phaseEndAt)) + " 结束",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { showDurationDialog = true }) {
                    Text("本轮 ${focusTotalMillis / 60_000} 分钟 · 修改时长", fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(24.dp))

            // 需求 #12：白名单应用一键拉起（4 列网格，设计稿 focus.html .wl）
            InkSectionHead(
                title = "白名单应用",
                trailing = {
                    androidx.compose.material3.TextButton(
                        shape = InkButtonShape,
                        onClick = { onManageWhitelist?.invoke() }
                    ) { Text("管理 →", fontSize = 13.sp) }
                }
            )
            Spacer(Modifier.height(12.dp))
            if (whitelistApps.isEmpty()) {
                Text(
                    text = "白名单为空：在白名单管理页添加可在专注时快速打开的应用",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Start),
                    textAlign = TextAlign.Start
                )
            } else {
                whitelistApps.chunked(4).forEach { rowApps ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowApps.forEach { app ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(3.dp))
                                    .clickable {
                                        context.packageManager.getLaunchIntentForPackage(app.packageName)
                                            ?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                            ?.let { context.startActivity(it) }
                                    }
                                    .padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(2.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = app.label.take(1),
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                Text(
                                    text = app.label,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                        }
                        repeat(4 - rowApps.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    text = "专注期间可一键拉起，切出超过 30 秒返回会问你要不要把它加进来。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )
            }
            Spacer(Modifier.weight(1f))

            when (state.phase) {
                PomodoroPhase.FOCUS -> {
                    Button(
                        shape = InkButtonShape,
                        onClick = { confirmExit = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        )
                    ) { Text("退出专注", fontSize = 15.sp) }
                }
                else -> {
                    val cycleBreak = state.phase == PomodoroPhase.BREAK && state.cycleGroupId != null && state.cycleTotal > 1
                    Button(
                        shape = InkButtonShape,
                        onClick = {
                            if (cycleBreak) {
                                // 休息时退出循环：停止休息/不再自动进入下一轮；已完成轮数留在待办里。
                                vm.giveUp()
                            }
                            onSessionEnd()
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        )
                    ) { Text(if (cycleBreak) "退出循环并返回" else "返回", fontSize = 15.sp) }
                }
            }
        }
    }

    // 需求 #11：FOCUS 中返回键同样触发 3 秒确认
    androidx.activity.compose.BackHandler(enabled = state.phase == PomodoroPhase.FOCUS) {
        confirmExit = true
    }

    if (confirmExit) {
        val earlyAllowed = PomodoroFinishRules.earlyFinishAllowed(settings.strictModeEnabled)
        ExitConfirmDialog(
            confirmSeconds = settings.focusConfirmSeconds,
            earlyFinishAllowed = earlyAllowed,
            onConfirm = {
                confirmExit = false
                // 0.4.62：非严格模式允许提前结束（≥1 分钟计入今日待办时长，<1 分钟丢弃不计）；严格模式仍按放弃处理
                if (earlyAllowed) vm.finishFocusEarly() else vm.giveUp()
                onSessionEnd()
            },
            onDismiss = { confirmExit = false }
        )
    }

    if (showDurationDialog) {
        FocusDurationDialog(
            currentMinutes = (focusTotalMillis / 60_000).toInt().coerceAtLeast(1),
            onPick = { minutes ->
                vm.updateCurrentFocusMinutes(minutes)
                showDurationDialog = false
            },
            onDismiss = { showDurationDialog = false }
        )
    }

    candidatePackage?.let { pkg ->
        AddToWhitelistDialog(
            packageName = pkg,
            onConfirm = {
                scope.launch {
                    val pm = context.packageManager
                    val label = runCatching {
                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    }.getOrDefault(pkg)
                    // 000 §3.1 规则 4：UI 可直接调用 repository suspend 函数
                    container.budgetContainer.whitelistRepository.addOrMoveToTop(
                        packageName = pkg, label = label, taskTypeHint = "",
                        autoAdded = true, now = System.currentTimeMillis()
                    )
                    candidatePackage = null
                }
            },
            onDismiss = { candidatePackage = null }
        )
    }
}

/** 专注进度环（设计稿 .progress-ring：底环 + 朱砂进度弧） */
@Composable
private fun FocusRing(progress: Float, modifier: Modifier = Modifier) {
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    val accent = InkTone.Accent
    Canvas(modifier.size(16.dp)) {
        val stroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
        drawArc(
            color = trackColor,
            startAngle = -90f, sweepAngle = 360f, useCenter = false, style = stroke
        )
        drawArc(
            color = accent,
            startAngle = -90f, sweepAngle = 360f * progress.coerceIn(0f, 1f),
            useCenter = false, style = stroke
        )
    }
}

/** 3 秒确认弹窗（设计稿 focus.html .scrim .dialog）：确认按钮在倒计时归零前禁用（需求 #11） */
@Composable
fun ExitConfirmDialog(
    confirmSeconds: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    /** 0.4.62：非严格模式下为提前结束（≥1 分钟计入），严格模式下为放弃 */
    earlyFinishAllowed: Boolean = true
) {
    var remaining by remember { mutableStateOf(confirmSeconds.coerceAtLeast(0)) }
    LaunchedEffect(Unit) {
        while (remaining > 0) {
            delay(1000)
            remaining -= 1
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (earlyFinishAllowed) "提前结束本轮专注？" else "退出本轮专注？",
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = remaining.toString(),
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Black,
                        fontSize = 48.sp,
                        color = InkTone.Accent
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "秒后可确认",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (earlyFinishAllowed) {
                        "非严格模式：可提前结束本轮，已专注满 1 分钟计入今日待办时长，不足 1 分钟不计入。"
                    } else {
                        "严格模式：提前退出将记为 放弃，不计入今日待办时长与今日番茄。"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp
                )
            }
        },
        confirmButton = {
            Button(
                shape = InkButtonShape,
                onClick = onConfirm,
                enabled = remaining <= 0,
                colors = ButtonDefaults.buttonColors(
                    containerColor = InkTone.Danger,
                    contentColor = MaterialTheme.colorScheme.onError,
                    disabledContainerColor = InkTone.Danger.copy(alpha = 0.45f),
                    disabledContentColor = MaterialTheme.colorScheme.onError.copy(alpha = 0.8f)
                )
            ) { Text("确认退出") }
        },
        dismissButton = {
            OutlinedButton(shape = InkButtonShape, onClick = onDismiss) { Text("继续专注") }
        }
    )
}
