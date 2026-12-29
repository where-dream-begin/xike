package com.tomato.clock.ui.screens.lecture

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.lecture.LectureProblem
import com.tomato.clock.domain.lecture.LectureStep
import com.tomato.clock.domain.lecture.LectureTutorTurn
import com.tomato.clock.domain.lecture.LectureWarmupRules
import com.tomato.clock.domain.lecture.MathPretty
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.LatexMathText
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette

/** 关键方法卡（浅黄便利贴）配色 */
private val MethodFill = Color(0x26E8B35A)
private val MethodBorder = Color(0x66E0A84A)
private val SummaryFill = Color(0x224C9A6A)
private val SummaryBorder = Color(0x665B9E7A)

/**
 * 0.4.40：极简「备课完成」页。
 * 只保留原题与「开始授课」——去掉动画预览、视频、参数滑块与下列所有配图卡片。
 */
@Composable
internal fun LectureReadyPanel(
    lesson: LectureLesson,
    onStart: () -> Unit,
    onRetry: () -> Unit,
    onBackToEdit: () -> Unit,
    progressNote: String? = null
) {
    val p = rememberGlassPalette()
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ProblemPlainCard(problem = lesson.problem, p = p)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "备课完成 · ${lesson.steps.size} 步",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.muted
            )
            Spacer(Modifier.weight(1f))
            if (lesson.problem.subject.isNotBlank()) {
                Text(lesson.problem.subject, fontSize = 11.sp, color = p.muted)
            }
        }
        progressNote?.let { note ->
            Text(note, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.accent)
        }
        Spacer(Modifier.weight(1f))
        GlassPrimaryButton(
            text = "开始授课",
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        )
        Row(
            Modifier.fillMaxWidth().padding(bottom = 26.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassPillButton(text = "重新出题", onClick = onRetry)
            Spacer(Modifier.width(10.dp))
            GlassPillButton(text = "返回修改题目", onClick = onBackToEdit)
        }
    }
}

/**
 * 0.4.40：一步一屏的板书讲解界面（对齐欧拉讲题）。
 * 上：原题锚点固定；中：板书按「下一步」逐条写出；下：我要提问 / 换我来讲 / 下一步·回看。
 */
@Composable
internal fun LectureBoardView(
    lesson: LectureLesson,
    tutorTurns: List<LectureTutorTurn>,
    onAskStep: (Int) -> Unit,
    onOpenTeachBack: () -> Unit,
    onOpenInsight: () -> Unit,
    onExit: () -> Unit
) {
    val p = rememberGlassPalette()
    val steps = lesson.steps
    val total = steps.size
    var revealed by remember(lesson.createdAt) { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    val warmups = remember(lesson.createdAt, lesson.warmups, lesson.quickChecks) {
        LectureWarmupRules.resolve(lesson)
    }
    // 每写出一步就滚到最新位置，学生视线始终跟着板书走
    LaunchedEffect(revealed) {
        if (revealed > 0) scroll.animateScrollTo(scroll.maxValue)
    }

    Column(Modifier.fillMaxSize()) {
        // 顶栏：返回 + 进度 + 学情
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(p.chipFill)
                    .border(1.dp, p.chipBorder, CircleShape).clickable(onClick = onExit),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = p.text, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (total == 0) "板书讲解" else "第 ${revealed.coerceAtLeast(1)}/${total.coerceAtLeast(1)} 步",
                fontSize = 12.sp,
                color = p.muted
            )
            Spacer(Modifier.weight(1f))
            GlassPillButton(text = "学情", onClick = onOpenInsight)
        }

        ProblemPlainCard(problem = lesson.problem, p = p, modifier = Modifier.padding(horizontal = 14.dp))

        // 板书：先想一想 → 逐步推导 → 关键方法 / 全课归纳
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = 14.dp).padding(top = 10.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LectureWarmupBoard(warmups = warmups, lesson = lesson, p = p)
            steps.take(revealed).forEachIndexed { index, step ->
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 6 }
                ) {
                    BoardStepBlock(
                        index = index,
                        step = step,
                        isLatest = index == revealed - 1,
                        tutorTurns = tutorTurns,
                        onAsk = { onAskStep(index) },
                        p = p
                    )
                }
            }
            if (revealed >= total) {
                LectureKeyMethodCard(lesson = lesson, p = p)
                LectureSummaryCard(lesson = lesson, p = p)
            }
            if (total == 0) {
                Text(
                    "这一课没有分步板书，可以直接看下面的关键方法与归纳。",
                    fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                )
            }
        }

        // 底部固定控制条
        Row(
            Modifier.fillMaxWidth().background(p.panelBottom.copy(alpha = 0.92f))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BoardBarAction(
                icon = { tint -> Icon(Icons.Filled.Mic, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp)) },
                label = "我要提问",
                onClick = { onAskStep((revealed - 1).coerceAtLeast(0)) },
                p = p
            )
            BoardBarAction(
                icon = { tint -> Icon(Icons.Filled.RecordVoiceOver, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp)) },
                label = "换我来讲",
                onClick = onOpenTeachBack,
                p = p
            )
            Box(Modifier.weight(1.6f)) {
                GlassPrimaryButton(
                    text = if (revealed < total) "下一步" else "回看",
                    onClick = {
                        if (revealed < total) revealed++ else revealed = 0
                    },
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                )
            }
        }
    }
}

@Composable
private fun BoardBarAction(
    icon: @Composable (Color) -> Unit,
    label: String,
    onClick: () -> Unit,
    p: GlassPalette
) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        icon(p.muted)
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 10.sp, color = p.muted, textAlign = TextAlign.Center)
    }
}

/** 顶部固定原题（纯文本卡片，不占大块高度）。 */
@Composable
internal fun ProblemPlainCard(problem: LectureProblem, p: GlassPalette, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(p.chipFill)
            .border(1.dp, p.chipBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("原题", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = p.accent)
            Spacer(Modifier.width(8.dp))
            Text("求什么、怎么做，跟着下面一步一步走", fontSize = 10.sp, color = p.muted)
        }
        Spacer(Modifier.height(5.dp))
        LatexMathText(
            text = problem.normalizedText,
            dark = p.isDark,
            fontSize = 14.sp,
            lineHeight = 23.sp
        )
    }
}

/** 先想一想：只给思考方向，不要求作答，避免打断节奏。 */
@Composable
private fun LectureWarmupBoard(
    warmups: List<com.tomato.clock.domain.lecture.LectureWarmup>,
    lesson: LectureLesson,
    p: GlassPalette
) {
    val first = warmups.firstOrNull()
    if (first == null && lesson.problem.knowledgePoints.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(p.accent.copy(alpha = 0.07f))
            .border(1.dp, p.accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text("先想一想", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.text)
        if (first != null && first.question.isNotBlank()) {
            Text(
                MathPretty.pretty(first.question),
                fontSize = 12.5.sp, lineHeight = 20.sp, color = p.text
            )
        }
        val bullets = buildList {
            first?.hint?.takeIf { it.isNotBlank() }?.let { add(it) }
            first?.reference?.takeIf { it.isNotBlank() }?.let { add(it) }
            addAll(lesson.problem.knowledgePoints.take(3))
            lesson.problem.keyMethod.takeIf { it.isNotBlank() }?.let { add(it) }
        }.distinct().take(4)
        bullets.forEach { line ->
            Row(verticalAlignment = Alignment.Top) {
                Text("·", fontSize = 12.5.sp, color = p.accent, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Text(MathPretty.pretty(line), fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
            }
        }
    }
}

/** 一条板书步骤：编号 + 标题 + 关键标记 + 目标 + 蓝框推导 + 问答/就在此步的追问。 */
@Composable
private fun BoardStepBlock(
    index: Int,
    step: LectureStep,
    isLatest: Boolean,
    tutorTurns: List<LectureTutorTurn>,
    onAsk: () -> Unit,
    p: GlassPalette
) {
    val aiTurns = tutorTurns.filter { it.stepIndex == index && it.role == "ai" }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
                Text("${index + 1}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.onAccent)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                MathPretty.pretty(step.title.ifBlank { "第 ${index + 1} 步" }),
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                color = p.text,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (step.keyPoint.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "关键",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.onAccent,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFFC97B3F)).padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        if (step.keyPoint.isNotBlank()) {
            Text(
                "目标：" + MathPretty.pretty(step.keyPoint),
                fontSize = 12.sp, lineHeight = 19.sp, color = p.muted
            )
        }
        // 蓝框推导区：公式 + 蓝色旁注（一句一动作的 cue）
        if (step.formula.isNotBlank() || step.board.isNotBlank()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(p.codeFill)
                    .border(1.5.dp, p.accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (step.formula.isNotBlank()) {
                        LatexMathText(
                            text = step.formula,
                            dark = p.isDark,
                            fontSize = 15.sp,
                            lineHeight = 24.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isLatest) {
                            Spacer(Modifier.width(6.dp))
                            Text("✓", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4C9A6A))
                        }
                    } else {
                        Text(
                            MathPretty.pretty(step.board),
                            fontSize = 13.sp, lineHeight = 21.sp, color = p.text,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                // 只显示模型显式给出的「一句一动作」旁注；本地自动切句与讲解稿重复，不再重复展示
                val notes = step.cues.map { it.say }.filter { it.isNotBlank() }.take(2)
                if (notes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        notes.forEach { note ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Text("→ " + MathPretty.pretty(note), fontSize = 11.5.sp, lineHeight = 18.sp, color = p.accent)
                            }
                        }
                    }
                }
            }
        }
        if (step.narration.isNotBlank() && step.narration != step.board) {
            Text(
                step.narration,
                fontSize = 12.5.sp, lineHeight = 20.sp, color = p.text.copy(alpha = 0.86f)
            )
        }
        // 就地答疑：AI 的回答留在这一步下面
        aiTurns.forEach { turn ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(p.accent.copy(alpha = 0.10f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("老师答疑", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.accent)
                Text(turn.text, fontSize = 12.sp, lineHeight = 19.sp, color = p.text)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GlassPillButton(text = "问这一步", onClick = onAsk)
        }
    }
}

/** 关键方法：浅黄便签。 */
@Composable
private fun LectureKeyMethodCard(lesson: LectureLesson, p: GlassPalette) {
    val method = lesson.problem.keyMethod.ifBlank {
        lesson.problem.approaches.firstOrNull()?.idea.orEmpty()
    }
    if (method.isBlank()) return
    val caution = lesson.problem.approaches.firstOrNull()?.caution.orEmpty()
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(MethodFill)
            .border(1.dp, MethodBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("关键方法", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = p.text)
            Spacer(Modifier.weight(1f))
            Text("📌", fontSize = 12.sp)
        }
        Text(MathPretty.pretty(method), fontSize = 12.5.sp, lineHeight = 20.sp, color = p.text)
        if (caution.isNotBlank()) {
            Text("易错点：" + MathPretty.pretty(caution), fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
        }
    }
}

/** 全课归纳：浅绿便签。 */
@Composable
private fun LectureSummaryCard(lesson: LectureLesson, p: GlassPalette) {
    val points = lesson.problem.knowledgePoints.filter { it.isNotBlank() }
    if (points.isEmpty() && lesson.problem.answer.isBlank()) return
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(SummaryFill)
            .border(1.dp, SummaryBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("全课归纳", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = p.text)
            Spacer(Modifier.weight(1f))
            Text("📌", fontSize = 12.sp)
        }
        points.forEach { point ->
            Row(verticalAlignment = Alignment.Top) {
                Text("·", fontSize = 12.5.sp, color = p.text, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Text(MathPretty.pretty(point), fontSize = 12.5.sp, lineHeight = 20.sp, color = p.text)
            }
        }
        if (lesson.problem.answer.isNotBlank()) {
            Text(
                "答案：" + MathPretty.pretty(lesson.problem.answer),
                fontSize = 12.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = p.text
            )
        }
    }
}
