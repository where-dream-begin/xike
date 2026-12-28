package com.tomato.clock.ui.screens.health

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.health.connect.client.records.SleepSessionRecord
import com.tomato.clock.service.health.HealthConnectGateway
import com.tomato.clock.service.health.HeartRatePoint
import com.tomato.clock.service.health.SleepStageSpan
import com.tomato.clock.service.health.SleepSessionDetail
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkTopbar
import com.tomato.clock.ui.components.InkTone
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.theme.rememberGlassPalette
import com.tomato.clock.di.appContainer
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val hdClock = SimpleDateFormat("HH:mm", Locale.CHINA)
private val hdDate = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

/** 0.4.11：Health Connect 四类详情页（sleep / steps / heart / calories）。 */
@Composable
fun HealthDetailScreen(metric: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val p = rememberGlassPalette()
    val gateway = remember { container.healthConnectGateway }
    val availability = remember { gateway.availability() }
    val settings by container.settingsRepository.settings.collectAsState(initial = com.tomato.clock.data.datastore.AppSettings())
    val nowMs = remember { System.currentTimeMillis() }
    val dayStart = remember { hdStartOfDay(nowMs) }

    var loading by remember { mutableStateOf(true) }
    var granted by remember { mutableStateOf(false) }
    var sleepSessions by remember { mutableStateOf<List<SleepSessionDetail>>(emptyList()) }
    var stepsHour by remember { mutableStateOf(LongArray(24)) }
    var heartPoints by remember { mutableStateOf<List<HeartRatePoint>>(emptyList()) }
    var caloriesHour by remember { mutableStateOf(DoubleArray(24)) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(metric, settings.healthConnectEnabled) {
        loading = true
        if (availability != HealthConnectGateway.Availability.Available) { loading = false; return@LaunchedEffect }
        if (!gateway.hasAllPermissions()) { granted = false; loading = false; return@LaunchedEffect }
        granted = true
        when (metric) {
            "sleep" -> sleepSessions = gateway.readSleepSessionsToday(dayStart, nowMs)
            "steps" -> stepsHour = gateway.readTodayStepsByHour(dayStart, nowMs)
            "heart" -> heartPoints = gateway.readTodayHeartRateSamples(dayStart, nowMs)
            "calories" -> caloriesHour = gateway.readTodayCaloriesByHour(dayStart, nowMs)
        }
        loaded = true
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        InkTopbar(title = when (metric) {
            "sleep" -> "睡眠周期"
            "steps" -> "步数 · 每小时"
            "heart" -> "心率 · 今日走势"
            "calories" -> "消耗 · 每小时"
            else -> "健康详情"
        }, onBack = onClose)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp).padding(top = 8.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (availability != HealthConnectGateway.Availability.Available) {
                hdNote("此设备未安装或需要更新 Health Connect，暂时无法读取详细数据。")
            } else if (!loading && !granted) {
                hdNote("还没有 Health Connect 读取权限。请回到「健康」页点击授权连接，再来查看详情。")
            } else if (loading) {
                Text("正在读取 Health Connect…", fontSize = 13.sp, color = p.muted)
            } else {
                when (metric) {
                    "sleep" -> SleepDetailBody(sleepSessions, dayStart)
                    "steps" -> HourlyDetailBody(stepsHour.map { it.toDouble() }, "步", "步数", "每小时步数", "步")
                    "heart" -> HeartDetailBody(heartPoints, dayStart)
                    "calories" -> HourlyDetailBody(caloriesHour.toList(), "千卡", "活动消耗", "每小时活动消耗", "千卡")
                }
                if (metric == "sleep") hdNote("Health Connect 支持睡眠分期，但要看你的数据源有没有写入：只写入睡/醒来的来源（常见于 Gadgetbridge 基础睡眠）不会显示深睡/浅睡/REM。")
                else hdNote("数据来自 Health Connect 的今日记录；没有记录的时间段显示为 0。")
            }
        }
    }
}

@Composable
private fun hdNote(text: String) {
    val p = rememberGlassPalette()
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Text(text, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun SleepDetailBody(sessions: List<SleepSessionDetail>, dayStart: Long) {
    val p = rememberGlassPalette()
    val total = sessions.sumOf { it.durationMinutes }
    val stagesAll = sessions.flatMap { it.stages }
    if (sessions.isEmpty()) {
        Text("今天还没有结束的睡眠记录。", fontSize = 13.sp, color = p.muted, modifier = Modifier.padding(vertical = 16.dp))
        return
    }
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("今日睡眠", fontSize = 11.sp, color = p.muted)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(hdMinutes(total), fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = p.text)
                Spacer(Modifier.width(8.dp))
                Text("${sessions.size} 段 · ${hdClock.format(Date(sessions.first().sleepAt))} → ${hdClock.format(Date(sessions.last().wakeAt))}", fontSize = 12.sp, color = p.muted)
            }
            Text("今天结束的全部睡眠段都计入（含昨夜跨零点的一段）", fontSize = 11.sp, color = p.muted)
        }
    }
    if (stagesAll.isNotEmpty()) {
        SleepStageSummary(stagesAll)
    }
    Text("睡眠周期", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = p.text)
    sessions.forEachIndexed { i, s ->
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("第 ${i + 1} 段", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.width(8.dp))
                    Text("${hdClock.format(Date(s.sleepAt))} → ${hdClock.format(Date(s.wakeAt))}", fontSize = 12.sp, color = p.muted)
                    Spacer(Modifier.weight(1f))
                    Text(hdMinutes(s.durationMinutes), fontSize = 12.sp, color = p.text)
                }
                SleepStageBar(s)
                if (s.stages.isEmpty()) {
                    Text("这段睡眠没有睡眠分期数据（数据源未提供）", fontSize = 11.sp, color = p.muted)
                }
            }
        }
    }
}

@Composable
private fun SleepStageSummary(stages: List<SleepStageSpan>) {
    val p = rememberGlassPalette()
    val byLabel = stages.groupBy { hdStageLabel(it.stage) }.mapValues { (_, list) ->
        list.sumOf { (it.endMs - it.startMs) / 60_000L }
    }.toList().sortedByDescending { it.second }
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("睡眠分期合计", fontSize = 12.sp, color = p.muted)
            byLabel.forEach { (label, minutes) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(hdStageColor(stages.first { hdStageLabel(it.stage) == label }.stage)))
                    Spacer(Modifier.width(6.dp))
                    Text(label, fontSize = 12.sp, color = p.text, modifier = Modifier.width(70.dp))
                    Text(hdMinutes(minutes), fontSize = 12.sp, color = p.muted)
                }
            }
        }
    }
}

@Composable
private fun SleepStageBar(session: SleepSessionDetail) {
    val total = (session.wakeAt - session.sleepAt).coerceAtLeast(1L)
    val spans = if (session.stages.isNotEmpty()) session.stages
        else listOf(SleepStageSpan(session.sleepAt, session.wakeAt, -1))
    val p = rememberGlassPalette()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(8.dp))) {
            spans.forEach { span ->
                val weight = ((span.endMs - span.startMs).toFloat() / total).coerceAtLeast(0.0001f)
                Box(Modifier.weight(weight).height(22.dp).background(hdStageColor(span.stage)))
            }
        }
        if (session.stages.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(SleepSessionRecord.STAGE_TYPE_DEEP, SleepSessionRecord.STAGE_TYPE_LIGHT, SleepSessionRecord.STAGE_TYPE_REM, SleepSessionRecord.STAGE_TYPE_AWAKE).forEach { st ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(hdStageColor(st)))
                        Spacer(Modifier.width(3.dp))
                        Text(hdStageLabel(st), fontSize = 10.sp, color = p.muted)
                    }
                }
            }
        }
    }
}

private fun hdStageLabel(stage: Int): String = when (stage) {
    SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> "清醒"
    SleepSessionRecord.STAGE_TYPE_DEEP -> "深睡"
    SleepSessionRecord.STAGE_TYPE_LIGHT -> "浅睡"
    SleepSessionRecord.STAGE_TYPE_REM -> "REM"
    SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> "离床"
    SleepSessionRecord.STAGE_TYPE_SLEEPING, SleepSessionRecord.STAGE_TYPE_UNKNOWN -> "睡眠"
    else -> "未分期"
}

private fun hdStageColor(stage: Int): Color = when (stage) {
    SleepSessionRecord.STAGE_TYPE_DEEP -> Color(0xFF4E5D94)
    SleepSessionRecord.STAGE_TYPE_LIGHT -> Color(0xFF7DA7C9)
    SleepSessionRecord.STAGE_TYPE_REM -> Color(0xFF9B7EDE)
    SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> Color(0xFFD98B5F)
    SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> Color(0xFFB0A7A0)
    else -> Color(0xFF6E7B8B)
}

@Composable
private fun HourlyDetailBody(values: List<Double>, unit: String, title: String, chartTitle: String, unitShort: String) {
    val p = rememberGlassPalette()
    val total = values.sum()
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("今日 · $title", fontSize = 11.sp, color = p.muted)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (unit == "步") total.toLong().toString() else String.format(Locale.CHINA, "%.0f", total), fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = p.text)
                Spacer(Modifier.width(4.dp))
                Text(unit, fontSize = 12.sp, color = p.muted)
            }
        }
    }
    Text(chartTitle, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = p.text)
    val maxValue = values.maxOrNull() ?: 0.0
    if (maxValue <= 0.0) {
        Text("今天还没有${title}记录。", fontSize = 13.sp, color = p.muted, modifier = Modifier.padding(vertical = 16.dp))
        return
    }
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth().height(150.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                values.forEachIndexed { hour, v ->
                    val barHeight = (110.0 * v / maxValue).coerceAtLeast(if (v > 0) 4.0 else 1.0).toFloat().dp
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(barHeight).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(if (hour == values.indexOfFirst { it == maxValue } && v == maxValue) InkTone.Accent else MaterialTheme.colorScheme.outline))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("0 时", fontSize = 10.sp, color = p.muted, modifier = Modifier.weight(1f))
                Text("6 时", fontSize = 10.sp, color = p.muted, modifier = Modifier.weight(1f))
                Text("12 时", fontSize = 10.sp, color = p.muted, modifier = Modifier.weight(1f))
                Text("18 时", fontSize = 10.sp, color = p.muted, modifier = Modifier.weight(1f))
                Text("23 时", fontSize = 10.sp, color = p.muted, modifier = Modifier.weight(1f))
            }
            Text("峰值 ${if (unit == "步") maxValue.toLong().toString() else String.format(Locale.CHINA, "%.0f", maxValue)} $unitShort · 共 24 小时", fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun HeartDetailBody(points: List<HeartRatePoint>, dayStart: Long) {
    val p = rememberGlassPalette()
    if (points.isEmpty()) {
        Text("今天还没有心率样本。", fontSize = 13.sp, color = p.muted, modifier = Modifier.padding(vertical = 16.dp))
        return
    }
    val minBpm = points.minOf { it.bpm }
    val maxBpm = points.maxOf { it.bpm }
    val avgBpm = points.sumOf { it.bpm.toLong() } / points.size
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("今日心率 · 共 ${points.size} 个样本", fontSize = 11.sp, color = p.muted)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(avgBpm.toString(), fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = p.text)
                Spacer(Modifier.width(4.dp))
                Text("bpm 平均", fontSize = 12.sp, color = p.muted)
                Spacer(Modifier.weight(1f))
                Text("最低 $minBpm · 最高 $maxBpm", fontSize = 11.sp, color = p.muted)
            }
        }
    }
    Text("心率折线", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = p.text)
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 14.dp)) {
            HeartLineChart(points)
        }
    }
}

@Composable
private fun HeartLineChart(points: List<HeartRatePoint>) {
    val p = rememberGlassPalette()
    // 样本可能几千个：等距下采样到 ≤ 240 个点画线
    val series = remember(points) {
        if (points.size <= 240) points else {
            val step = points.size / 240.0
            (0 until 240).map { i -> points[(i * step).toInt().coerceIn(0, points.size - 1)] }
        }
    }
    val minBpm = (series.minOf { it.bpm } - 5).coerceAtLeast(20)
    val maxBpm = (series.maxOf { it.bpm } + 5).coerceAtLeast(minBpm + 10)
    val t0 = series.first().timeMs
    val t1 = series.last().timeMs.coerceAtLeast(t0 + 1)
    val line = MaterialTheme.colorScheme.onBackground
    val dot = InkTone.Accent
    Canvas(Modifier.fillMaxWidth().height(190.dp)) {
        val padL = 8f; val padR = 8f; val padT = 10f; val padB = 16f
        val w = size.width - padL - padR
        val h = size.height - padT - padB
        fun xOf(t: Long) = padL + w * ((t - t0).toFloat() / (t1 - t0).toFloat())
        fun yOf(bpm: Int) = padT + h * (1f - (bpm - minBpm).toFloat() / (maxBpm - minBpm).toFloat())
        val path = androidx.compose.ui.graphics.Path()
        series.forEachIndexed { i, pt ->
            val x = xOf(pt.timeMs); val y = yOf(pt.bpm)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path = path, color = line, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f))
        series.forEach { pt -> drawCircle(color = dot, radius = 2.5f, center = androidx.compose.ui.geometry.Offset(xOf(pt.timeMs), yOf(pt.bpm))) }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(hdClock.format(Date(t0)), fontSize = 10.sp, color = p.muted)
        Spacer(Modifier.weight(1f))
        Text("${series.minOf { it.bpm }}–${series.maxOf { it.bpm }} bpm", fontSize = 10.sp, color = p.muted)
        Spacer(Modifier.weight(1f))
        Text(hdClock.format(Date(t1)), fontSize = 10.sp, color = p.muted)
    }
}

private fun hdMinutes(minutes: Long): String {
    if (minutes <= 0) return "0 m"
    return String.format(Locale.CHINA, "%d h %02d m", minutes / 60, minutes % 60)
}

private fun hdStartOfDay(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis