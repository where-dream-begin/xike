package com.tomato.clock.ui.screens.lecture

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.lecture.LectureErrorCause
import com.tomato.clock.domain.lecture.LectureErrorEntry
import com.tomato.clock.domain.lecture.LectureInsightRules
import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.lecture.LectureStep
import com.tomato.clock.domain.lecture.LectureTeachBackRules
import com.tomato.clock.domain.lecture.LectureWarmup
import com.tomato.clock.domain.lecture.LectureWarmupRules
import com.tomato.clock.domain.lecture.MathPretty
import com.tomato.clock.domain.lecture.SceneState
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.LatexMathText
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette

/** 0.4.38：错答红笔标记色（板书上划掉错误、旁边更正）。 */
private val CorrectionRed = Color(0xFFD9534F)

/**
 * 0.4.38：「错答留存 + 原地订正」板书块。
 * 保留学生原来的错误答案（红色删除线），在同一行旁边写出订正 / 老师提示，而不是把错误擦掉。
 */
@Composable
internal fun LectureCorrectionBoard(
    wrong: String,
    right: String,
    explanation: String = "",
    modifier: Modifier = Modifier,
    rightLabel: String = "订正"
) {
    val p = rememberGlassPalette()
    if (wrong.isBlank()) return
    // 0.4.39：红笔批改动画——先在错答上划红删除线，再在旁侧浮现正确订正
    var started by remember(wrong, right) { mutableStateOf(false) }
    LaunchedEffect(wrong, right) { started = true }
    val strike by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(durationMillis = 420),
        label = "correctionStrike"
    )
    val reveal by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(durationMillis = 360, delayMillis = 260),
        label = "correctionReveal"
    )
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(p.codeFill)
            .border(1.dp, CorrectionRed.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box3Bar(color = CorrectionRed)
            Spacer(Modifier.width(6.dp))
            Text("错答留存 · 原地订正", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = CorrectionRed)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f, fill = false)) {
                Text(
                    MathPretty.pretty(wrong),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = CorrectionRed,
                    textDecoration = if (strike >= 0.999f) TextDecoration.LineThrough else null
                )
                if (strike > 0f && strike < 0.999f) {
                    Canvas(Modifier.matchParentSize()) {
                        val y = size.height * 0.56f
                        drawLine(
                            color = CorrectionRed,
                            start = Offset(0f, y),
                            end = Offset(size.width * strike, y),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
            if (right.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.alpha(reveal)) {
                    Text("→", fontSize = 13.sp, color = p.accent, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(rightLabel, fontSize = 9.5.sp, color = p.muted)
                        Text(
                            MathPretty.pretty(right),
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            color = p.accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        if (explanation.isNotBlank()) {
            Text(explanation, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted, modifier = Modifier.alpha(reveal))
        }
    }
}

@Composable
private fun Box3Bar(color: Color) {
    androidx.compose.foundation.layout.Box(
        Modifier.width(3.dp).height(14.dp).clip(RoundedCornerShape(2.dp)).background(color)
    )
}

/**
 * 0.4.38：「先想一想」启发式提问区。
 * 正式推导前先在这里作答/思考；答错也会把错选留在板书上并标出正确项。
 * 全部作答后才允许进入「正式推导准备中」动画，然后开始分步板书讲解。
 */
@Composable
internal fun LectureWarmupGate(
    warmups: List<LectureWarmup>,
    answers: Map<Int, Int>,
    notes: Map<Int, String>,
    onSelect: (Int, Int) -> Unit,
    onNote: (Int, String) -> Unit
) {
    val p = rememberGlassPalette()
    if (warmups.isEmpty()) return
    val doneCount = warmups.indices.count { it in answers || notes[it]?.isNotBlank() == true }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Color(0x20E8B35A))
            .border(1.dp, Color(0x66E0A84A), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("先想一想", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.text)
            Spacer(Modifier.width(8.dp))
            GlassBadge("已思考 $doneCount/${warmups.size}", InkToneKind.Accent)
            Spacer(Modifier.weight(1f))
            Text("想清楚再开始讲解", fontSize = 10.5.sp, color = p.muted)
        }
        warmups.forEachIndexed { qIdx, w ->
            val chosen = answers[qIdx]
            val note = notes[qIdx]
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(p.chipFill).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LatexMathText(
                    text = "${qIdx + 1}. ${w.question}",
                    dark = p.isDark,
                    fontSize = 13.sp,
                    lineHeight = 21.sp
                )
                if (w.options.size >= 2) {
                    w.options.forEachIndexed { oIdx, option ->
                        val answered = chosen != null
                        val isCorrect = oIdx == w.answerIndex
                        val isChosen = chosen == oIdx
                        val bg = when {
                            answered && isCorrect -> p.accent.copy(alpha = 0.20f)
                            answered && isChosen && !isCorrect -> CorrectionRed.copy(alpha = 0.14f)
                            else -> p.codeFill
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(bg)
                                .clickable(enabled = !answered) { onSelect(qIdx, oIdx) }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                ('A' + oIdx).toString(),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (answered && isChosen && !isCorrect) CorrectionRed else p.muted
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                MathPretty.pretty(option),
                                fontSize = 12.5.sp,
                                lineHeight = 19.sp,
                                color = p.text,
                                textDecoration = if (answered && isChosen && !isCorrect) TextDecoration.LineThrough else null,
                                modifier = Modifier.weight(1f)
                            )
                            if (answered && isCorrect) Text("✓", fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                    val wrong = LectureWarmupRules.wrongOption(w, chosen)
                    if (wrong != null) {
                        LectureCorrectionBoard(
                            wrong = wrong,
                            right = LectureWarmupRules.correctOption(w),
                            explanation = (if (w.hint.isNotBlank()) "思考方向：${w.hint}" else "") +
                                (if (w.reference.isNotBlank()) "  参考：${w.reference}" else "")
                        )
                    } else if (chosen != null && (w.reference.isNotBlank() || w.hint.isNotBlank())) {
                        Text(
                            (if (w.reference.isNotBlank()) "参考思路：${w.reference}" else "思考方向：${w.hint}"),
                            fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                        )
                    }
                } else {
                    if (note.isNullOrBlank()) {
                        var draft by remember(qIdx, w.question) { mutableStateOf("") }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("先写下你的想法（可留空直接点我想好了）", fontSize = 12.sp) },
                                minLines = 1, maxLines = 3,
                                shape = RoundedCornerShape(12.dp)
                            )
                            GlassPillButton(text = "我想好了", onClick = { onNote(qIdx, draft) })
                        }
                    } else {
                        Text("你的想法：$note", fontSize = 12.sp, lineHeight = 19.sp, color = p.text)
                        if (w.hint.isNotBlank()) {
                            Text("思考方向：${w.hint}", fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 0.4.38：课后「换我来讲」角色互换卡片。
 * AI 只写初始步骤并连续追问，学生补全关键步骤；全部通过后解锁「生成我的讲解」，支持逐段「改这一步」。
 */
@Composable
internal fun LectureTeachBackCard(
    state: LectureTeachBackState,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onSubmitStep: (String) -> Unit,
    onGenerateWork: () -> Unit,
    onBeginEdit: (Int) -> Unit,
    onCancelEdit: () -> Unit,
    onSaveParagraph: (Int, String) -> Unit
) {
    val p = rememberGlassPalette()
    val tb = state
    if (!tb.open) {
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("换我来讲", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.text)
                    Spacer(Modifier.width(8.dp))
                    GlassBadge("角色互换", InkToneKind.Accent)
                    Spacer(Modifier.weight(1f))
                    GlassPillButton(text = "开始挑战", onClick = onOpen)
                }
                Text(
                    "课后把讲解权交给你：AI 只写初始步骤并连续追问，撤掉选择题支架，由你补全剩余关键步骤；全部通过后生成属于你的个人讲解作品，还能逐段精修。",
                    fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                )
            }
        }
        return
    }
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("换我来讲", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.text)
                Spacer(Modifier.width(8.dp))
                GlassBadge("已完成 ${tb.acceptedSteps.size}/${tb.expectedSteps.size} 步", InkToneKind.Accent)
                Spacer(Modifier.weight(1f))
                GlassPillButton(text = "收起来", onClick = onClose)
            }
            if (tb.startLine.isNotBlank()) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(p.accent.copy(alpha = 0.10f))
                        .border(1.dp, p.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 11.dp, vertical = 9.dp)
                ) {
                    Text("AI 给的起点", fontSize = 10.5.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    LatexMathText(text = tb.startLine, dark = p.isDark, fontSize = 15.sp, lineHeight = 24.sp)
                }
            }
            if (tb.acceptedSteps.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    tb.acceptedSteps.forEachIndexed { i, step ->
                        Row(verticalAlignment = Alignment.Top) {
                            Text("${i + 1}.", fontSize = 11.5.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(6.dp))
                            Text(MathPretty.pretty(step), fontSize = 12.5.sp, lineHeight = 19.sp, color = p.text)
                        }
                    }
                }
            }
            if (!tb.complete) {
                Text(tb.prompt, fontSize = 13.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                // 0.4.65：不再以 acceptedSteps/lastAttempt 作 remember key——AI 异步返回会重建输入框
                // 把用户打到一半的草稿清空；提交时已手动清空，这里保持常驻
                var draft by remember { mutableStateOf("") }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("写下你的下一步…", fontSize = 12.5.sp) },
                        minLines = 1, maxLines = 4,
                        shape = RoundedCornerShape(14.dp)
                    )
                    GlassPillButton(
                        text = if (tb.busy) "正在看…" else "提交",
                        onClick = {
                            if (!tb.busy && draft.isNotBlank()) {
                                onSubmitStep(draft.trim())
                                draft = ""
                            }
                        },
                        enabled = !tb.busy
                    )
                }
                if (tb.feedback != null) {
                    if (tb.lastOk == false) {
                        // 错答留存：把刚才的错误这一步划掉，并在旁边给出老师的启发式提示
                        LectureCorrectionBoard(
                            wrong = tb.lastAttempt,
                            right = "",
                            explanation = tb.feedback,
                            rightLabel = "老师提示"
                        )
                    } else {
                        Text(tb.feedback, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.accent)
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassPrimaryButton(
                        text = when {
                            tb.workBusy -> "正在整理你的讲解…"
                            tb.workParagraphs.isNotEmpty() -> "重新生成我的讲解"
                            else -> "生成我的讲解"
                        },
                        onClick = onGenerateWork,
                        enabled = !tb.workBusy
                    )
                    if (tb.workParagraphs.isNotEmpty()) {
                        Text("已解锁 · 可逐段精修", fontSize = 11.sp, color = p.accent)
                    }
                }
                if (tb.workParagraphs.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("我的讲解", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                        tb.workParagraphs.forEachIndexed { idx, para ->
                            val editing = tb.editingParagraph == idx
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(p.codeFill).padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (editing) {
                                    var text by remember(para) { mutableStateOf(para) }
                                    OutlinedTextField(
                                        value = text,
                                        onValueChange = { text = it },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                                        minLines = 2, maxLines = 6,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        GlassPillButton(text = "保存", onClick = { onSaveParagraph(idx, text) })
                                        GlassPillButton(text = "取消", onClick = onCancelEdit)
                                    }
                                } else {
                                    LatexMathText(text = para, dark = p.isDark, fontSize = 13.sp, lineHeight = 21.sp)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Spacer(Modifier.weight(1f))
                                        GlassPillButton(text = "改这一步", onClick = { onBeginEdit(idx) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
            tb.error?.let { Text(it, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.accent) }
        }
    }
}

/**
 * 0.4.38：图形与公式联动条——当前 cue 的 focus 对象（如边 AC）在公式/板书里同帧高亮。
 */
@Composable
internal fun LectureLinkedFormula(
    step: LectureStep,
    focus: List<String>,
    state: SceneState,
    modifier: Modifier = Modifier
) {
    val p = rememberGlassPalette()
    val keywords = remember(focus, state) {
        com.tomato.clock.domain.lecture.LectureSyncRules.focusKeywords(focus, state)
    }
    if (keywords.isEmpty()) return
    val raw = step.formula.ifBlank { step.board }.ifBlank { step.keyPoint }
    if (raw.isBlank()) return
    val pretty = remember(raw) { MathPretty.pretty(raw).replace(Regex("\\s+"), " ").trim() }
    val ranges = remember(pretty, keywords) {
        com.tomato.clock.domain.lecture.LectureSyncRules.highlightRanges(pretty, keywords)
    }
    if (ranges.isEmpty()) {
        // 公式里没出现该对象也不隐藏联动：给出当前高亮对象的小标签，和图形同帧对应
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("联动", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
            keywords.take(3).forEach { kw -> GlassBadge(kw, InkToneKind.Accent) }
        }
        return
    }
    val annotated = buildAnnotatedString {
        var last = 0
        for (r in ranges) {
            if (r.first > last) append(pretty.substring(last, r.first))
            pushStyle(SpanStyle(color = p.accent, fontWeight = FontWeight.Bold, background = p.accent.copy(alpha = 0.22f)))
            append(pretty.substring(r.first, r.last + 1))
            pop()
            last = r.last + 1
        }
        if (last < pretty.length) append(pretty.substring(last))
    }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(p.accent.copy(alpha = 0.08f))
            .border(1.dp, p.accent.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("图形 · 公式联动", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
        Spacer(Modifier.width(8.dp))
        Text(
            annotated,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = p.text,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * 0.4.39：数据与个性化——个人解题能力图谱热力图 + 按标签筛选的错因报告。
 * 数据全部来自本次讲题的真实作答（先想一想 / 随堂小测 / 换我来讲 / 没听懂），本地统计不联网。
 */
@Composable
internal fun LectureInsightPanel(lesson: LectureLesson, state: LectureUiState) {
    val p = rememberGlassPalette()
    val warmups = remember(lesson.createdAt, lesson.warmups, lesson.quickChecks) {
        LectureWarmupRules.resolve(lesson)
    }
    val rejected = state.teachBack.lastAttempt.takeIf { state.teachBack.lastOk == false && it.isNotBlank() }
    val errors: List<LectureErrorEntry> = remember(
        lesson.createdAt, warmups, state.warmupAnswers, state.quizAnswers, rejected, state.confusedSteps
    ) {
        LectureInsightRules.collectErrors(
            lesson = lesson,
            warmups = warmups,
            warmupAnswers = state.warmupAnswers,
            quizAnswers = state.quizAnswers,
            teachBackRejected = rejected,
            confusedSteps = state.confusedSteps
        )
    }
    val cells = remember(lesson.createdAt, lesson.problem, errors) {
        LectureInsightRules.abilityCells(lesson, errors)
    }
    var selectedCause by remember(lesson.createdAt) { mutableStateOf<LectureErrorCause?>(null) }
    var selectedDim by remember(lesson.createdAt) { mutableStateOf<String?>(null) }

    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("个人解题能力图谱", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.text)
                Spacer(Modifier.weight(1f))
                Text("${cells.size} 个维度 · 实时估算", fontSize = 10.5.sp, color = p.muted)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                cells.chunked(3).forEach { rowCells ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowCells.forEach { cell ->
                            val active = selectedDim == cell.dimension
                            val intensity = 0.14f + (cell.mastery / 100f) * 0.56f
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                    .background(p.accent.copy(alpha = if (active) intensity + 0.15f else intensity))
                                    .border(
                                        1.dp,
                                        if (active) p.accent else p.accent.copy(alpha = 0.35f),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { selectedDim = if (active) null else cell.dimension }
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                Text(cell.dimension.take(6), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1)
                                Spacer(Modifier.height(2.dp))
                                Text("${cell.mastery}%", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = p.text)
                            }
                        }
                        repeat(3 - rowCells.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            selectedDim?.let { dim ->
                cells.firstOrNull { it.dimension == dim }?.let { cell ->
                    Text("「${cell.dimension}」：${cell.note}", fontSize = 11.5.sp, lineHeight = 18.sp, color = p.accent)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("错因报告", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.text)
                Spacer(Modifier.weight(1f))
                Text("按标签筛选 · 共 ${errors.size} 条", fontSize = 10.5.sp, color = p.muted)
            }
            if (errors.isEmpty()) {
                Text(
                    "本次讲题暂时没有记录到错答。可以继续做「先想一想」「随堂小测」或「换我来讲」，错因会自动归档到这里。",
                    fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                )
            } else {
                val counts = errors.groupingBy { it.cause }.eachCount()
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LectureErrorCause.entries.filter { (counts[it] ?: 0) > 0 }.forEach { cause ->
                        GlassPillButton(
                            text = "${cause.label} ${counts[cause] ?: 0}",
                            onClick = { selectedCause = if (selectedCause == cause) null else cause },
                            active = selectedCause == cause
                        )
                    }
                }
                val shown = errors.filter { selectedCause == null || it.cause == selectedCause }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shown.forEach { err ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(p.codeFill).padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GlassBadge(err.cause.label, InkToneKind.Warning)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    MathPretty.pretty(err.question),
                                    fontSize = 12.sp, lineHeight = 18.sp, color = p.text,
                                    fontWeight = FontWeight.SemiBold, maxLines = 2
                                )
                            }
                            Text(
                                MathPretty.pretty(err.summary),
                                fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                            )
                        }
                    }
                }
            }
        }
    }
}
