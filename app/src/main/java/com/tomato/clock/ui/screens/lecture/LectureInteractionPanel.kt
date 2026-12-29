package com.tomato.clock.ui.screens.lecture

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.lecture.LectureStep
import com.tomato.clock.domain.lecture.LectureTutorTurn
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.LatexMathText
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.launch

/**
 * 0.4.33：互动讲题面板（陪过程而不是给结论）。
 * - 当前步骤「没听懂」→ AI 换更简单说法重讲
 * - 随堂小测（单选）→ 即时判对错 + 解析
 * - 追问输入框 → 结合当前步骤与历史多轮对话回答
 * - 变式题 → 提示/答案逐层揭示
 * - 加入错题本 → 写入复习卡片（FSRS）
 */
@Composable
fun LectureInteractionPanel(
    state: LectureUiState,
    currentStep: Int,
    steps: List<LectureStep>,
    onConfused: (Int) -> Unit,
    onAsk: (Int, String) -> Unit,
    onAnswerQuiz: (Int, Int) -> Unit,
    onRequestVariant: () -> Unit,
    onToggleVariant: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
    /** 0.4.38：从某一步板书的「我要提问」就地进入，面板锁定该步骤 */
    askStep: Int? = null,
    onClearAskStep: () -> Unit = {}
) {
    val p = rememberGlassPalette()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lesson = state.lesson ?: return
    val stepIdx = (askStep ?: currentStep).coerceIn(0, (steps.size - 1).coerceAtLeast(0))
    val stepTitle = steps.getOrNull(stepIdx)?.title.orEmpty()
    var draft by remember(stepIdx) { mutableStateOf("") }
    var savedNote by remember(lesson.createdAt) { mutableStateOf<String?>(null) }

    fun saveToMistakeBook(front: String, back: String) {
        scope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                context.applicationContext.appContainer.studyContainer.reviewCardRepository.add(
                    subject = lesson.subject.ifBlank { problemSubject(state) },
                    front = front.take(600),
                    back = back.take(1200),
                    todoId = null,
                    dueAt = now,
                    createdAt = now
                )
            }.onSuccess { savedNote = "已加入错题本，稍后可在复习卡片中练习" }
                .onFailure { savedNote = "加入错题本失败：${it.message ?: "未知错误"}" }
        }
    }

    GlassSurface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = true) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("互动讲题", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.width(8.dp))
                GlassBadge("第 ${stepIdx + 1} 步", InkToneKind.Accent)
                if (askStep != null) {
                    Spacer(Modifier.width(6.dp))
                    GlassBadge("就地追问", InkToneKind.Info)
                }
                Spacer(Modifier.weight(1f))
                if (askStep != null) {
                    Text(
                        "返回当前步骤",
                        fontSize = 10.5.sp,
                        color = p.accent,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onClearAskStep).padding(4.dp)
                    )
                } else if (stepTitle.isNotBlank()) {
                    Text(stepTitle.take(12), fontSize = 10.5.sp, color = p.muted)
                }
            }
            Text(
                "没听懂就点「换种讲法」；任何疑问都能直接追问，AI 会结合当前这一步和历史对话回答。",
                fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
            )

            // —— 没听懂 / 追问 ——
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassPillButton(
                    text = if (state.tutorBusy) "正在想…" else "没听懂，换种讲法",
                    onClick = { if (!state.tutorBusy) onConfused(stepIdx) },
                    active = state.confusedSteps.contains(stepIdx)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BoxedInput(
                    value = draft,
                    placeholder = "追问这一步，比如：为什么要这样变形？",
                    modifier = Modifier.weight(1f),
                    p = p,
                    onChange = { draft = it }
                )
                GlassPillButton(
                    text = "发送",
                    onClick = {
                        val q = draft.trim()
                        if (q.isNotEmpty() && !state.tutorBusy) {
                            onAsk(stepIdx, q)
                            draft = ""
                        }
                    }
                )
            }
            state.tutorError?.let { err ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(err, fontSize = 11.5.sp, color = p.accent, modifier = Modifier.weight(1f))
                    GlassPillButton(text = "知道了", onClick = onClearError)
                }
            }
            val visibleTurns = state.tutorTurns.takeLast(4)
            if (visibleTurns.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    visibleTurns.forEach { turn -> TutorTurnCard(turn, p) }
                }
            }

            // —— 随堂小测 ——
            if (state.quickChecks.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text("随堂小测 · 检验一下是否跟上", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                state.quickChecks.forEachIndexed { qIdx, q ->
                    val chosen = state.quizAnswers[qIdx]
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(p.codeFill).padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LatexMathText(
                            text = q.question,
                            dark = p.isDark,
                            fontSize = 13.sp,
                            lineHeight = 21.sp
                        )
                        q.options.forEachIndexed { oIdx, option ->
                            val answered = chosen != null
                            val isCorrect = oIdx == q.answerIndex
                            val isChosen = chosen == oIdx
                            val bg = when {
                                answered && isCorrect -> p.accent.copy(alpha = 0.20f)
                                answered && isChosen && !isCorrect -> p.accent.copy(alpha = 0.08f)
                                else -> p.chipFill
                            }
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(bg)
                                    .clickable { if (!answered) onAnswerQuiz(qIdx, oIdx) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    ('A' + oIdx).toString(),
                                    fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                    color = when {
                                        answered && isCorrect -> p.accent
                                        answered && isChosen -> p.muted
                                        else -> p.muted
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                LatexMathText(
                                    text = option,
                                    dark = p.isDark,
                                    fontSize = 12.5.sp,
                                    lineHeight = 19.sp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (chosen != null) {
                            val ok = chosen == q.answerIndex
                            if (ok) {
                                Text(
                                    "答对了！" + q.explanation.let { if (it.isNotBlank()) " 解析：$it" else "" },
                                    fontSize = 11.5.sp, lineHeight = 18.sp, color = p.accent
                                )
                            } else {
                                // 0.4.38：错答留存 + 原地订正——错选划掉留在板书原位，旁边写出正确项与解析
                                LectureCorrectionBoard(
                                    wrong = q.options.getOrNull(chosen).orEmpty(),
                                    right = q.options.getOrNull(q.answerIndex).orEmpty(),
                                    explanation = q.explanation.let { if (it.isNotBlank()) "解析：$it" else "" }
                                )
                            }
                        }
                    }
                }
            }

            // —— 变式题 ——
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("变式检验", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.weight(1f))
                GlassPillButton(
                    text = when {
                        state.variantBusy -> "正在出题…"
                        state.variant != null -> "再看一遍"
                        else -> "做一道同类变式题"
                    },
                    onClick = { if (!state.variantBusy) onRequestVariant() },
                    active = state.variant != null
                )
            }
            state.variantError?.let { err ->
                Text(err, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.accent)
            }
            state.variant?.let { v ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(p.codeFill).padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    LatexMathText(
                        text = v.question,
                        dark = p.isDark,
                        fontSize = 13.sp,
                        lineHeight = 21.sp
                    )
                    if (state.variantRevealed) {
                        if (v.hint.isNotBlank()) {
                            Text("提示：${v.hint}", fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
                        }
                        if (v.answer.isNotBlank()) {
                            LatexMathText(
                                text = "答案：" + v.answer,
                                dark = p.isDark,
                                fontSize = 13.sp,
                                lineHeight = 21.sp
                            )
                        }
                        if (v.explanation.isNotBlank()) {
                            LatexMathText(
                                text = "解析：" + v.explanation,
                                dark = p.isDark,
                                fontSize = 12.5.sp,
                                lineHeight = 20.sp
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassPillButton(
                            text = if (state.variantRevealed) "收起答案" else "查看答案与解析",
                            onClick = onToggleVariant
                        )
                        GlassPillButton(
                            text = "变式错题入本",
                            onClick = {
                                saveToMistakeBook(
                                    front = v.question,
                                    back = buildString {
                                        if (v.answer.isNotBlank()) append("答案：").append(v.answer)
                                        if (v.explanation.isNotBlank()) append("\n解析：").append(v.explanation)
                                    }
                                )
                            }
                        )
                    }
                }
            }

            // —— 沉淀 ——
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassPillButton(
                    text = "本题加入错题本",
                    onClick = {
                        val pr = lesson.problem
                        saveToMistakeBook(
                            front = pr.normalizedText,
                            back = buildString {
                                if (pr.answer.isNotBlank()) append("答案：").append(pr.answer)
                                if (pr.keyMethod.isNotBlank()) append("\n关键方法：").append(pr.keyMethod)
                                if (state.confusedSteps.isNotEmpty()) {
                                    append("\n曾卡住的步骤：")
                                    append(state.confusedSteps.sorted().joinToString("、") { "第${it + 1}步" })
                                }
                            }
                        )
                    }
                )
                savedNote?.let { Text(it, fontSize = 11.sp, color = p.muted, modifier = Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TutorTurnCard(turn: LectureTutorTurn, p: GlassPalette) {
    if (turn.role == "user") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(
                (if (turn.label.isNotBlank()) "你（${turn.label}）：" else "你：") + turn.text,
                fontSize = 12.sp, lineHeight = 19.sp, color = p.text,
                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                    .background(p.accent.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            )
        }
    } else {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .border(1.dp, p.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                .background(p.chipFill)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("AI 老师", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.accent)
            Text(turn.text, fontSize = 12.5.sp, lineHeight = 20.sp, color = p.text)
            if (turn.board.isNotBlank()) {
                LatexMathText(
                    text = turn.board,
                    dark = p.isDark,
                    fontSize = 13.sp,
                    lineHeight = 21.sp
                )
            }
        }
    }
}

@Composable
private fun BoxedInput(
    value: String,
    placeholder: String,
    modifier: Modifier,
    p: GlassPalette,
    onChange: (String) -> Unit
) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(color = p.text, fontSize = 13.sp),
        cursorBrush = SolidColor(p.accent),
        modifier = modifier.clip(RoundedCornerShape(50)).background(p.chipFill)
            .border(1.dp, p.chipBorder, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 9.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) {
                Text(placeholder, fontSize = 12.5.sp, color = p.muted.copy(alpha = 0.85f))
            }
            inner()
        }
    )
}

private fun problemSubject(state: LectureUiState): String =
    state.problem?.subject.orEmpty().ifBlank { "AI 讲题" }
