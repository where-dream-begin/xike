package com.tomato.clock.ui.screens.lecture

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.lecture.GeometryKernel
import com.tomato.clock.domain.lecture.LectureCue
import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.lecture.LecturePlaybackPhase
import com.tomato.clock.domain.lecture.LecturePlaybackRules
import com.tomato.clock.domain.lecture.LectureStep
import com.tomato.clock.domain.lecture.LectureTutorTurn
import com.tomato.clock.domain.lecture.LectureWarmup
import com.tomato.clock.domain.lecture.LectureWarmupRules
import com.tomato.clock.domain.lecture.MathPretty
import com.tomato.clock.domain.lecture.SceneState
import com.tomato.clock.domain.lecture.voice.VoiceBoundary
import com.tomato.clock.domain.lecture.voice.VoiceClip
import com.tomato.clock.di.appContainer
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.LatexMathText
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.delay

/** 时间轴上的一句：属于第几步、要念什么、要画什么 */
private data class CueRef(val stepIndex: Int, val cue: LectureCue)

/**
 * 0.4.0 动画授课播放器（声画同步是「语义驱动」的）：
 * 一句台词一条语音，念完一句才进下一句；每句开头的构造指令立刻加到画布上，
 * 于是「讲到哪画到哪」，而不是按整步时长匀速画完。
 */
@Composable
internal fun LecturePlayer(
    lesson: LectureLesson,
    moreComing: Boolean = false,
    /** 0.4.33：告诉外层当前讲到第几步，互动面板据此定位「没听懂/追问」的步骤 */
    onStepChange: (Int) -> Unit = {},
    /** 0.4.38：正式讲解前的「先想一想」提问与作答 */
    warmups: List<LectureWarmup> = emptyList(),
    warmupAnswers: Map<Int, Int> = emptyMap(),
    warmupNotes: Map<Int, String> = emptyMap(),
    onAnswerWarmup: (Int, Int) -> Unit = { _, _ -> },
    onAnswerWarmupNote: (Int, String) -> Unit = { _, _ -> },
    /** 0.4.38：每一步的「我要提问」与就地答疑内容 */
    tutorTurns: List<LectureTutorTurn> = emptyList(),
    onAskStep: (Int) -> Unit = {},
    /** 0.4.39：正在被提问定位的步骤，对应步骤卡片高亮 */
    askStep: Int? = null
) {
    val p = rememberGlassPalette()
    val lessonKey = Triple(lesson.createdAt, lesson.title, lesson.demo)
    val steps = remember(lesson.steps) {
        lesson.steps.filter { it.title.isNotBlank() && it.narration.isNotBlank() }.ifEmpty { lesson.steps }
    }
    if (steps.isEmpty()) return
    val timeline = remember(steps) {
        val list = ArrayList<CueRef>()
        steps.forEachIndexed { i, s -> s.effectiveCues.forEach { list += CueRef(i, it) } }
        list
    }
    if (timeline.isEmpty()) return

    val context = LocalContext.current
    val narrator = remember { LectureNarrator(context) }
    var systemReady by remember { mutableStateOf<Boolean?>(null) }
    var systemDone by remember { mutableStateOf<String?>(null) }
    var mediaDone by remember { mutableStateOf<String?>(null) }
    // 0.4.27：朗读倍速（跨课程记忆并持久化；云 TTS 片段与系统 TTS 同步生效）
    var speed by remember { mutableFloatStateOf(1f) }
    var speedLoaded by remember { mutableStateOf(false) }
    DisposableEffect(narrator) {
        narrator.onSystemReady = { ok -> systemReady = ok }
        narrator.onSystemDone = { id -> systemDone = id }
        onDispose { narrator.release() }
    }
    LaunchedEffect(Unit) {
        speed = runCatching {
            context.appContainer.settingsRepository.currentSnapshot().lectureSpeed
        }.getOrDefault(1f).coerceIn(0.5f, 3f)
        speedLoaded = true
        narrator.speed = speed
    }
    LaunchedEffect(speed) {
        if (!speedLoaded) return@LaunchedEffect
        narrator.speed = speed
        runCatching { context.appContainer.settingsRepository.setLectureSpeed(speed) }
    }

    var cursor by remember(lessonKey) { mutableIntStateOf(0) }
    var playing by remember(lessonKey) { mutableStateOf(false) }
    // 0.4.30：progress / spoken 作为状态对象只在叶子组件阅读，避免每帧整页重组
    val progressState = remember(lessonKey) { mutableFloatStateOf(0f) }
    var everPlayed by remember(lessonKey) { mutableStateOf(false) }
    val spokenState = remember(lessonKey) { mutableIntStateOf(0) }
    // 当前分镜念完而后台还在写下一段：停在这里等追加，追加成功后直接接着讲，不重念最后一句。
    var waitingForMore by remember(lessonKey) { mutableStateOf(false) }
    // 0.4.38：完成「先想一想」后进入「正式推导准备中」过渡动画，再开始分步板书讲解
    var preparing by remember(lessonKey) { mutableStateOf(false) }
    // 0.4.39：手写批注叠加层（人机共讲板书）
    var annotateOn by remember(lessonKey) { mutableStateOf(false) }
    val strokes = remember(lessonKey) { mutableStateListOf<List<Offset>>() }
    val currentStroke = remember(lessonKey) { mutableStateListOf<Offset>() }
    val warmupDone = LectureWarmupRules.allDone(warmups, warmupAnswers, warmupNotes)
    LaunchedEffect(preparing) {
        if (preparing) {
            delay(900)
            preparing = false
            everPlayed = true
            playing = true
        }
    }

    val index = cursor.coerceIn(0, timeline.lastIndex)
    val current = timeline[index]
    val step = steps[current.stepIndex]
    val cue = current.cue
    val cueIndexInStep = step.effectiveCues.indexOf(cue).coerceAtLeast(0)
    // 用 derivedStateOf 把每帧变化的 progress 折叠成布尔值：只有“讲完”这一刻才触发重组
    val completed by remember(lessonKey, moreComing, timeline.size) {
        derivedStateOf {
            everPlayed && !playing && cursor == timeline.lastIndex &&
                progressState.floatValue >= 0.999f && !waitingForMore
        }
    }
    // 0.4.29：显式播放状态机（待开始 / 正在生成下一段 / 讲解中 / 已暂停 / 已讲完）
    val phase = LecturePlaybackRules.phase(
        everPlayed = everPlayed,
        playing = playing,
        waitingForMore = waitingForMore,
        completed = completed
    )
    val boardText = step.board.ifBlank { if (step.formula.isNotBlank()) "$$" + step.formula + "$$" else "" }
    LaunchedEffect(current.stepIndex) { onStepChange(current.stepIndex) }

    val baseState = remember(lesson.scene) { GeometryKernel.base(lesson.scene) }
    val stateNow = remember(lesson, index) {
        var s = baseState
        for (i in 0..index) s = GeometryKernel.applyAll(s, timeline[i].cue.ops)
        s
    }
    val stateBefore = remember(lesson, index) {
        var s = baseState
        for (i in 0 until index) s = GeometryKernel.applyAll(s, timeline[i].cue.ops)
        s
    }
    val newIds = remember(stateNow, stateBefore) { sceneDiff(stateBefore, stateNow) }

    fun advance() {
        if (index < timeline.lastIndex) {
            cursor = index + 1
        } else {
            playing = false
            waitingForMore = moreComing
        }
    }

    // 本地已写完的分镜先讲；后台追加段落时时间轴原地变长，讲完当前句就接上下一段。
    LaunchedEffect(timeline.size, waitingForMore, moreComing) {
        if (waitingForMore && index + 1 < timeline.size) {
            waitingForMore = false
            cursor = index + 1
            playing = true
        } else if (waitingForMore && !moreComing) {
            waitingForMore = false
        }
    }

    LaunchedEffect(playing, index) {
        if (!playing) {
            narrator.stop()
            return@LaunchedEffect
        }
        val say = cue.say
        val charCount = say.length
        progressState.floatValue = 0f
        spokenState.intValue = 0
        val clip = narrator.clip(say)
        if (clip != null) {
            val uid = "clip-$index"
            mediaDone = null
            if (narrator.playClip(clip) { mediaDone = uid }) {
                val duration = narrator.durationMs().coerceAtLeast(1L)
                while (true) {
                    withFrameNanos { }
                    val pos = narrator.positionMs()
                    progressState.floatValue = (pos.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                    spokenState.intValue = charsSpoken(clip, pos, charCount)
                    if (mediaDone == uid) break
                    if (pos >= duration + 200L) break
                }
                progressState.floatValue = 1f
                spokenState.intValue = charCount
                narrator.stop()
                advance()
                return@LaunchedEffect
            }
        }
        // 云端不可用：系统 TTS 逐句朗读 + 按字数估时驱动画面（0.4.27：估时按倍速缩短）
        val uid = "sys-$index-" + System.nanoTime()
        val baseEstimate = cueEstimateMs(say)
        systemDone = null
        val spoke = narrator.systemSpeak(uid, say)
        val startedAt = System.nanoTime()
        while (true) {
            var elapsed = 0L
            withFrameNanos { now ->
                elapsed = (now - startedAt) / 1_000_000L
                val estimate = (baseEstimate / speed).toLong().coerceAtLeast(600L)
                progressState.floatValue = (elapsed.toFloat() / estimate.toFloat()).coerceIn(0f, 1f)
                spokenState.intValue = (charCount * progressState.floatValue).toInt()
            }
            val done = !spoke || systemDone == uid
            val estimateNow = (baseEstimate / speed).toLong().coerceAtLeast(600L)
            if (elapsed >= estimateNow && done) break
            if (elapsed >= estimateNow + 15_000L) break
        }
        progressState.floatValue = 1f
        spokenState.intValue = charCount
        narrator.stop()
        advance()
    }

    // 0.4.30：双缓冲预取——当前句播放期间后台合成下一句语音，衔接更顺滑
    LaunchedEffect(playing, index) {
        if (!playing) return@LaunchedEffect
        val nextSay = timeline.getOrNull(index + 1)?.cue?.say.orEmpty()
        if (nextSay.isNotBlank()) narrator.prefetch(nextSay)
    }

    fun jumpToStep(target: Int) {
        val t = target.coerceIn(0, steps.lastIndex)
        cursor = timeline.indexOfFirst { it.stepIndex == t }.coerceAtLeast(0)
        waitingForMore = false
        progressState.floatValue = 0f
        spokenState.intValue = 0
        everPlayed = true
        playing = true
    }

    val sceneTag = when {
        step.visual.type.equals("graph", ignoreCase = true) && step.params.isNotEmpty() -> "参数联动"
        step.visual.type.equals("graph", ignoreCase = true) -> "函数图像"
        lesson.scene.isSolid -> "3D 立体 · 可拖动"
        stateNow.hasVisibleObjects() -> "动态几何"
        else -> ""
    }

    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), strong = true, elevated = true) {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("动画授课", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = p.text)
                Spacer(Modifier.width(8.dp))
                GlassBadge("第 ${current.stepIndex + 1}/${steps.size} 步", InkToneKind.Accent)
                if (sceneTag.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    GlassBadge(sceneTag, InkToneKind.Accent)
                }
                if (phase != LecturePlaybackPhase.IDLE) {
                    Spacer(Modifier.width(6.dp))
                    GlassBadge(
                        LecturePlaybackRules.phaseLabel(phase),
                        when (phase) {
                            LecturePlaybackPhase.SPEAKING -> InkToneKind.Accent
                            LecturePlaybackPhase.THINKING -> InkToneKind.Info
                            LecturePlaybackPhase.COMPLETED -> InkToneKind.Success
                            else -> InkToneKind.Neutral
                        }
                    )
                } else if (moreComing) {
                    Spacer(Modifier.width(6.dp))
                    GlassBadge("边写边讲", InkToneKind.Info)
                }
                Spacer(Modifier.weight(1f))
                Text("第 ${cueIndexInStep + 1}/${step.effectiveCues.size} 句", fontSize = 10.5.sp, color = p.muted)
            }
            if (phase == LecturePlaybackPhase.THINKING) {
                Spacer(Modifier.height(7.dp))
                LectureThinkingIndicator()
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.width(26.dp).height(26.dp).clip(RoundedCornerShape(50)).background(p.accent),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${current.stepIndex + 1}", color = p.onAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(9.dp))
                Text(
                    MathPretty.pretty(step.title),
                    fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                    fontSize = 19.sp, lineHeight = 26.sp, color = p.text
                )
            }
            if (step.keyPoint.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                // 0.4.31：关键提示做成暖黄色卡片，与正文区分，接近参考的「先想一想」块
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(Color(0x24E8B35A))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text("提示", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE0A84A))
                    Spacer(Modifier.width(8.dp))
                    Text(MathPretty.pretty(step.keyPoint), fontSize = 12.sp, lineHeight = 19.sp, color = p.text)
                }
            }
            // 0.4.38：图形与公式同帧联动——当前 cue 的 focus 对象在公式/板书里同步高亮
            if (cue.focus.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                LectureLinkedFormula(step = step, focus = cue.focus, state = stateNow)
            }
            Spacer(Modifier.height(10.dp))
            // 0.4.30：视觉区独立成叶子组件，progress 只在其中读取，避免每帧整页重组
            Box(Modifier.fillMaxWidth()) {
                LecturePlayerStage(
                    step = step,
                    lessonSolid = lesson.scene.isSolid,
                    stateNow = stateNow,
                    focus = cue.focus,
                    newIds = newIds,
                    progressState = progressState,
                    boardText = boardText
                )
                // 0.4.39：手写批注——在讲解画面上直接书写/标记，人机共讲板书
                if (annotateOn) {
                    Canvas(
                        Modifier.matchParentSize().pointerInput(annotateOn) {
                            detectDragGestures(
                                onDragStart = { off ->
                                    currentStroke.clear()
                                    currentStroke.add(off)
                                },
                                onDrag = { change, drag ->
                                    change.consume()
                                    val last = currentStroke.lastOrNull() ?: change.position
                                    currentStroke.add(last + drag)
                                },
                                onDragEnd = {
                                    if (currentStroke.isNotEmpty()) strokes.add(currentStroke.toList())
                                    currentStroke.clear()
                                },
                                onDragCancel = {
                                    if (currentStroke.isNotEmpty()) strokes.add(currentStroke.toList())
                                    currentStroke.clear()
                                }
                            )
                        }
                    ) {
                        fun drawStroke(points: List<Offset>) {
                            for (k in 1 until points.size) {
                                drawLine(
                                    color = p.accent,
                                    start = points[k - 1],
                                    end = points[k],
                                    strokeWidth = 2.5.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                        strokes.forEach { drawStroke(it) }
                        drawStroke(currentStroke)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            LecturePlayerProgress(
                progressState = progressState,
                index = index,
                total = timeline.size,
                onSeek = { fraction ->
                    // 0.4.39：拖动进度条回放任意一句；回放定位后先暂停，由用户决定继续或再听
                    val target = (fraction * timeline.size).toInt().coerceIn(0, timeline.lastIndex)
                    cursor = target
                    waitingForMore = false
                    progressState.floatValue = 0f
                    spokenState.intValue = 0
                    everPlayed = true
                    playing = false
                }
            )
            Spacer(Modifier.height(10.dp))
            // 0.4.29：上屏固定图形/板书，下屏固定高度的滚动讲解区（朗读稿 + 当前步骤 + 全部步骤手风琴）
            // 0.4.30：朗读稿与进度改为叶子组件读取状态；自动滚动独立协程且不打断用户手动滑动。
            val showBoard = boardText.isNotBlank() && !stateNow.hasVisibleObjects()
            val stepStartIndex = 2 + if (showBoard) 1 else 0
            val listState = rememberLazyListState()
            LaunchedEffect(current.stepIndex, showBoard) {
                // 用户正在手动滑动时不抢滚动；滚动失败也不影响播放协程
                if (!listState.isScrollInProgress) {
                    runCatching { listState.animateScrollToItem(stepStartIndex + current.stepIndex) }
                }
            }
            val voiceLabel = when {
                playing && narrator.cloudAvailable -> "云 TTS · 逐字同步"
                playing -> "系统 TTS · 逐句同步"
                systemReady == false -> "语音不可用 · 按节奏播放"
                else -> "字幕"
            }
            Box(
                Modifier.fillMaxWidth().height(252.dp).clip(RoundedCornerShape(15.dp)).background(p.codeFill)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "subtitle") {
                        LectureSubtitleItem(
                            say = cue.say,
                            spokenState = spokenState,
                            everPlayed = everPlayed,
                            completed = completed,
                            playing = playing,
                            voiceLabel = voiceLabel
                        )
                    }
                    if (showBoard) {
                        item(key = "board") {
                            // 0.4.31：板书做成带边框的高亮推导盒，公式做 Unicode 数学排版
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(p.accent.copy(alpha = 0.10f))
                                    .border(1.dp, p.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 11.dp, vertical = 9.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier.width(3.dp).height(14.dp)
                                            .clip(RoundedCornerShape(2.dp)).background(p.accent)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("板书", fontSize = 10.5.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.height(5.dp))
                                // 0.4.32：板书交给本地 KaTeX 做完整 LaTeX 排版（分式、积分、根号、上下标）
                                LatexMathText(
                                    text = boardText,
                                    dark = p.isDark,
                                    fontSize = 15.sp,
                                    lineHeight = 26.sp
                                )
                            }
                        }
                    }
                    item(key = "steps-header") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("全部步骤 · 点步骤跳转", fontSize = 10.5.sp, color = p.muted, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.weight(1f))
                            Text("${current.stepIndex + 1}/${steps.size}", fontSize = 10.sp, color = p.muted)
                        }
                    }
                    itemsIndexed(steps, key = { i, _ -> "step-$i" }) { i, s ->
                        val isCurrent = i == current.stepIndex
                        val isAsked = askStep == i
                        var extendOpen by remember(lessonKey, i) { mutableStateOf(false) }
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(
                                    when {
                                        isAsked -> p.accent.copy(alpha = 0.22f)
                                        isCurrent -> p.accent.copy(alpha = 0.16f)
                                        else -> p.chipFill
                                    }
                                )
                                .border(
                                    1.dp,
                                    if (isAsked) p.accent else Color.Transparent,
                                    RoundedCornerShape(12.dp)
                                )
                                // 0.4.30：视觉降噪——已讲步骤降低透明度，未讲步骤保持可读
                                .alpha(if (!isCurrent && !isAsked && i < current.stepIndex) 0.55f else 1f)
                                .clickable { jumpToStep(i) }
                                .animateContentSize()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${i + 1}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCurrent) p.accent else p.muted
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    MathPretty.pretty(s.title),
                                    fontSize = 13.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isCurrent) p.accent else if (i < current.stepIndex) p.muted else p.text,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isAsked) {
                                    Spacer(Modifier.width(5.dp))
                                    GlassBadge("提问定位", InkToneKind.Info)
                                } else if (isCurrent) GlassBadge("当前", InkToneKind.Accent)
                            }
                            if (isCurrent) {
                                if (s.keyPoint.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text("✦ " + MathPretty.pretty(s.keyPoint), fontSize = 11.5.sp, lineHeight = 18.sp, color = p.accent)
                                }
                                if (s.narration.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(s.narration, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                                }
                            }
                            // 0.4.38：就地追问——每条步骤旁边都有「我要提问」，AI 解释直接留在这条步骤里
                            val aiTurns = tutorTurns.filter { it.stepIndex == i && it.role == "ai" }
                            if (aiTurns.isNotEmpty()) {
                                val latest = aiTurns.last()
                                Spacer(Modifier.height(5.dp))
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .background(p.accent.copy(alpha = 0.10f))
                                        .border(1.dp, p.accent.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text("老师就地答疑", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.accent)
                                    Text(latest.text, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.text)
                                    if (latest.board.isNotBlank()) {
                                        LatexMathText(
                                            text = latest.board,
                                            dark = p.isDark,
                                            fontSize = 12.sp,
                                            lineHeight = 19.sp
                                        )
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GlassPillButton(
                                    text = if (extendOpen) "收起延伸" else "延伸卡片",
                                    onClick = { extendOpen = !extendOpen }
                                )
                                Spacer(Modifier.weight(1f))
                                GlassPillButton(
                                    text = if (i == current.stepIndex) "我要提问" else "提问这一步",
                                    onClick = { onAskStep(i) }
                                )
                            }
                            // 0.4.39：延伸卡片就地展开（缘由 / 其他解法对比 / 易错点），像便利贴贴在步骤旁
                            if (extendOpen) {
                                Spacer(Modifier.height(5.dp))
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .background(p.codeFill)
                                        .border(1.dp, p.accent.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 9.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text("延伸卡片", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.accent)
                                    if (s.keyPoint.isNotBlank()) {
                                        Text("这一步为什么这样做：${MathPretty.pretty(s.keyPoint)}", fontSize = 11.5.sp, lineHeight = 18.sp, color = p.text)
                                    }
                                    val caution = lesson.problem.approaches.firstOrNull()?.caution.orEmpty()
                                        .ifBlank { lesson.problem.keyMethod }
                                    if (caution.isNotBlank()) {
                                        Text("易错点提醒：${MathPretty.pretty(caution)}", fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                                    }
                                    val others = lesson.problem.approaches.drop(1)
                                    if (others.isNotEmpty()) {
                                        Text("其他解法对比", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                                        others.forEach { alt ->
                                            Text(
                                                "· ${alt.name.ifBlank { "备选解法" }}：${MathPretty.pretty(alt.idea)}",
                                                fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                                            )
                                        }
                                    }
                                    if (lesson.quickChecks.isNotEmpty()) {
                                        val q = lesson.quickChecks.getOrNull(i % lesson.quickChecks.size)
                                        if (q != null && q.explanation.isNotBlank()) {
                                            Text("相关小测解析：${q.explanation}", fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (completed) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(p.accent.copy(alpha = 0.13f)).padding(12.dp)
                ) {
                    Column {
                        Text("讲解完成 · 参考答案", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                        if (lesson.problem.answer.isNotBlank()) {
                            Spacer(Modifier.height(5.dp))
                            LatexMathText(
                                text = lesson.problem.answer,
                                dark = p.isDark,
                                fontSize = 14.5.sp,
                                lineHeight = 23.sp
                            )
                        }
                        if (lesson.problem.keyMethod.isNotBlank()) {
                            Spacer(Modifier.height(5.dp))
                            Text("关键方法：" + lesson.problem.keyMethod, fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
                        }
                    }
                }
            }
            Spacer(Modifier.height(11.dp))
            if (!everPlayed) {
                if (preparing) {
                    LecturePreparingIndicator()
                } else {
                    // 0.4.38：先想一想——必须先在提问区思考/作答，才允许进入正式推导
                    LectureWarmupGate(
                        warmups = warmups,
                        answers = warmupAnswers,
                        notes = warmupNotes,
                        onSelect = onAnswerWarmup,
                        onNote = onAnswerWarmupNote
                    )
                    if (warmups.isNotEmpty()) Spacer(Modifier.height(10.dp))
                    GlassPrimaryButton(
                        text = if (warmupDone) "开始授课 · 分步板书" else "先完成上面的思考",
                        onClick = { if (warmupDone) preparing = true },
                        enabled = warmupDone,
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    )
                    if (!warmupDone) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "先在上方作答或写下想法，再进入「正式推导准备中」的分步讲解。",
                            fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted
                        )
                    }
                }
            } else {
                // 0.4.27：倍速选择（0.75–3.0），点一下循环切换并立即生效
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("语速", fontSize = 10.5.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                    LECTURE_SPEEDS.forEach { s ->
                        GlassPillButton(
                            text = formatSpeed(s),
                            onClick = { speed = s },
                            active = kotlin.math.abs(speed - s) < 0.001f
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    // 0.4.38：全局控制「回看」——跳回第一步重新播放
                    GlassPillButton(text = "回看", onClick = { jumpToStep(0) })
                    Spacer(Modifier.width(8.dp))
                    // 0.4.39：手写批注开关与清除
                    GlassPillButton(
                        text = if (annotateOn) "退出批注" else "手写批注",
                        onClick = { annotateOn = !annotateOn },
                        active = annotateOn
                    )
                    if (strokes.isNotEmpty() || currentStroke.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        GlassPillButton(
                            text = "清除批注",
                            onClick = {
                                strokes.clear()
                                currentStroke.clear()
                            }
                        )
                    }
                }
                if (annotateOn) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "手写批注已开启：直接在画面上拖动书写/标记，退出批注后恢复正常滑动。",
                        fontSize = 10.5.sp, lineHeight = 17.sp, color = p.accent
                    )
                }
                Spacer(Modifier.height(7.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassPillButton(
                        text = "上一步", onClick = { jumpToStep(current.stepIndex - 1) },
                        enabled = current.stepIndex > 0
                    )
                    val primaryLabel = when {
                        playing -> "暂停"
                        completed -> "再讲一遍"
                        else -> "继续"
                    }
                    GlassPrimaryButton(
                        text = primaryLabel,
                        onClick = {
                            when {
                                playing -> playing = false
                                completed -> { cursor = 0; progressState.floatValue = 0f; spokenState.intValue = 0; playing = true }
                                else -> playing = true
                            }
                        },
                        modifier = Modifier.weight(1f).height(42.dp)
                    )
                    GlassPillButton(
                        text = "下一步", onClick = { jumpToStep(current.stepIndex + 1) },
                        enabled = current.stepIndex < steps.lastIndex
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                steps.forEachIndexed { i, s ->
                    GlassPillButton(
                        text = "${i + 1}. " + MathPretty.pretty(s.title).take(12),
                        onClick = { jumpToStep(i) },
                        active = i == current.stepIndex
                    )
                }
            }
        }
    }
}

/** 本句新增了哪些对象（用于「边讲边长出来」的动画） */
private fun sceneDiff(before: SceneState, after: SceneState): Set<String> {
    val out = HashSet<String>()
    out += after.points.keys - before.points.keys
    out += after.lines.keys - before.lines.keys
    out += after.polygons.keys - before.polygons.keys
    out += after.angles.keys - before.angles.keys
    return out
}

private fun cueEstimateMs(say: String): Long =
    (say.length * 195L).coerceIn(1_400L, 30_000L)

/** 0.4.27：可选朗读倍速 */
private val LECTURE_SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f, 3f)

private fun formatSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"

/** 词级时间戳 → 已经念到第几个字 */
private fun charsSpoken(clip: VoiceClip, positionMs: Long, totalChars: Int): Int {
    val boundaries: List<VoiceBoundary> = clip.boundaries
    if (boundaries.isEmpty()) return totalChars
    var count = 0
    for (b in boundaries) {
        if (b.endMs > positionMs) break
        count += b.text.length.coerceAtLeast(1)
    }
    return count.coerceIn(0, totalChars)
}

/* ---------------------- 0.4.30：重组隔离的叶子组件 ---------------------- */

/** 视觉区：只有它读取每帧变化的 progress，父级与步骤列表不随之重组。 */
@Composable
private fun LecturePlayerStage(
    step: LectureStep,
    lessonSolid: Boolean,
    stateNow: SceneState,
    focus: List<String>,
    newIds: Set<String>,
    progressState: State<Float>,
    boardText: String
) {
    val progress = progressState.value
    when {
        step.visual.type.equals("graph", ignoreCase = true) ->
            LectureGraphCard(step = step, progress = progress, modifier = Modifier.fillMaxWidth())
        lessonSolid && stateNow.hasVisibleObjects() ->
            LectureSolidCanvas(state = stateNow, focus = focus, modifier = Modifier.fillMaxWidth())
        stateNow.hasVisibleObjects() ->
            LectureSceneCanvas(
                state = stateNow, focus = focus, newIds = newIds,
                growth = (progress / 0.6f).coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth()
            )
        else -> LectureVisualCanvas(
            visual = step.visual, progress = progress,
            modifier = Modifier.fillMaxWidth(), fallbackBoard = boardText
        )
    }
}

/** 进度条：独立读取 progress，避免每帧重组整个播放器；0.4.39 支持点按/拖动回放定位。 */
@Composable
private fun LecturePlayerProgress(
    progressState: State<Float>,
    index: Int,
    total: Int,
    onSeek: (Float) -> Unit = {}
) {
    val p = rememberGlassPalette()
    val overall = ((index + progressState.value) / total.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    Box(
        Modifier.fillMaxWidth().height(18.dp)
            .pointerInput(total) {
                detectTapGestures { off ->
                    onSeek((off.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            }
            .pointerInput(total) {
                detectHorizontalDragGestures { change, _ ->
                    onSeek((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(p.chipFill)) {
            Box(Modifier.fillMaxWidth(overall.coerceIn(0.01f, 1f)).height(4.dp).background(p.accent))
        }
    }
}

/** 朗读稿字幕：渐进露出 + 闪烁光标，仅本组件随逐字进度重组。 */
@Composable
private fun LectureSubtitleItem(
    say: String,
    spokenState: State<Int>,
    everPlayed: Boolean,
    completed: Boolean,
    playing: Boolean,
    voiceLabel: String
) {
    val p = rememberGlassPalette()
    val target = LecturePlaybackRules.revealTarget(
        everPlayed = everPlayed,
        completed = completed,
        playing = playing,
        spoken = spokenState.value,
        totalLength = say.length
    )
    val shown by animateIntAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 120),
        label = "reveal"
    )
    val visible = shown.coerceIn(0, say.length)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("朗读稿", fontSize = 10.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(voiceLabel, fontSize = 9.5.sp, color = p.muted)
        }
        Spacer(Modifier.height(4.dp))
        Row {
            Text(
                text = say.take(visible),
                fontSize = 14.sp, lineHeight = 23.sp, color = p.text,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (playing && visible < say.length) {
                Spacer(Modifier.width(2.dp))
                BlinkingCaret()
            }
        }
    }
}

/** 0.4.30：用 infiniteRepeatable 驱动光标呼吸闪烁，而不是每帧修改文案。 */
@Composable
private fun BlinkingCaret() {
    val p = rememberGlassPalette()
    val transition = rememberInfiniteTransition(label = "caret")
    val caretAlpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 520), repeatMode = RepeatMode.Reverse),
        label = "caretAlpha"
    )
    Text("▍", fontSize = 14.sp, lineHeight = 23.sp, color = p.accent.copy(alpha = caretAlpha))
}

/** 0.4.38：完成「先想一想」后的「正式推导准备中…」过渡动画。 */
@Composable
private fun LecturePreparingIndicator() {
    val p = rememberGlassPalette()
    val transition = rememberInfiniteTransition(label = "preparing")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 700), repeatMode = RepeatMode.Reverse),
        label = "preparingAlpha"
    )
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(14.dp))
            .background(p.accent.copy(alpha = 0.14f)),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "正式推导准备中…",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = p.accent.copy(alpha = alpha)
        )
    }
}

/** 0.4.30：等待下一段分镜时的「正在整理思路…」轻量动效，降低等待焦虑。 */
@Composable
private fun LectureThinkingIndicator() {
    val p = rememberGlassPalette()
    val transition = rememberInfiniteTransition(label = "thinking")
    val wave by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1200), repeatMode = RepeatMode.Restart),
        label = "thinkingWave"
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("正在整理思路", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = p.accent)
        repeat(3) { i ->
            val t = (wave + i * 0.33f) % 1f
            val dotAlpha = 0.25f + 0.75f * kotlin.math.abs(1f - 2f * t)
            Box(
                Modifier.width(5.dp).height(5.dp).clip(RoundedCornerShape(50))
                    .background(p.accent.copy(alpha = dotAlpha))
            )
        }
    }
}
