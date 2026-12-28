package com.tomato.clock.ui.screens.analyze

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.data.db.StudyReportEntity
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.analyze.ButlerReviewText
import com.tomato.clock.domain.analyze.DailySummaryGenerator
import com.tomato.clock.domain.analyze.PlanAdjustment
import com.tomato.clock.domain.analyze.SummaryMerger
import com.tomato.clock.domain.analyze.SummaryViewModel
import com.tomato.clock.ui.components.InkKicker
import com.tomato.clock.ui.components.InkMarkdownText
import com.tomato.clock.ui.components.InkNotice
import com.tomato.clock.ui.components.InkSectionHead
import com.tomato.clock.ui.components.InkTag
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.InkTopbar
import com.tomato.clock.ui.theme.InkButtonShape
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 报告详情页（014 §3.5，墨刻对齐 design/inkwell/report.html）：
 * date=null 展示 observeLatest；否则按 date 一次性读取。特稿区 + 手动「生成今日总结」+ 分学科卡片。
 */
@Composable
fun ReportDetailScreen(date: String?, onClose: () -> Unit, onOpenSplit: (Long) -> Unit = {}) {
    val container = LocalContext.current.appContainer
    val vm: SummaryViewModel = viewModel {
        SummaryViewModel(
            todoRepository = container.pomodoroContainer.todoRepository,
            pomodoroRepository = container.pomodoroContainer.pomodoroRepository,
            sleepRepository = container.pomodoroContainer.sleepRepository,
            notePhotoRepository = container.studyContainer.notePhotoRepository,
            reviewCardRepository = container.studyContainer.reviewCardRepository,
            reviewLogRepository = container.studyContainer.reviewLogRepository,
            studyReportRepository = container.studyContainer.studyReportRepository,
            settingsRepository = container.settingsRepository,
            generator = DailySummaryGenerator(container.aiClient),
            now = { System.currentTimeMillis() },
            butlerReviewRunner = container.butlerReviewRunner,
            // 2026-12-27：手动生成同样走目标能力负反馈（否则只有闹钟路径生效）
            planFeedbackRunner = com.tomato.clock.domain.goal.DailyPlanFeedbackRunner(
                goalRepository = container.pomodoroContainer.goalRepository,
                todoRepository = container.pomodoroContainer.todoRepository,
                planRepository = container.pomodoroContainer.goalPlanRepository,
                knowledgeRepository = container.pomodoroContainer.knowledgeRepository,
                replanLogRepository = container.pomodoroContainer.replanLogRepository
            ),
            budgetRepository = container.budgetContainer.budgetRepository
        )
    }
    val busy by vm.isBusy.collectAsState()
    val latest by container.studyContainer.studyReportRepository.observeLatest()
        .collectAsState(initial = null)
    var dated by remember { mutableStateOf<StudyReportEntity?>(null) }
    // busy 由 true→false 表示一次生成完成，重读 dated 以刷新手动触发结果
    LaunchedEffect(date, busy) {
        if (date != null) dated = container.studyContainer.studyReportRepository.getByDate(date)
    }
    val report = if (date == null) latest else dated
    val subjects = remember(report?.subjectSummaries) {
        SummaryMerger.parseOld(report?.subjectSummaries ?: "[]")
    }
    val genTime = report?.generatedAt?.let {
        SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(it))
    }

    // 025 T4：本次会话的管家复盘（planAdjust 仅内存态待确认）+ A6 被动触发横幅
    val lastReview by vm.review.collectAsState()
    var adjustments by remember { mutableStateOf<List<PlanAdjustment>>(emptyList()) }
    var adjustNotice by remember { mutableStateOf<String?>(null) }
    var todoTitles by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    val adjustScope = rememberCoroutineScope()
    LaunchedEffect(lastReview) {
        adjustments = lastReview?.planAdjust ?: emptyList()
        adjustNotice = null
        val titles = mutableMapOf<Long, String>()
        lastReview?.planAdjust?.forEach { a ->
            container.pomodoroContainer.todoRepository.get(a.todoId)?.let { titles[a.todoId] = it.title }
        }
        todoTitles = titles
    }
    var splitBanner by remember { mutableStateOf<Triple<Long, String, String>?>(null) }
    LaunchedEffect(Unit) {
        launch {
            container.stateUpdater.suggestEvents.collect { e ->
                val t = container.pomodoroContainer.todoRepository.get(e.todoId)?.title ?: "待办 #${e.todoId}"
                splitBanner = Triple(e.todoId, t, e.reason)
            }
        }
        val hits = container.stateUpdater.detectPassiveTriggers(System.currentTimeMillis())
        hits.lastOrNull()?.let { e ->
            val t = container.pomodoroContainer.todoRepository.get(e.todoId)?.title ?: "待办 #${e.todoId}"
            splitBanner = Triple(e.todoId, t, e.reason)
        }
    }
    val overallRaw = report?.overallSummary.orEmpty()
    val mainSummary = ButlerReviewText.strip(overallRaw)
    val reviewBlock = ButlerReviewText.reviewPart(overallRaw)
    val p = rememberGlassPalette()

    Column(Modifier.fillMaxSize()) {
        InkTopbar(
            title = date ?: "学习报告",
            onBack = onClose,
            trailing = {
                IconButton(onClick = { vm.generateToday() }, enabled = !busy) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "重新生成",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        )
        splitBanner?.let { (id, title, reason) ->
            InkNotice(
                title = "AI 建议拆分",
                text = "$title——$reason",
                kind = InkToneKind.Info,
                actionText = "查看拆解",
                onAction = { onOpenSplit(id) }
            )
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // —— 特稿区（设计稿 .feat：粗线开栏）——
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.chipBorder))
                InkKicker("今日报告 · ${report?.date ?: date ?: "--"}")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = report?.classification ?: "尚未生成",
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = (report?.score ?: 0).toString(),
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Black,
                            fontSize = 30.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            " / 100",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                }
                InkMarkdownText(
                    text = (if (report == null) "" else mainSummary).ifBlank { "尚未生成，点下方按钮生成今日总结" },
                    p = p,
                    color = p.muted,
                    baseSize = 15.sp,
                    lineHeight = 26.sp
                )
                if (report != null && genTime != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        InkTag(if (report.aiGenerated) "AI 生成" else "本地规则",
                            if (report.aiGenerated) InkToneKind.Info else InkToneKind.Neutral)
                        Text(
                            "生成于 $genTime",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Button(
                    shape = InkButtonShape,
                    onClick = { vm.generateToday() },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = p.accentTop,
                        contentColor = p.onAccent,
                        disabledContainerColor = p.chipFill,
                        disabledContentColor = p.muted
                    )
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("生成今日总结", fontSize = 15.sp)
                }
            }

            // —— 管家复盘（025 §3.1 overallSummary 追加段）——
            val rv = lastReview
            if (reviewBlock.isNotEmpty()) {
                InkSectionHead(
                    "管家复盘",
                    trailing = {
                        if (rv != null) {
                            InkTag(
                                if (rv.fromAi) "AI 复盘" else "本地规则",
                                if (rv.fromAi) InkToneKind.Info else InkToneKind.Neutral
                            )
                        }
                    }
                )
                InkMarkdownText(text = reviewBlock, p = p, baseSize = 14.sp, lineHeight = 23.sp)
            }
            if (rv != null && adjustments.isNotEmpty()) {
                InkSectionHead("计划调整提案（需确认）")
                adjustments.forEach { a ->
                    AdjustmentProposalCard(
                        item = a,
                        title = todoTitles[a.todoId] ?: "待办 #${a.todoId}",
                        enabled = !busy,
                        onAccept = {
                            adjustScope.launch {
                                val ok = container.adjustmentExecutor.apply(listOf(a), System.currentTimeMillis()).firstOrNull() == true
                                adjustNotice = if (ok) adjustmentLabel(a, todoTitles[a.todoId] ?: "待办 #${a.todoId}") else "执行失败：待办不存在或提案无效"
                                adjustments = adjustments - a
                            }
                        },
                        onReject = {
                            adjustments = adjustments - a
                            adjustNotice = "已拒绝该提案（不生效）"
                        }
                    )
                }
            }
            adjustNotice?.let { msg ->
                Text(msg, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // —— 分学科 ——
            InkSectionHead(
                "分学科总结",
                trailing = {
                    if (subjects.isNotEmpty()) {
                        Text(
                            "${subjects.size} 学科",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
            if (subjects.isEmpty()) {
                Text(
                    text = "暂无分学科总结，点上方按钮生成",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(subjects, key = { it.subject }) { s ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = s.subject,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "完成 ${s.todoCompleted} · 专注 ${s.focusMinutes} 分钟 · " +
                                    "复习 ${s.cardsReviewed} 张 · 拍照 ${s.photosTaken} 张",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            InkMarkdownText(text = s.text, p = p, baseSize = 13.sp, lineHeight = 21.sp)
                            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdjustmentProposalCard(
    item: PlanAdjustment,
    title: String,
    enabled: Boolean,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    val kindLabel = if (item.kind == 0) "改期" else "拆分"
    Column(
        modifier = Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InkTag(kindLabel, if (item.kind == 0) InkToneKind.Info else InkToneKind.Warning)
            Spacer(Modifier.width(8.dp))
            Text("「$title」", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        if (item.kind == 0) {
            Text("建议改期至 ${formatAdjustTime(item.newStartAt)}", fontSize = 13.sp)
        } else {
            val pieces = item.subTitles.mapIndexed { i, t -> "$t（${item.subMinutes.getOrElse(i) { 25 }} 分钟）" }.joinToString("、")
            Text("拆成 ${item.subTitles.size} 个子待办：$pieces", fontSize = 13.sp)
        }
        if (item.reason.isNotBlank()) {
            Text("理由：${item.reason}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(shape = InkButtonShape, onClick = onReject, enabled = enabled) { Text("拒绝") }
            Spacer(Modifier.width(8.dp))
            Button(shape = InkButtonShape, onClick = onAccept, enabled = enabled) { Text("采纳并执行") }
        }
    }
}

private fun formatAdjustTime(millis: Long?): String =
    if (millis == null) "未指定" else SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))

private fun adjustmentLabel(a: PlanAdjustment, title: String): String =
    if (a.kind == 0) "已采纳：改期「$title」" else "已采纳：「$title」拆分为 ${a.subTitles.size} 个子待办"
