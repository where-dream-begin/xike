package com.tomato.clock.ui.screens.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import android.content.Intent
import android.provider.Settings
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.dashboard.AppUsageItem
import com.tomato.clock.domain.dashboard.AppUsageRange
import com.tomato.clock.domain.dashboard.AppUsageSnapshot
import com.tomato.clock.domain.dashboard.CategorySpend
import com.tomato.clock.domain.dashboard.DailyFocusPoint
import com.tomato.clock.domain.dashboard.DashboardData
import com.tomato.clock.domain.dashboard.DashboardViewModel
import com.tomato.clock.domain.dashboard.FocusTimelineItem
import com.tomato.clock.domain.dashboard.ReportBrief
import com.tomato.clock.service.usage.AndroidAppUsageProvider
import com.tomato.clock.domain.state.UserStateJson
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkHairline
import com.tomato.clock.ui.components.InkSectionHead
import com.tomato.clock.ui.components.InkSegmented
import com.tomato.clock.ui.components.InkStatCell
import com.tomato.clock.ui.components.InkTone
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.InkTag
import com.tomato.clock.ui.components.InkTopbar
import com.tomato.clock.ui.theme.InkButtonShape
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 015 数据看板 + 墨刻 Inkwell 视觉（design/inkwell/dashboard.html）：
 * 顶栏 / 分段范围 / 三项汇总 / 专注柱状图 / 三率一览 / 学科排行 / 睡眠折线 / 预算速览 + 类目条形。
 * 零图表库依赖（Box / Canvas 自绘），纯只读聚合。
 */
@Composable
fun DashboardScreen(
    onOpenBudget: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onOpenReport: (() -> Unit)? = null,
    onOpenSleep: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val container = context.appContainer
    val vm: DashboardViewModel = viewModel {
        DashboardViewModel(
            pomodoroRepository = container.pomodoroContainer.pomodoroRepository,
            sleepRepository = container.pomodoroContainer.sleepRepository,
            budgetRepository = container.budgetContainer.budgetRepository,
            todoRepository = container.pomodoroContainer.todoRepository,
            now = { System.currentTimeMillis() },
            reportRepository = container.studyContainer.studyReportRepository,
            appUsageProvider = AndroidAppUsageProvider(context.applicationContext)
        )
    }
    val data by vm.data.collectAsState()
    val isMonth by vm.isMonth.collectAsState()
    // 0.4.10：实时用户画像（StateUpdater 每次专注/完成待办后落库，这里 Room 观察刷新）
    val userProfile by container.studyContainer.userStateRepository.observe().collectAsState(initial = null)

    // 0.4.48：每次回到看板重新查一次前台应用使用时长（含从系统授权页返回后立即刷新）
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshAppUsage()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        InkTopbar(title = "数据看板", trailing = {
            Text(
                text = dateRangeText(data, isMonth),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 2.dp)
            )
            // 018 §3.6：设置页入口（M11）
            IconButton(onClick = { onOpenSettings?.invoke() }) {
                Icon(Icons.Filled.Settings, contentDescription = "设置")
            }
        })
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            InkSegmented(
                options = listOf("本周", "本月"),
                selected = if (isMonth) 1 else 0,
                onSelect = { vm.setMonthRange(it == 1) }
            )

            // 0.4.11：顶部汇总三项全部跟随「本周 / 本月」切换（此前是固定的今日/本周/本月混排，切了也看不出区别）
            val rangePrefix = if (isMonth) "本月" else "本周"
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                InkStatCell(
                    value = data.rangeFocusMinutes.toString(),
                    label = rangePrefix + "专注",
                    modifier = Modifier.weight(1f),
                    valueUnit = "分钟"
                )
                Box(Modifier.width(1.dp).height(40.dp).background(MaterialTheme.colorScheme.outlineVariant))
                InkStatCell(
                    value = data.rangePomodoroCount.toString(),
                    label = rangePrefix + "番茄",
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                    valueUnit = "个"
                )
                Box(Modifier.width(1.dp).height(40.dp).background(MaterialTheme.colorScheme.outlineVariant))
                InkStatCell(
                    value = "¥%.2f".format(data.rangeExpenseCents / 100.0),
                    label = rangePrefix + "支出",
                    modifier = Modifier.weight(1f).padding(start = 12.dp)
                )
            }

            FocusDurationSection(data, isMonth)

            // 0.4.48：前台应用使用时长（今天 / 本周 / 本月）
            AppUsageSection(
                snapshot = data.appUsage,
                onOpenUsageAccess = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                }
            )

            TodayFocusTimelineSection(data.todayTimeline)

            // 三率一览（design/inkwell/dashboard.html）
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                InkSectionHead(title = "三率一览", trailing = {
                    TextButton(shape = InkButtonShape, onClick = { onOpenReport?.invoke() }) {
                        Text("学习报告 →", fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground)
                    }
                })
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RateCard(data.pomodoroCompletionRate, "番茄完成率", Modifier.weight(1f))
                    RateCard(data.todoCompletionRate, "待办完成率", Modifier.weight(1f))
                    RateCard(data.sleepGoalRate, "作息达标率", Modifier.weight(1f))
                }
            }

            ReportDigestSection(data.latestReport, data.recentReports, onOpenReport)

            SubjectRankingSection(data, isMonth)

            SleepSection(data, isMonth, onOpenSleep)

            BudgetSection(data, onOpenBudget)

            UserProfileSection(userProfile?.stateJson)
        }
    }
}

@Composable
private fun TodayFocusTimelineSection(items: List<FocusTimelineItem>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        InkSectionHead(
            title = "今日专注时间轴",
            trailing = {
                val live = items.any { it.ongoing }
                Text(
                    text = "${items.size} 段 · ${items.sumOf { it.minutes }} 分钟" + if (live) "（进行中实时计时）" else "",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )
        if (items.isEmpty()) {
            Text(
                text = "今天还没有专注记录；开始一轮番茄后，这里会按时间排好。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            val fmt = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
            items.forEachIndexed { i, item ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.width(46.dp)) {
                        Text(fmt.format(Instant.ofEpochMilli(item.startAt)), fontSize = 12.sp, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold)
                        Text(
                            when {
                                item.ongoing -> "进行中"
                                item.endAt > item.startAt -> fmt.format(Instant.ofEpochMilli(item.endAt))
                                else -> "进行中"
                            },
                            fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(Modifier.width(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.padding(top = 5.dp).size(8.dp).background(
                                if (item.completed || item.ongoing) InkTone.Accent else MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(50)
                            )
                        )
                        if (i != items.lastIndex) {
                            Box(Modifier.width(1.dp).height(38.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        }
                    }
                    Column(Modifier.weight(1f).padding(start = 6.dp, bottom = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = item.label,
                                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                            )
                            InkTag(
                                text = when {
                                    item.ongoing -> "进行中"
                                    item.completed -> "完成"
                                    item.endAt <= item.startAt -> "进行中"
                                    else -> "未完成"
                                },
                                kind = when {
                                    item.completed -> InkToneKind.Success
                                    item.ongoing -> InkToneKind.Accent
                                    else -> InkToneKind.Neutral
                                }
                            )
                        }
                        Text(
                            text = "${item.subject} · " + if (item.ongoing) "已专注 ${item.minutes} 分钟" else "${item.minutes} 分钟",
                            fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportDigestSection(latest: ReportBrief?, recent: List<ReportBrief>, onOpenReport: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InkSectionHead(title = "学习报告", trailing = {
            if (onOpenReport != null) {
                TextButton(shape = InkButtonShape, onClick = onOpenReport) {
                    Text("全部报告 →", fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground)
                }
            }
        })
        if (latest == null) {
            Text(
                text = "还没有学习报告。完成今日学习后，可在「精力报告」里生成第一份。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(latest.date, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                InkTag(text = latest.classification.ifBlank { "学习状态" }, kind = if (latest.score >= 80) InkToneKind.Success else InkToneKind.Accent)
                Spacer(Modifier.weight(1f))
                Text("${latest.score}", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = MaterialTheme.colorScheme.onBackground)
                Text(" 分", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 9.dp))
            }
            Text(
                text = latest.summary.ifBlank { "（本日报告暂无文字总结）" },
                fontSize = 13.sp, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 5, overflow = TextOverflow.Ellipsis
            )
            if (recent.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("最近：", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    recent.drop(1).forEach { r ->
                        InkTag(text = "${r.date.takeLast(5)} · ${r.score}分", kind = InkToneKind.Neutral)
                    }
                }
            }
        }
    }
}

/** 0.4.48：今天 / 本周 / 本月 前台应用使用时长（按应用排行 + 占比条） */
@Composable
private fun AppUsageSection(snapshot: AppUsageSnapshot, onOpenUsageAccess: () -> Unit) {
    var rangeIndex by rememberSaveable { mutableIntStateOf(0) }
    val range = when (rangeIndex) {
        0 -> AppUsageRange.TODAY
        1 -> AppUsageRange.WEEK
        else -> AppUsageRange.MONTH
    }
    val items = snapshot.listFor(range)
    val total = items.sumOf { it.foregroundMillis }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InkSectionHead(
            title = "前台应用使用时长",
            trailing = {
                if (snapshot.hasPermission) {
                    Text(
                        text = "${range.label}合计 ${formatUsageDuration(total)}",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
        InkSegmented(
            options = AppUsageRange.values().map { it.label },
            selected = rangeIndex,
            onSelect = { rangeIndex = it }
        )
        when {
            !snapshot.hasPermission -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "尚未授予「使用情况访问权限」，无法读取前台应用使用时长。授权后回到本页会自动刷新。",
                        fontSize = 13.sp, lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(shape = InkButtonShape, onClick = onOpenUsageAccess) {
                        Text("去授权使用情况访问", fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground)
                    }
                }
            }
            items.isEmpty() -> {
                Text(
                    text = if (range == AppUsageRange.TODAY) "今天还没有记录到前台应用使用（至少使用 1 分钟才会出现）"
                    else "${range.label}还没有记录到前台应用使用",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
            else -> {
                val topMillis = items.first().foregroundMillis.coerceAtLeast(1L)
                items.forEach { item ->
                    AppUsageRow(item = item, totalMillis = total, topMillis = topMillis)
                }
                Text(
                    text = "统计不含习刻自身与桌面/系统界面；数据来自系统使用情况访问，只在本地汇总。",
                    fontSize = 11.sp, lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun AppUsageRow(item: AppUsageItem, totalMillis: Long, topMillis: Long) {
    val share = if (totalMillis > 0) (item.foregroundMillis * 100 / totalMillis).toInt() else 0
    val fraction = (item.foregroundMillis.toFloat() / topMillis).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = item.label,
                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${formatUsageDuration(item.foregroundMillis)} · ${share}%",
                fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box(
            Modifier.fillMaxWidth().height(4.dp)
                .background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
        ) {
            Box(
                Modifier.fillMaxWidth(fraction).height(4.dp)
                    .background(InkTone.Accent, RoundedCornerShape(50))
            )
        }
    }
}

/** 时长格式化：<1 分钟 / 45分钟 / 1小时5分 / 12小时 */
private fun formatUsageDuration(millis: Long): String {
    val totalMinutes = millis / 60_000L
    if (totalMinutes <= 0L) return "不足1分钟"
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "${hours}小时${minutes}分"
        hours > 0L -> "${hours}小时"
        else -> "${minutes}分钟"
    }
}

/** 专注时长：本周 7 根柱（今日朱砂）/ 本月按周分桶；柱顶值标注、柱底轴标签、峰值说明 */
@Composable
private fun FocusDurationSection(data: DashboardData, isMonth: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InkSectionHead(
            title = "专注时长",
            trailing = {
                Text(
                    text = (if (isMonth) "本月合计 " else "本周合计 ") + "${data.rangeFocusMinutes} 分钟",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )
        val bars = data.focusBars
        if (bars.all { it.minutes == 0 }) {
            Text(
                text = if (isMonth) "本月还没有专注记录" else "本周还没有专注记录",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp)
            )
        } else {
            FocusBars(bars, isMonth)
            val peak = bars.maxByOrNull { it.minutes }
            if (peak != null) {
                val peakLabel = if (isMonth) bucketWeekLabel(peak.dayStartMillis) else weekdayChar(peak.dayStartMillis)
                Text(
                    text = if (isMonth)
                        "当前周以朱砂标出 · ${peakLabel}是本月峰值 ${peak.minutes} 分钟"
                    else
                        "今日以朱砂标出 · ${peakLabel}是本周峰值 ${peak.minutes} 分钟",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FocusBars(bars: List<DailyFocusPoint>, isMonth: Boolean) {
    val maxMinutes = bars.maxOf { it.minutes }.coerceAtLeast(1)
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().height(148.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            bars.forEachIndexed { i, point ->
                val highlight = i == bars.lastIndex
                val barColor = if (highlight) InkTone.Accent else MaterialTheme.colorScheme.outline
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = point.minutes.toString(),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(3.dp))
                    val barHeight = (110f * point.minutes / maxMinutes).coerceAtLeast(2f).dp
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(barHeight)
                            .background(barColor, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            bars.forEach { point ->
                Text(
                    text = if (isMonth) bucketDayLabel(point.dayStartMillis) else weekdayChar(point.dayStartMillis),
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** 三率卡：56dp 环（Canvas 画弧）+ 百分比 + 标签 */
@Composable
private fun RateCard(percent: Int, label: String, modifier: Modifier = Modifier) {
    val p = percent.coerceIn(0, 100)
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    val accent = InkTone.Accent
    Column(
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(3.dp))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(modifier = Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 6.dp.toPx()
                drawArc(
                    color = trackColor,
                    startAngle = -90f, sweepAngle = 360f, useCenter = false,
                    style = Stroke(width = stroke)
                )
                if (p > 0) {
                    drawArc(
                        color = accent,
                        startAngle = -90f, sweepAngle = 360f * p / 100f, useCenter = false,
                        style = Stroke(width = stroke)
                    )
                }
            }
            Text(
                text = "$p%",
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        Text(text = label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 学科专注排行：序号（首项朱砂）+ 学科名（宋体）+「最多」标签 + 分钟/番茄 */
@Composable
private fun SubjectRankingSection(data: DashboardData, isMonth: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InkSectionHead(
            title = "学科专注排行",
            trailing = {
                Text(
                    text = if (isMonth) "本月" else "本周",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )
        val rows = data.subjectRanking.take(4)
        if (rows.isEmpty()) {
            Text(
                text = if (isMonth) "本月还没有学科专注记录" else "本周还没有学科专注记录",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            rows.forEachIndexed { i, item ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "%02d".format(i + 1),
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = if (i == 0) InkTone.Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(32.dp)
                    )
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = item.subject,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (i == 0) InkTag("最多", InkToneKind.Accent)
                    }
                    Text(
                        text = "${item.minutes} 分钟 · ${item.pomodoros} 个番茄",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (i != rows.lastIndex) InkHairline()
            }
        }
    }
}

/** 近 7 日睡眠折线图（Canvas 自绘）：y 钳制 [4h,10h]，无记录日空缺跳过不补 0 */
@Composable
private fun SleepSection(data: DashboardData, isMonth: Boolean, onOpenSleep: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InkSectionHead(title = "睡眠时长", trailing = {
            TextButton(shape = InkButtonShape, onClick = { onOpenSleep?.invoke() }) {
                Text("作息记录 →", fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground)
            }
        })
        Text(
            text = (if (isMonth) "本月" else "本周") + " · 单位：小时（无打卡日不连线）",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (data.sleepLine.isEmpty()) {
            Text(
                text = "还没有睡眠打卡记录",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        } else {
            SleepLineChart(data)
        }
    }
}

@Composable
private fun SleepLineChart(data: DashboardData) {
    val lineColor = MaterialTheme.colorScheme.onBackground
    val pointColor = InkTone.Accent
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    // 0.4.11：横轴按当前范围（本周/本月）的实际起止映射——原来固定按 7 天，切到本月会把所有点挤到最右
    val windowStart = data.rangeStartMillis.takeIf { it > 0L } ?: data.focusBars.firstOrNull()?.dayStartMillis
    val windowEnd = data.rangeEndMillis.takeIf { it > 0L } ?: windowStart?.plus(7 * 86_400_000L)
    Canvas(modifier = Modifier.fillMaxWidth().height(150.dp)) {
        val points = data.sleepLine
        if (points.isEmpty() || windowStart == null || windowEnd == null) return@Canvas
        val padH = 40f
        val usableW = size.width - padH * 2
        val usableH = size.height - 34f
        val spanDays = ((windowEnd - windowStart) / 86_400_000L).coerceAtLeast(1L)
        fun xOf(dayStart: Long): Float {
            val idx = ((dayStart - windowStart) / 86_400_000L).coerceIn(0, spanDays - 1)
            return if (spanDays <= 1L) padH + usableW / 2f else padH + usableW * idx / (spanDays - 1).toFloat()
        }
        fun yOf(hours: Double): Float {
            val h = hours.coerceIn(4.0, 10.0)
            return (usableH * (1 - (h - 4.0) / 6.0)).toFloat()
        }
        val path = Path()
        var prevDay: Long? = null
        points.forEach { p ->
            val x = xOf(p.dayStartMillis)
            val y = yOf(p.hours)
            if (prevDay == null || p.dayStartMillis - prevDay!! != 86_400_000L) path.moveTo(x, y)
            else path.lineTo(x, y)
            prevDay = p.dayStartMillis
        }
        drawPath(path = path, color = lineColor, style = Stroke(width = 5f))
        points.forEach { p ->
            drawCircle(color = pointColor, radius = 6f, center = Offset(xOf(p.dayStartMillis), yOf(p.hours)))
        }
        val paint = android.graphics.Paint().apply {
            textSize = 26f
            isAntiAlias = true
            color = labelColor
        }
        val first = points.first()
        val last = points.last()
        drawContext.canvas.nativeCanvas.drawText(
            dateLabel(first.dayStartMillis), xOf(first.dayStartMillis) - 30f, size.height - 8f, paint
        )
        drawContext.canvas.nativeCanvas.drawText(
            dateLabel(last.dayStartMillis), xOf(last.dayStartMillis) - 30f, size.height - 8f, paint
        )
    }
}

/** 预算速览 + 本月支出类别占比（015 要求的三类图表之一） */
@Composable
private fun BudgetSection(data: DashboardData, onOpenBudget: (() -> Unit)?) {
    val limit = data.monthBudgetLimitCents
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InkSectionHead(title = "预算速览", trailing = {
            TextButton(shape = InkButtonShape, onClick = { onOpenBudget?.invoke() }) {
                Text("去记账 →", fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground)
            }
        })
        val spent = data.monthExpenseCents
        if (limit > 0L) {
            val percent = (spent * 100 / limit).toInt().coerceIn(0, 999)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "本月已花 ¥%,.0f / ¥%,.0f".format(spent / 100.0, limit / 100.0),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
                InkTag(
                    text = "$percent%",
                    kind = if (percent >= 100) InkToneKind.Accent else InkToneKind.Warning
                )
            }
            Box(
                modifier = Modifier.fillMaxWidth().height(10.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(2.dp))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((spent.toFloat() / limit).coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(InkTone.WarningFill, RoundedCornerShape(2.dp))
                )
            }
        } else {
            Text(
                text = "本月已花 ¥%,.0f · 尚未设置月度限额".format(spent / 100.0),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "本月支出类别占比",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (data.budgetBars.isEmpty()) {
            Text(
                text = "本月暂无支出记录",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            BudgetBarChart(data.budgetBars)
        }
    }
}

/** 0.4.10 用户画像：本地实时建模的六维投影（每次专注结束 / 完成待办后自动重建）。 */
@Composable
private fun UserProfileSection(stateJson: String?) {
    val profile = remember(stateJson) { stateJson?.let { UserStateJson.parseOrNull(it) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InkSectionHead(title = "用户画像 · 实时建模", trailing = {
            Text(
                text = profile?.updatedAt?.takeIf { it > 0 }?.let {
                    "更新 " + SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(it))
                } ?: "未生成",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        })
        if (profile == null) {
            Text(
                text = "完成一次专注或待办后自动生成画像。",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            return@Column
        }
        // 0.4.12：多维度综合评定（专注/执行/记忆/能力/目标/节律加权）
        val ev = profile.evaluation
        if (ev.dimensionScores.isNotEmpty() || ev.overallScore > 0) {
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("综合评定", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Text(ev.overallScore.toString(), fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 28.sp, color = MaterialTheme.colorScheme.onBackground)
                        Text(" 分 · " + ev.level.ifBlank { "样本还少" }, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box(Modifier.fillMaxWidth().height(6.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(3.dp))) {
                        Box(Modifier.fillMaxWidth((ev.overallScore / 100f).coerceIn(0f, 1f)).fillMaxHeight().background(InkTone.Accent, RoundedCornerShape(3.dp)))
                    }
                    Text("数据覆盖 ${ev.confidence}% · " + (if (ev.highlights.isNotEmpty()) "强项 " + ev.highlights.joinToString("、") else "继续积累数据后会更准"), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (ev.weakSpots.isNotEmpty()) Text("待加强：" + ev.weakSpots.joinToString("、"), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("多维评分：" + ev.dimensionScores.entries.joinToString("  ") { it.key + " " + it.value }, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
                }
            }
        }
        val f = profile.focus
        val focusValue = if (f.dailyAvgMinutes <= 0 && f.completionRate <= 0.0) "近 7 天无专注记录"
        else "日均 ${f.dailyAvgMinutes} 分 · 完成率 ${"%.0f".format(f.completionRate * 100)}%" +
            (f.peakHours.firstOrNull()?.let { " · 高峰 $it" } ?: "") +
            " · 实际/计划 ${"%.0f".format(f.planVsActual * 100)}%"
        val t = profile.todoState
        val todoValue = "近 7 天完成 ${t.done7d} 条" +
            (if (t.overdue.isNotEmpty()) " · 逾期 ${t.overdue.size}" else "") +
            (if (t.repeatedSkip.isNotEmpty()) " · 反复跳过 ${t.repeatedSkip.size}" else "")
        val perfValue = listOfNotNull(
            profile.performance.strongPoints.takeIf { it.isNotEmpty() }?.let { "强项 " + shortList(it) },
            profile.performance.weakPoints.takeIf { it.isNotEmpty() }?.let { "薄弱点 " + shortList(it) }
        ).joinToString("；").ifBlank { "—" }
        val ab = profile.ability
        val abilityBasis = ab.basis.ifEmpty {
            listOfNotNull(
                ab.knowledgeMastery.takeIf { it > 0 }?.let { "知识点掌握 $it%" },
                ab.recallRate.takeIf { it > 0 }?.let { "复习正确率 $it%" }
            )
        }
        val abilityValue = listOfNotNull(
            ab.score.takeIf { it > 0 }?.let { "能力分 $it/100（${ab.level}）" },
            abilityBasis.takeIf { it.isNotEmpty() }?.let { "评分依据：" + it.joinToString("、") },
            ab.tooHard.takeIf { it.isNotEmpty() }?.let { "偏难 " + shortList(it) },
            ab.tooEasy.takeIf { it.isNotEmpty() }?.let { "偏易 " + shortList(it) }
        ).joinToString("；").ifBlank { "—" }
        val mem = profile.memory
        val memoryValue = listOfNotNull(
            mem.score.takeIf { it > 0 || mem.knowledgeCount > 0 || mem.cardCount > 0 || mem.longTermCount > 0 }?.let { "记忆分 $it/100（${mem.level}）" },
            mem.knowledgeCount.takeIf { it > 0 }?.let { "知识点 $it 个 · 平均掌握 ${mem.knowledgeMastery}%" },
            mem.longTermCount.takeIf { it > 0 }?.let { "长期记忆 $it 条" + (if (mem.memoryTopics.isNotEmpty()) "（" + shortList(mem.memoryTopics, 3, 16) + "）" else "") },
            mem.cardCount.takeIf { it > 0 }?.let { "记忆卡片 $it 张 · 待复习 ${mem.dueCount} 张" },
            mem.reviewLogs30d.takeIf { it > 0 }?.let { "近30天复习 $it 次 · 正确率 ${mem.recallRate}%" },
            mem.weakKnowledge.takeIf { it.isNotEmpty() }?.let { "薄弱知识点 " + shortList(it) },
            mem.strongKnowledge.takeIf { it.isNotEmpty() }?.let { "已掌握 " + shortList(it) }
        ).joinToString("；").ifBlank { "暂无记忆数据" }
        val g = profile.goalState
        val goalValue = if (g.active <= 0) "暂无进行中目标"
        else "进行中 ${g.active} 个" +
            (if (g.nearestDeadlineDays >= 0) " · 最近截止 ${g.nearestDeadlineDays} 天" else "") +
            (g.atRisk.takeIf { it.isNotEmpty() }?.let { " · 风险 " + shortList(it, 3, 18) } ?: "")
        val c = profile.constraints
        val consValue = "睡眠 ${c.sleepHours} h · 月支出 ¥%.2f".format(c.budgetMonthCents / 100.0) +
            (c.deviceLimits.takeIf { it.isNotEmpty() }?.let { " · 限制 " + shortList(it, 2, 18) } ?: "")
        ProfileRow("专注", focusValue)
        ProfileRow("待办", todoValue)
        ProfileRow("表现", perfValue)
        ProfileRow("记忆", memoryValue)
        ProfileRow("能力", abilityValue)
        ProfileRow("目标", goalValue)
        ProfileRow("约束", consValue)
        Text(
            text = "本地实时建模：每次专注结束 / 完成待办 / 打开看板时按最新事实重建，数据不出手机。",
            fontSize = 11.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/** 0.4.10：画像列表在卡片里做紧凑展示（AI 上下文仍看完整值）。 */
private fun shortList(items: List<String>, maxItems: Int = 4, itemChars: Int = 26): String =
    items.take(maxItems).joinToString("、") { if (it.length > itemChars) it.take(itemChars) + "…" else it } +
        (if (items.size > maxItems) " 等 ${items.size} 项" else "")

@Composable
private fun ProfileRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(44.dp).padding(top = 1.dp)
        )
        Text(
            text = value,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
    }
}

/** 本月支出类别横向条形图：降序、金额右对齐、最多 6 行其余并入「其他」 */
@Composable
private fun BudgetBarChart(bars: List<CategorySpend>) {
    val maxCents = bars.maxOf { it.amountCents }.coerceAtLeast(1L)
    val rows = if (bars.size > 6) {
        bars.take(5) + CategorySpend("其他", bars.drop(5).sumOf { it.amountCents })
    } else bars
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(text = item.category, fontSize = 13.sp, modifier = Modifier.width(72.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(12.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(2.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((item.amountCents.toFloat() / maxCents).coerceIn(0.01f, 1f))
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                    )
                }
                Text(
                    text = "¥%.2f".format(item.amountCents / 100.0),
                    fontSize = 12.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(84.dp)
                )
            }
        }
    }
}

private val dateFmt = DateTimeFormatter.ofPattern("MM-dd")

private fun dateRangeText(data: DashboardData, isMonth: Boolean): String {
    val first = data.focusBars.firstOrNull()?.dayStartMillis ?: return ""
    if (isMonth) return "%d 月".format(monthOf(first))
    val last = data.focusBars.lastOrNull()?.dayStartMillis ?: return ""
    return dateFmt.format(Instant.ofEpochMilli(first).atZone(ZoneId.systemDefault()).toLocalDate()) +
        " → " +
        dateFmt.format(Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault()).toLocalDate())
}

private fun weekdayChar(dayStartMillis: Long): String =
    when (Instant.ofEpochMilli(dayStartMillis).atZone(ZoneId.systemDefault()).dayOfWeek) {
        DayOfWeek.MONDAY -> "一"
        DayOfWeek.TUESDAY -> "二"
        DayOfWeek.WEDNESDAY -> "三"
        DayOfWeek.THURSDAY -> "四"
        DayOfWeek.FRIDAY -> "五"
        DayOfWeek.SATURDAY -> "六"
        DayOfWeek.SUNDAY -> "日"
    }

private fun monthOf(millis: Long): Int =
    Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.MONTH) + 1

private fun bucketDayLabel(dayStartMillis: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = dayStartMillis }
    val startDay = cal.get(Calendar.DAY_OF_MONTH)
    val lastDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    return "$startDay-${minOf(startDay + 6, lastDay)}"
}

private fun bucketWeekLabel(dayStartMillis: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = dayStartMillis }
    val week = (cal.get(Calendar.DAY_OF_MONTH) - 1) / 7 + 1
    return "第 ${week} 周"
}

private fun dateLabel(dayStartMillis: Long): String = dateFmt.format(
    Instant.ofEpochMilli(dayStartMillis).atZone(ZoneId.systemDefault()).toLocalDate()
)
