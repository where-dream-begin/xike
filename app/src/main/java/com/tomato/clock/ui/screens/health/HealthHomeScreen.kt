package com.tomato.clock.ui.screens.health

import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.db.SleepLogEntity
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.sleep.SleepViewModel
import com.tomato.clock.service.health.HealthAnalysisGenerator
import com.tomato.clock.service.health.HealthConnectGateway
import com.tomato.clock.service.health.HealthSnapshot
import com.tomato.clock.service.health.HealthSleepSummary
import com.tomato.clock.service.health.SleepDaySummary
import com.tomato.clock.service.health.HealthSyncScheduler
import com.tomato.clock.service.health.WakeCheckScheduler
import com.tomato.clock.ui.components.GlassButton
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassOutlineButton
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSectionHead
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.InkMarkdownText
import com.tomato.clock.ui.components.InkNotice
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.InkButtonShape
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val dayFormat = SimpleDateFormat("MM-dd", Locale.CHINA)
private val clockFormat = SimpleDateFormat("HH:mm", Locale.CHINA)

/**
 * 健康页（2026-12-27，原「作息」）：
 * 数据卡片（睡眠 / 步数 / 心率 / 卡路里，来自 Health Connect）+ 健康分析 + 健康 AI（同智能管家能力）
 * + 作息打卡与最近记录。前台每 60 秒自动同步，后台每 30 分钟同步。
 */
@Composable
fun HealthHomeScreen(
    onOpenHealthAi: () -> Unit,
    onOpenReport: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /** 0.4.11：点四张卡片进入对应详情页（sleep / steps / heart / calories） */
    onOpenDetail: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val container = context.appContainer
    val vm: SleepViewModel = viewModel {
        SleepViewModel(sleepRepository = container.pomodoroContainer.sleepRepository, now = { System.currentTimeMillis() })
    }
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val snapshot by container.healthSnapshotStore.snapshot.collectAsState(initial = HealthSnapshot())
    val docs by container.workspaceRepository.observeAll().collectAsState(initial = emptyList())
    val logs by vm.recentLogs.collectAsState()
    val isSleeping by vm.isSleeping.collectAsState()
    val p = rememberGlassPalette()
    val scope = rememberCoroutineScope()
    val gateway = remember { container.healthConnectGateway }
    val availability = remember { gateway.availability() }
    var granted by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }

    LaunchedEffect(settings.healthConnectEnabled) {
        granted = if (settings.healthConnectEnabled) gateway.hasAllPermissions() else false
    }

    // 前台实时同步：页面可见时每 60 秒拉一次 Health Connect
    LaunchedEffect(settings.healthConnectEnabled) {
        if (!settings.healthConnectEnabled) return@LaunchedEffect
        while (true) {
            runCatching { container.healthSyncRunner.sync() }
            delay(60_000)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(gateway.permissionContract()) { result ->
        val ok = result.containsAll(gateway.requiredPermissions)
        granted = ok
        scope.launch {
            container.settingsRepository.setHealthConnectEnabled(ok)
            WakeCheckScheduler.scheduleNext(context)
            HealthSyncScheduler.scheduleNext(context)
            notice = if (ok) "已连接 Health Connect，健康数据会实时同步" else "未获得读取权限，健康同步保持关闭"
            if (ok) runCatching { container.healthSyncRunner.sync() }
        }
    }

    val latestAnalysis = remember(docs) { docs.filter { it.kind == "health" }.maxByOrNull { it.updatedAt } }
    val closedLogs = logs.filter { it.wakeAt != null }
    // 0.4.11：今日睡眠=结束于今天的全部睡眠段合计（不再只显示最近一次）
    val todayStartMs = remember { startOfDay(System.currentTimeMillis()) }
    val sleepDay = remember(logs, todayStartMs) {
        HealthSleepSummary.summarize(logs, todayStartMs, System.currentTimeMillis())
    }

    Column(Modifier.fillMaxSize()) {
        // —— 顶栏：标题 + 健康 AI 入口（底栏主路由，无需返回键）——
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("健康", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = p.text)
                Spacer(Modifier.height(1.dp))
                Text(
                    "睡眠 · 步数 · 心率 · 消耗 · 实时同步",
                    fontSize = 11.sp, color = p.muted, letterSpacing = 0.5.sp
                )
            }
            GlassPillButton(text = "健康 AI", onClick = onOpenHealthAi, leadingGlyph = "✦")
        }

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // —— 同步状态行 ——
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassTag(
                    when {
                        availability != HealthConnectGateway.Availability.Available -> "设备不支持/需更新"
                        granted -> if (syncing) "同步中…" else "已连接 · 实时同步"
                        else -> "未授权"
                    },
                    when {
                        availability != HealthConnectGateway.Availability.Available -> InkToneKind.Warning
                        granted -> InkToneKind.Success
                        else -> InkToneKind.Neutral
                    }
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (snapshot.updatedAt > 0) "更新于 ${clockFormat.format(Date(snapshot.updatedAt))}" else "尚未同步",
                    fontSize = 11.sp, color = p.muted, modifier = Modifier.weight(1f)
                )
                if (granted) {
                    GlassPillButton(
                        text = "立即同步",
                        onClick = {
                            if (syncing) return@GlassPillButton
                            syncing = true
                            scope.launch {
                                runCatching { container.healthSyncRunner.sync() }
                                syncing = false
                                notice = "已同步最新健康数据"
                            }
                        }
                    )
                }
            }

            // —— 数据卡片：睡眠 / 步数 / 心率 / 卡路里（0.4.11：可点击进入详情） ——
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(
                    title = "睡眠",
                    value = sleepDayValue(sleepDay, snapshot, todayStartMs),
                    unit = "",
                    hint = sleepDayHint(sleepDay, snapshot, todayStartMs),
                    modifier = Modifier.weight(1f),
                    onClick = onOpenDetail?.let { { it("sleep") } }
                )
                MetricCard(
                    title = "步数",
                    value = snapshot.steps?.toString() ?: "--",
                    unit = "步",
                    hint = if (snapshot.steps == null) "等待 Health Connect" else "今日累计 · 看每小时",
                    modifier = Modifier.weight(1f),
                    onClick = onOpenDetail?.let { { it("steps") } }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(
                    title = "心率",
                    value = snapshot.heartAverage?.toString() ?: "--",
                    unit = "bpm",
                    hint = if (snapshot.heartAverage == null) "等待 Health Connect"
                    else "最高 ${snapshot.heartMax ?: "-"} · 最近 ${snapshot.heartLatest ?: "-"}",
                    modifier = Modifier.weight(1f),
                    onClick = onOpenDetail?.let { { it("heart") } }
                )
                MetricCard(
                    title = "活动消耗",
                    value = snapshot.caloriesKcal?.let { String.format(Locale.CHINA, "%.0f", it) } ?: "--",
                    unit = "千卡",
                    hint = if (snapshot.caloriesKcal == null) "等待 Health Connect" else "今日活动 · 看每小时",
                    modifier = Modifier.weight(1f),
                    onClick = onOpenDetail?.let { { it("calories") } }
                )
            }
            if (onOpenDetail != null) {
                Text(
                    "点卡片看详情：睡眠周期 · 每小时步数 · 心率折线 · 每小时消耗",
                    fontSize = 10.5.sp, color = p.muted, modifier = Modifier.padding(horizontal = 2.dp)
                )
            }

            if (!granted) {
                GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("连接 Health Connect", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.text)
                        Text(
                            "授权后自动读取睡眠、步数、心率与活动消耗；Gadgetbridge 用户请在它的设置里开启「同步到 Health Connect」。",
                            fontSize = 12.sp, lineHeight = 19.sp, color = p.muted
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassButton(
                                text = "授权连接",
                                onClick = {
                                    if (availability != HealthConnectGateway.Availability.Available) {
                                        notice = "当前设备未安装或需更新 Health Connect"
                                    } else permissionLauncher.launch(gateway.requiredPermissions)
                                },
                                enabled = availability == HealthConnectGateway.Availability.Available
                            )
                            GlassOutlineButton(text = "设置页", onClick = onOpenSettings)
                        }
                        notice?.let { Text(it, fontSize = 12.sp, color = p.accent) }
                    }
                }
            }

            // —— 健康 AI 入口（与智能管家同级能力，专注健康数据）——
            GlassSurface(modifier = Modifier.fillMaxWidth().clickable { onOpenHealthAi() }, shape = RoundedCornerShape(22.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("健康 AI", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.text)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "带着睡眠、步数、心率与近 7 天记录回答你的问题",
                            fontSize = 12.sp, color = p.muted
                        )
                    }
                    GlassTag("去聊聊", InkToneKind.Accent)
                }
            }

            // —— 健康分析（AI 生成，可写入我的文件）——
            GlassSectionHead(
                title = "健康分析",
                trailing = {
                    GlassPillButton(
                        text = if (generating) "分析中…" else "生成分析",
                        onClick = {
                            if (generating) return@GlassPillButton
                            generating = true
                            scope.launch {
                                val snap = runCatching { container.healthSyncRunner.sync() }
                                    .getOrDefault(snapshot)
                                val sleeps = container.pomodoroContainer.sleepRepository.observeRecent(7).first()
                                val now = System.currentTimeMillis()
                                val text = HealthAnalysisGenerator(container.aiClient).generate(snap, sleeps, now)
                                container.workspaceRepository.addSource(
                                    todoId = null, goalId = null, subject = "健康", kind = "health",
                                    title = "健康分析 · " + SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(now)),
                                    content = text, tags = "健康,睡眠,同步", sourceName = "Health Connect", now = now
                                )
                                generating = false
                                notice = "已生成健康分析，可在「我的文件」查看"
                            }
                        }
                    )
                }
            )
            if (latestAnalysis == null) {
                Text(
                    "还没有健康分析。点右上「生成分析」，会结合睡眠、步数、心率与近 7 天记录给出结论。",
                    fontSize = 12.sp, lineHeight = 19.sp, color = p.muted
                )
            } else {
                Text(latestAnalysis!!.title, fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                InkMarkdownText(text = latestAnalysis!!.content, p = p, baseSize = 13.sp, lineHeight = 21.sp)
            }

            // —— 作息打卡（手动兜底）——
            GlassSectionHead("作息打卡")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(
                    text = if (isSleeping) "睡眠中…" else "睡觉打卡",
                    onClick = { vm.punchSleep() },
                    enabled = !isSleeping,
                    modifier = Modifier.weight(1f)
                )
                GlassOutlineButton(
                    text = "起床打卡",
                    onClick = { showQualityDialog = true },
                    enabled = isSleeping,
                    modifier = Modifier.weight(1f)
                )
            }

            // —— 最近记录 ——
            GlassSectionHead("最近记录")
            if (logs.isEmpty()) {
                Text("暂无作息记录；授权 Health Connect 后会自动补全", fontSize = 12.sp, color = p.muted)
            } else {
                logs.take(7).forEach { log ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(dayFormat.format(Date(log.sleepAt)), fontSize = 12.sp, color = p.text, modifier = Modifier.width(52.dp))
                        Text(
                            clockFormat.format(Date(log.sleepAt)) + " → " +
                                (log.wakeAt?.let { clockFormat.format(Date(it)) } ?: "—"),
                            fontSize = 12.sp, color = p.muted, modifier = Modifier.weight(1f)
                        )
                        Text(
                            log.wakeAt?.let { minutesText((it - log.sleepAt) / 60_000) } ?: "—",
                            fontSize = 12.sp, color = p.text
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("★".repeat(log.quality) + "☆".repeat(5 - log.quality), fontSize = 11.sp, color = p.accent)
                    }
                    GlassHairline()
                }
            }

            notice?.let { Text(it, fontSize = 12.sp, color = p.accent) }

            InkNotice(
                title = "健康数据只在本机",
                text = "所有健康数据来自 Health Connect 并只保存在本机；健康 AI 只在回答时临时使用这些数字。",
                kind = InkToneKind.Info
            )
        }
    }

    if (showQualityDialog) {
        var quality by remember { mutableStateOf(3) }
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            title = { Text("昨晚睡得怎么样？", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..5).forEach { star ->
                            Text(
                                text = if (star <= quality) "★" else "☆",
                                fontSize = 28.sp,
                                fontFamily = FontFamily.Serif,
                                color = if (star <= quality) p.accent else p.muted,
                                modifier = Modifier.clickable { quality = star }.padding(4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("$quality 星 · 点击星星修改", fontSize = 12.sp, color = p.muted)
                }
            },
            confirmButton = {
                Button(shape = InkButtonShape, onClick = {
                    vm.punchWake(quality)
                    showQualityDialog = false
                }) { Text("完成打卡") }
            },
            dismissButton = {
                OutlinedButton(shape = InkButtonShape, onClick = { showQualityDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun MetricCard(
    title: String, value: String, unit: String, hint: String, modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val p = rememberGlassPalette()
    val cardClick = if (onClick != null) Modifier.clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick) else Modifier
    GlassSurface(modifier = modifier.then(cardClick), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 11.sp, color = p.muted, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                if (onClick != null) Text("›", fontSize = 16.sp, color = p.muted)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = p.text)
                if (unit.isNotBlank()) {
                    Text(unit, fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(start = 3.dp, bottom = 5.dp))
                }
            }
            Text(hint, fontSize = 10.5.sp, color = p.muted, maxLines = 2)
        }
    }
}

/** 0.4.11：今日睡眠值——所有今天结束的睡眠段合计（没有就回退 snapshot 的今日段，再没有显示 --） */
private fun sleepDayValue(summary: SleepDaySummary, snapshot: HealthSnapshot, dayStart: Long): String {
    if (summary.totalMinutes > 0) return minutesText(summary.totalMinutes)
    val snapWake = snapshot.wakeAt
    if (snapWake != null && snapWake >= dayStart) snapshot.sleepMinutes()?.let { return minutesText(it) }
    return if (summary.ongoing) "睡眠中" else "--"
}

/** 0.4.11：今日睡眠明细提示——入睡→起床 + 段数（多段睡眠合计） */
private fun sleepDayHint(summary: SleepDaySummary, snapshot: HealthSnapshot, dayStart: Long): String {
    val first = summary.firstSleepAt?.takeIf { summary.totalMinutes > 0 }
    val last = summary.lastWakeAt?.takeIf { summary.totalMinutes > 0 }
    if (first != null && last != null) {
        return clockFormat.format(Date(first)) + " → " + clockFormat.format(Date(last)) +
            " · " + summary.sessionCount + " 段" + if (summary.ongoing) " · 睡眠中" else ""
    }
    val snapWake = snapshot.wakeAt
    if (snapWake != null && snapWake >= dayStart && snapshot.sleepAt != null) {
        return clockFormat.format(Date(snapshot.sleepAt)) + " → " + clockFormat.format(Date(snapWake))
    }
    return if (summary.ongoing) "正在睡眠" else "今日暂无睡眠记录"
}

private fun minutesText(minutes: Long): String {
    if (minutes <= 0) return "--"
    return String.format(Locale.CHINA, "%d h %02d m", minutes / 60, minutes % 60)
}

@Suppress("unused")
private fun startOfDay(millis: Long): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = millis
    cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}
