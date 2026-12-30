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
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.lecture.LatexHtml
import com.tomato.clock.domain.lecture.LectureCue
import com.tomato.clock.domain.lecture.LectureCueSplitter
import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.lecture.LectureMark
import com.tomato.clock.domain.lecture.LecturePlaybackRules
import com.tomato.clock.domain.lecture.LectureProblem
import com.tomato.clock.domain.lecture.LectureStep
import com.tomato.clock.domain.lecture.LectureTutorTurn
import com.tomato.clock.domain.lecture.LectureVisual
import com.tomato.clock.domain.lecture.LectureWarmupRules
import com.tomato.clock.domain.lecture.MathPretty
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.LatexMathText
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 关键方法卡（浅黄便利贴）配色 */
private val MethodFill = Color(0x26E8B35A)
private val MethodBorder = Color(0x66E0A84A)
private val SummaryFill = Color(0x224C9A6A)
private val SummaryBorder = Color(0x665B9E7A)

/**
 * 0.4.41：一句一行的板书时间轴。
 * 每行对应一条 cue（模型给的或本地切句），板书按行逐字写出，TTS 同时朗读同一句。
 */
private data class BoardLine(
    val step: Int,
    val lineInStep: Int,
    val lineCount: Int,
    val text: String,
    val marks: List<LectureMark> = emptyList()
)

private fun buildBoardLines(lesson: LectureLesson): List<BoardLine> =
    lesson.steps.flatMapIndexed { stepIndex, step ->
        val rawCues: List<LectureCue> = step.cues.filter { it.say.isNotBlank() }
        val cues = rawCues.ifEmpty {
            LectureCueSplitter.split(step.narration).map { LectureCue(say = it.say) }
        }.filter { it.say.isNotBlank() }.ifEmpty {
            listOf(LectureCue(say = step.narration.ifBlank { step.title }.ifBlank { "第 ${stepIndex + 1} 步" }))
        }
        cues.mapIndexed { lineIndex, cue ->
            BoardLine(
                step = stepIndex,
                lineInStep = lineIndex,
                lineCount = cues.size,
                text = cue.say,
                marks = cue.marks
            )
        }
    }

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
        Text(
            "点「开始授课」后会自动逐句讲解并朗读：讲到需要动图的地方，画面会自己滑上去演示，讲完再滑回板书。",
            fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
        )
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
 * 0.4.41：自动播放的板书课堂。
 * 顶部原题固定；「先想一想」下方是动画舞台（需要时自动滑上去演示）；板书按句逐字写出；
 * 底栏上方实时显示正在朗读的内容，底栏提供暂停/上一句/下一句/倍速/回看。
 */
@Composable
internal fun LectureBoardView(
    lesson: LectureLesson,
    tutorTurns: List<LectureTutorTurn>,
    tutorBusy: Boolean = false,
    tutorError: String? = null,
    /** 0.4.61：后续分镜是否已全部生成；false 时讲完当前已生成内容要停在「正在思考」 */
    generationComplete: Boolean = true,
    generatedSteps: Int = lesson.steps.size,
    plannedSteps: Int = maxOf(lesson.outline.size, lesson.steps.size),
    continuationError: String? = null,
    onResume: () -> Unit = {},
    onAskStep: (Int) -> Unit,
    onOpenTeachBack: () -> Unit,
    onOpenInsight: () -> Unit,
    onExit: () -> Unit
) {
    val p = rememberGlassPalette()
    val context = LocalContext.current
    val steps = lesson.steps
    // 0.4.61：边讲边写时后续分镜会分批到达，steps 变化必须重建时间轴（之前只按 createdAt 缓存会停在旧步骤）
    val lines = remember(lesson.createdAt, lesson.steps) { buildBoardLines(lesson) }
    val warmups = remember(lesson.createdAt, lesson.warmups, lesson.quickChecks) {
        LectureWarmupRules.resolve(lesson)
    }
    // 每一步在整条时间轴上的第一行下标，用来判断「这一行讲到没有」
    val stepStart = remember(lines) {
        val map = LinkedHashMap<Int, Int>()
        lines.forEachIndexed { i, l -> if (!map.containsKey(l.step)) map[l.step] = i }
        map
    }

    var cursor by remember(lesson.createdAt) { mutableIntStateOf(0) }
    var typed by remember(lesson.createdAt) { mutableIntStateOf(0) }
    var playing by remember(lesson.createdAt) { mutableStateOf(lines.isNotEmpty()) }
    var speed by remember(lesson.createdAt) { mutableFloatStateOf(1f) }
    var moreMenuOpen by remember(lesson.createdAt) { mutableStateOf(false) }
    // 0.4.44：先显示「先想一想」，等首句语音开始合成（或语音不可用时回退）后才展开板书
    var boardReady by remember(lesson.createdAt) { mutableStateOf(false) }
    // 已经发起过朗读的 cursor，避免首句被重复 speak 打断
    var spokenCursor by remember(lesson.createdAt) { mutableIntStateOf(-1) }
    var replayTick by remember(lesson.createdAt) { mutableIntStateOf(0) }
    // 0.4.61：讲完已生成内容时是否正等待后续分镜；新分镜到达后自动接着讲
    var waitingMore by remember(lesson.createdAt) { mutableStateOf(false) }
    var resumeKey by remember(lesson.createdAt) { mutableIntStateOf(0) }
    var ttsReady by remember { mutableStateOf<Boolean?>(null) }
    var speechUnavailable by remember { mutableStateOf(false) }
    val narrator = remember { LectureNarrator(context) }
    DisposableEffect(Unit) {
        narrator.onSystemReady = { ok -> ttsReady = ok }
        // 系统引擎可能在本组合挂载前就初始化完成，补读一次结果避免一直停在「想一想」
        narrator.systemLastReady()?.let { ttsReady = it }
        onDispose { narrator.release() }
    }

    val scroll = rememberScrollState()
    var animTop by remember(lesson.createdAt) { mutableIntStateOf(-1) }
    val stepTops = remember(lesson.createdAt) { mutableStateMapOf<Int, Int>() }
    val lineLocalTops = remember(lesson.createdAt) { mutableStateMapOf<Int, Int>() }
    var problemTop by remember(lesson.createdAt) { mutableIntStateOf(-1) }
    var problemHeight by remember(lesson.createdAt) { mutableIntStateOf(0) }
    var viewportHeight by remember(lesson.createdAt) { mutableIntStateOf(0) }
    var followUpTop by remember(lesson.createdAt) { mutableIntStateOf(-1) }
    var summaryTop by remember(lesson.createdAt) { mutableIntStateOf(-1) }
    var thinkingTop by remember(lesson.createdAt) { mutableIntStateOf(-1) }
    val density = LocalDensity.current

    val currentLine = lines.getOrNull(cursor)
    val currentStep = currentLine?.step ?: (steps.size - 1).coerceAtLeast(0)
    // 0.4.61：讲完已生成内容但后台还在写后续分镜 → 停在「正在思考」，不再提前蹦出课堂小结
    val tail = LecturePlaybackRules.boardTail(
        cursor = cursor,
        lineCount = lines.size,
        generationComplete = generationComplete,
        continuationError = continuationError,
        demo = lesson.demo
    )
    val finished = tail.finished
    val waitingForMore = tail.waitingForMore
    val interrupted = tail.interrupted
    val revealed = when {
        lines.isEmpty() -> 0
        !boardReady -> 0
        finished || interrupted -> steps.size
        else -> currentStep + 1
    }
    val currentVisual = steps.getOrNull(currentStep)?.visual
    val visualForStage = currentVisual?.takeIf {
        boardReady && !finished && !waitingForMore && !interrupted && canRenderLectureVisual(it)
    }
    val hasVisual = visualForStage != null

    // 0.4.53：原题题干上的手写圈画——按讲解进度逐步出现（讲过的批注留在题面上）
    val problemMarksWithLine = remember(lines) {
        val out = ArrayList<Pair<LectureMark, Int>>()
        lines.forEachIndexed { li, line ->
            line.marks.filter { it.target == "problem" && it.text.isNotBlank() }.forEach { m -> out.add(m to li) }
        }
        out
    }
    val problemMarks = remember(problemMarksWithLine) { problemMarksWithLine.map { it.first } }
    val activeProblemMarkCount = when {
        !boardReady -> 0
        finished || interrupted -> problemMarks.size
        else -> problemMarksWithLine.count { it.second <= cursor }
    }

    val showStickyProblem by remember(lesson.createdAt) {
        derivedStateOf { problemTop >= 0 && scroll.value >= problemTop }
    }
    val stickyReservePx = remember(problemHeight, density) {
        if (problemHeight > 0) problemHeight + with(density) { 16.dp.roundToPx() } else 0
    }
    val bottomReservePx = remember(density) { with(density) { 132.dp.roundToPx() } }
    val adjustedScrollTarget: (Int) -> Int = { contentY ->
        when {
            problemTop < 0 -> contentY.coerceAtLeast(0)
            contentY - stickyReservePx >= problemTop -> (contentY - stickyReservePx).coerceAtLeast(0)
            else -> contentY.coerceAtLeast(0)
        }
    }

    // 0.4.46：云端 TTS 优先——先显示「先想一想」，等首句语音合成完成后再进入板书；云端失败自动回退系统 TTS
    LaunchedEffect(playing, cursor, replayTick, speed) {
        if (!playing || boardReady || cursor != 0) return@LaunchedEffect
        val line = lines.firstOrNull()
        if (line == null) {
            boardReady = true
            return@LaunchedEffect
        }
        // 先让学生看到「先想一想」
        delay((900f / speed).toLong().coerceAtLeast(300L))
        narrator.speed = speed
        // 1) 云端 TTS：首句合成完成即开始板书并朗读
        val cloudClip = narrator.clip(line.text)
        if (cloudClip != null && narrator.playClip(cloudClip) { }) {
            speechUnavailable = false
            spokenCursor = 0
            boardReady = true
            return@LaunchedEffect
        }
        // 2) 云端失败：回退系统 TTS（最多等它初始化 1.5 秒）
        var waited = 0L
        while (ttsReady == null && waited < 1500L) {
            delay(100L)
            waited += 100L
        }
        if (ttsReady == true && narrator.systemSpeak("cue-0", line.text)) {
            speechUnavailable = false
            spokenCursor = 0
        } else {
            speechUnavailable = true
        }
        boardReady = true
    }

    // 一句一句自动推进：云端 TTS 优先（失败回退系统 TTS）+ 板书逐字写出
    LaunchedEffect(cursor, playing, speed, boardReady, replayTick, resumeKey) {
        if (!playing || !boardReady) return@LaunchedEffect
        val line = lines.getOrNull(cursor) ?: return@LaunchedEffect
        narrator.speed = speed
        var clipDurationMs = 0L
        if (spokenCursor != cursor) {
            val clip = narrator.clip(line.text)
            val cloudPlayed = clip != null && narrator.playClip(clip) { }
            if (cloudPlayed) {
                clipDurationMs = narrator.durationMs()
                speechUnavailable = false
            } else if (ttsReady == true && narrator.systemSpeak("cue-$cursor", line.text)) {
                speechUnavailable = false
            } else {
                speechUnavailable = true
            }
            spokenCursor = cursor
        } else if (narrator.isPlaying()) {
            // 首句由「先想一想」阶段启动 / 或切换倍速后重算节奏
            clipDurationMs = narrator.durationMs()
        }
        // 后台预取下句云端语音，句间衔接更顺
        lines.getOrNull(cursor + 1)?.takeIf { it.text.isNotBlank() }?.let { next ->
            launch { narrator.prefetch(next.text) }
        }
        // 有云端音频时按音频时长分摊每字节奏，没有则回退固定节奏
        val perChar = if (clipDurationMs > 0L) {
            (clipDurationMs.toFloat() / speed / line.text.length.coerceAtLeast(1))
                .toLong().coerceIn(40L, 500L)
        } else {
            (200f / speed).toLong().coerceIn(40L, 420L)
        }
        var i = typed
        while (i < line.text.length) {
            delay(perChar)
            i += 1
            typed = i
        }
        // 本步最后一句：动画舞台停留做对比 → 滑回本步板书 → 再看板书继续
        val lastOfStep = line.lineInStep == line.lineCount - 1
        val stepVisual = steps.getOrNull(line.step)?.visual
        val stepHasVisual = stepVisual != null && canRenderLectureVisual(stepVisual)
        if (lastOfStep && stepHasVisual) {
            delay((1100f / speed).toLong().coerceAtLeast(400L))
            val back = stepTops[line.step] ?: -1
            if (back >= 0) runCatching { scroll.animateScrollTo(adjustedScrollTarget(back)) }
            delay((700f / speed).toLong().coerceAtLeast(260L))
        } else {
            delay(((if (lastOfStep) 1200f else 420f) / speed).toLong().coerceAtLeast(150L))
        }
        if (cursor < lines.lastIndex) {
            cursor += 1
            typed = 0
        } else {
            // 0.4.61：讲完当前已生成内容；若后续分镜还在写，先停在「正在思考」，写完自动接着讲
            playing = false
            typed = 0
            cursor = lines.size
            waitingMore = !generationComplete && !lesson.demo
        }
    }

    // 0.4.61：后台续写的新分镜到达 → 自动接着讲下一句（不用用户手动点播放）
    LaunchedEffect(lines.size, generationComplete) {
        if (waitingMore && cursor < lines.size && !finished) {
            waitingMore = false
            typed = 0
            if (!playing) playing = true
            resumeKey += 1
        }
        if (finished || interrupted) waitingMore = false
    }

    // 0.4.61：等待后续分镜 / 续写中断时，把「正在思考」提示卡滚进视野
    LaunchedEffect(waitingForMore, interrupted, thinkingTop) {
        if (!waitingForMore && !interrupted) return@LaunchedEffect
        delay(220)
        withFrameNanos { }
        val top = thinkingTop
        if (top >= 0) {
            runCatching {
                scroll.animateScrollTo(adjustedScrollTarget((top - with(density) { 10.dp.roundToPx() }).coerceAtLeast(0)))
            }
        }
    }

    // 0.4.53：讲完自动滑到课堂小结（关键方法 + 全课归纳）
    LaunchedEffect(finished, summaryTop) {
        if (!finished) return@LaunchedEffect
        delay(340)
        withFrameNanos { }
        val top = summaryTop
        val target = if (top >= 0) {
            adjustedScrollTarget((top - with(density) { 10.dp.roundToPx() }).coerceAtLeast(0))
        } else {
            scroll.maxValue
        }
        runCatching { scroll.animateScrollTo(target) }
    }

    // 回看：回到顶部重新从「先想一想」开始
    LaunchedEffect(replayTick) {
        if (replayTick > 0) runCatching { scroll.animateScrollTo(0) }
    }

    // 0.4.52：用户追问 / 没听懂时，自动滚到黑板末尾「老师继续写」的位置，像老师接着往下写
    LaunchedEffect(tutorTurns.size, tutorBusy, tutorError) {
        if (tutorTurns.isEmpty() && !tutorBusy && tutorError.isNullOrBlank()) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val target = if (followUpTop >= 0) adjustedScrollTarget(followUpTop) else scroll.maxValue
        runCatching { scroll.animateScrollTo(target) }
    }

    // 0.4.44：文字稿讲到哪，页面就跟到哪（吸顶原题不遮挡当前板书）
    LaunchedEffect(cursor, boardReady, finished, hasVisual, animTop, problemTop, viewportHeight, replayTick) {
        if (!boardReady || finished) return@LaunchedEffect
        val line = lines.getOrNull(cursor) ?: return@LaunchedEffect
        // 等两帧让新行 / 动画舞台完成布局测量
        withFrameNanos { }
        withFrameNanos { }
        val stepTop = stepTops[line.step] ?: -1
        if (stepTop < 0) return@LaunchedEffect
        if (line.lineInStep == 0) {
            val contentY = if (hasVisual && animTop >= 0) animTop else stepTop
            val target = adjustedScrollTarget(contentY)
            if (target > 0 && target != scroll.value) runCatching { scroll.animateScrollTo(target) }
        } else {
            val localY = lineLocalTops[cursor] ?: return@LaunchedEffect
            if (viewportHeight <= 0) return@LaunchedEffect
            val lineY = stepTop + localY
            val reserve = if (problemTop >= 0 && lineY >= problemTop) stickyReservePx else 0
            val padTop = with(density) { 12.dp.roundToPx() }
            val lineGuard = with(density) { 44.dp.roundToPx() }
            val visibleTop = scroll.value + reserve + padTop
            val visibleBottom = scroll.value + viewportHeight - bottomReservePx
            if (lineY < visibleTop || lineY > visibleBottom - lineGuard) {
                val lead = with(density) { 64.dp.roundToPx() }
                val target = (lineY - reserve - lead).coerceAtLeast(0)
                if (target != scroll.value) runCatching { scroll.animateScrollTo(target) }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
        // 全屏滚动：内层顶栏（返回/⋮）+ 进度标题 + 原题全部随页面滚动
        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewportHeight = it.height }) {
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll)
                    .padding(horizontal = 14.dp).padding(top = 10.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 内层顶栏：随页面一起上滑
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircleTopIconButton(icon = Icons.AutoMirrored.Filled.ArrowBack, desc = "返回", p = p, onClick = onExit)
                    Spacer(Modifier.weight(1f))
                    Box {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape)
                                .background(p.chipFill)
                                .border(1.dp, p.chipBorder, CircleShape)
                                .clickable { moreMenuOpen = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = "更多",
                                tint = p.text,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = moreMenuOpen,
                            onDismissRequest = { moreMenuOpen = false },
                            modifier = Modifier.background(p.panelBottom)
                        ) {
                            DropdownMenuItemGlass("换你来讲", p = p, onClick = {
                                moreMenuOpen = false
                                onOpenTeachBack()
                            })
                            DropdownMenuItemGlass("功能调节 · 学情", p = p, onClick = {
                                moreMenuOpen = false
                                onOpenInsight()
                            })
                            DropdownMenuItemGlass(
                                text = "倍速 ${speedLabel(speed)}",
                                p = p,
                                onClick = {
                                    speed = when (speed) {
                                        1f -> 1.25f
                                        1.25f -> 1.5f
                                        1.5f -> 0.75f
                                        else -> 1f
                                    }
                                }
                            )
                        }
                    }
                }

                // 进度标题：随页面一起滑动
                Text(
                    when {
                        steps.isEmpty() -> "板书讲解"
                        waitingForMore -> "第 ${revealed.coerceIn(1, steps.size)}/${plannedSteps.coerceAtLeast(steps.size)} 步 · 正在等后续分镜"
                        else -> "第 ${revealed.coerceIn(1, steps.size)}/${steps.size} 步"
                    },
                    fontSize = 12.sp,
                    color = p.muted
                )
                ProblemPlainCard(
                    problem = lesson.problem,
                    p = p,
                    marks = problemMarks,
                    activeMarkCount = activeProblemMarkCount,
                    modifier = Modifier
                        .onGloballyPositioned { problemTop = it.positionInParent().y.toInt() }
                        .onSizeChanged { problemHeight = it.height }
                )

                LectureWarmupBoard(warmups = warmups, lesson = lesson, p = p)

            // 动画舞台：固定在「先想一想」下方，只在当前步骤需要演示时出现
            val stageVisual = visualForStage
            if (stageVisual != null) {
                val stepLineCount = currentLine?.lineCount ?: 1
                val done = (currentLine?.lineInStep ?: 0) + (typed.toFloat() / (currentLine?.text?.length ?: 1).coerceAtLeast(1))
                val progress = (done / stepLineCount.toFloat()).coerceIn(0.02f, 1f)
                Column(
                    Modifier.fillMaxWidth()
                        .onGloballyPositioned { animTop = it.positionInParent().y.toInt() }
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.codeFill)
                        .border(1.dp, p.chipBorder, RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("动画演示", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = p.accent)
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (stageVisual.caption.isNotBlank()) stageVisual.caption else "跟着讲解同步绘制",
                            fontSize = 10.sp, color = p.muted
                        )
                    }
                    LectureVisualCanvas(
                        visual = stageVisual,
                        progress = progress,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else if (animTop >= 0) {
                // 本步不需要动画：舞台收起，避免占位
                LaunchedEffect(Unit) { animTop = -1 }
            }

            steps.take(revealed).forEachIndexed { index, step ->
                Column(
                    Modifier.onGloballyPositioned { stepTops[index] = it.positionInParent().y.toInt() }
                ) {
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 6 }
                    ) {
                        BoardStepBlock(
                            index = index,
                            step = step,
                            lines = lines.filter { it.step == index },
                            globalStart = stepStart[index] ?: 0,
                            cursor = cursor,
                            typed = typed,
                            p = p,
                            onLineTop = { global, localY -> lineLocalTops[global] = localY }
                        )
                    }
                }
            }

            // 0.4.61：后续分镜还没写完时不提前出课堂小结——显示「正在思考」并等待自动续播
            if (waitingForMore || interrupted) {
                Column(
                    Modifier.fillMaxWidth()
                        .onGloballyPositioned { thinkingTop = it.positionInParent().y.toInt() }
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.chipFill)
                        .border(1.dp, p.chipBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (waitingForMore) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = p.accent
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            if (waitingForMore) "正在思考下一步…" else "后续分镜生成中断",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.text
                        )
                    }
                    Text(
                        if (waitingForMore) {
                            val done = generatedSteps.coerceAtLeast(steps.size)
                            val total = plannedSteps.coerceAtLeast(done)
                            "已写好 $done/$total 步，老师在准备后面的分镜；准备好会自动接着讲。"
                        } else {
                            (continuationError ?: "后续分镜暂时没有生成成功").take(140)
                        },
                        fontSize = 11.5.sp,
                        lineHeight = 18.sp,
                        color = p.muted
                    )
                    if (interrupted) {
                        GlassPillButton(text = "继续生成", onClick = onResume)
                    }
                }
            }

            if (finished) {
                Column(
                    Modifier.fillMaxWidth()
                        .onGloballyPositioned { summaryTop = it.positionInParent().y.toInt() },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "✎ 课堂小结",
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = PencilPen
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("讲完啦，把方法和易错点带走", fontSize = 10.5.sp, color = p.muted)
                    }
                    LectureKeyMethodCard(lesson = lesson, p = p)
                    LectureSummaryCard(lesson = lesson, p = p)
                }
            }

            // 0.4.52：追问 / 没听懂的回答直接作为新的板书内容继续往下写
            LectureTutorBoardSection(
                turns = tutorTurns,
                busy = tutorBusy,
                error = tutorError,
                p = p,
                modifier = Modifier.onGloballyPositioned { followUpTop = it.positionInParent().y.toInt() }
            )
            if (steps.isEmpty()) {
                Text(
                    "这一课没有分步板书，可以直接看下面的关键方法与归纳。",
                    fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                )
            }
            }
        }
        }

        // 0.4.44：题目滑到顶后吸顶固定（类似待办页分段栏吸顶）
        if (showStickyProblem) {
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(p.strongBottom.copy(alpha = 0.99f))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                ProblemPlainCard(
                    problem = lesson.problem,
                    p = p,
                    marks = problemMarks,
                    activeMarkCount = activeProblemMarkCount
                )
            }
        }

        // ── 以下悬浮层在外部 Box 上（不在 Column 里），使用 align 贴底 ──

        // 实时字幕（首句合成前不显示文字稿）：放在麦克风与播放胶囊之间，与两端按钮同层对齐
        val subtitle = if (boardReady) currentLine?.text.orEmpty() else ""

        // 底栏（0.4.45）：透明悬浮，麦克风 + 中间字幕 + 右侧播放胶囊
        Row(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左下：圆形麦克风白卡
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .background(p.chipFill)
                    .border(1.dp, p.chipBorder, CircleShape)
                    .clickable { onAskStep(currentStep) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Mic,
                    contentDescription = "我要提问",
                    tint = p.text,
                    modifier = Modifier.size(20.dp)
                )
            }

            // 中间：字幕（与按钮同色系玻璃胶囊，轻背景 + 细描边，不抢主视野）
            if (subtitle.isNotBlank()) {
                Row(
                    Modifier.weight(1f)
                        .padding(horizontal = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.chipFill)
                        .border(1.dp, p.chipBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(4.dp).clip(CircleShape)
                            .background(if (playing) p.accent else p.muted)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        buildAnnotatedString {
                            val shown = typed.coerceIn(0, subtitle.length)
                            withStyle(SpanStyle(color = p.text)) { append(subtitle.take(shown)) }
                            withStyle(SpanStyle(color = p.muted.copy(alpha = 0.55f))) { append(subtitle.drop(shown)) }
                        },
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        maxLines = 2
                    )
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            // 右下：胶囊（左回看 + 竖线分隔 + 右播放/暂停）
            Row(
                Modifier.clip(RoundedCornerShape(26.dp))
                    .background(p.chipFill)
                    .border(1.dp, p.chipBorder, RoundedCornerShape(26.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.KeyboardArrowLeft,
                    contentDescription = "回看",
                    tint = p.muted,
                    modifier = Modifier.size(22.dp).clickable {
                        narrator.stop()
                        cursor = 0
                        typed = 0
                        spokenCursor = -1
                        boardReady = false
                        playing = true
                        replayTick += 1
                        waitingMore = false
                        animTop = -1
                        stepTops.clear()
                        lineLocalTops.clear()
                    }
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.width(1.dp).height(20.dp).background(p.chipBorder)
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) "暂停" else "播放",
                    tint = p.accent,
                    modifier = Modifier.size(24.dp).clickable {
                        if (finished) {
                            // 讲完后按播放 = 重新回看整节课
                            narrator.stop()
                            cursor = 0
                            typed = 0
                            spokenCursor = -1
                            boardReady = false
                            replayTick += 1
                            waitingMore = false
                            animTop = -1
                            playing = true
                        } else {
                            if (playing) {
                                narrator.stop()
                                spokenCursor = -1
                            } else {
                                // 继续时从当前句开头重新朗读并逐字写出，保证音画同步
                                typed = 0
                                spokenCursor = -1
                            }
                            playing = !playing
                        }
                    }
                )
            }
        }
        if (speechUnavailable) {
            Text(
                "云端与系统语音均不可用，已按节奏计时讲解（检查网络或安装中文语音）。",
                fontSize = 10.sp, color = p.muted,
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = 72.dp)
            )
        }
    }
}

/** 顶栏圆形图标按钮（截图样式）。 */
@Composable
private fun CircleTopIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    p: GlassPalette,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(40.dp).clip(CircleShape)
            .background(p.chipFill)
            .border(1.dp, p.chipBorder, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = desc, tint = p.text, modifier = Modifier.size(18.dp))
    }
}

/** 「⋮ 更多」下拉菜单项（玻璃风）。 */
@Composable
private fun DropdownMenuItemGlass(text: String, p: GlassPalette, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, fontSize = 14.sp, color = p.text)
    }
}

/** 倍速文案。 */
private fun speedLabel(speed: Float): String = when (speed) {
    1f -> "1.0x"
    1.25f -> "1.25x"
    1.5f -> "1.5x"
    0.75f -> "0.75x"
    else -> "1.0x"
}

/** 顶部固定原题（纯文本卡片，不占大块高度）。0.4.53 支持随讲解在题干上随手圈画。 */
@Composable
internal fun ProblemPlainCard(
    problem: LectureProblem,
    p: GlassPalette,
    modifier: Modifier = Modifier,
    marks: List<LectureMark> = emptyList(),
    activeMarkCount: Int = marks.size
) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(p.chipFill)
            .border(1.dp, p.chipBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("原题", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = p.accent)
            Spacer(Modifier.width(8.dp))
            Text("先看题面，再跟着板书一步一步推", fontSize = 10.sp, color = p.muted)
            if (activeMarkCount > 0) {
                Spacer(Modifier.width(6.dp))
                Text("✎", fontSize = 11.sp, color = PencilPen)
            }
        }
        Spacer(Modifier.height(5.dp))
        LatexMathText(
            text = problem.normalizedText,
            dark = p.isDark,
            fontSize = 14.sp,
            lineHeight = 23.sp,
            marks = marks,
            activeMarkCount = activeMarkCount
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

/**
 * 一条板书步骤：编号 + 标题 + 关键标记 + 目标 + 蓝框公式 + 逐句写出的讲解行。
 * 讲解行按时间轴一行一行出现，正在讲的一行逐字显示，还没讲到的行不出现——像老师在黑板上边讲边写。
 */
@Composable
private fun BoardStepBlock(
    index: Int,
    step: LectureStep,
    lines: List<BoardLine>,
    globalStart: Int,
    cursor: Int,
    typed: Int,
    p: GlassPalette,
    onLineTop: (Int, Int) -> Unit = { _, _ -> }
) {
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
        val allStepMarks = step.cues.flatMap { it.marks }
        val hasModelMarks = allStepMarks.any { it.text.isNotBlank() }
        if (step.keyPoint.isNotBlank()) {
            // 0.4.53：模型没给批注时，用铅笔在「目标」上自动画重点（不同步骤轮换样式）
            val keyText = MathPretty.pretty(step.keyPoint)
            val autoStyle = listOf("wavy", "highlight", "box", "underline", "circle", "double")[index % 6]
            val keyMarks = if (!hasModelMarks && keyText.isNotBlank()) {
                listOf(LectureMark(style = autoStyle, text = keyText, target = "line"))
            } else emptyList()
            PencilText(
                text = "目标：$keyText",
                marks = keyMarks,
                color = p.muted,
                fontSize = 12.sp,
                lineHeight = 19.sp
            )
        }
        if (step.formula.isNotBlank() || step.board.isNotBlank()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(p.codeFill)
                    .border(1.5.dp, PencilPenSoft.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (step.formula.isNotBlank()) {
                    val formulaMarks = allStepMarks.filter { it.target == "formula" && it.text.isNotBlank() }
                    var formulaOverflow by remember(step.formula) { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("✎", fontSize = 10.5.sp, color = PencilPen)
                        Spacer(Modifier.width(4.dp))
                        Text("重点公式", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = PencilPen)
                        // 0.4.60：公式超宽时提示可左右滑动查看
                        if (formulaOverflow) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                "↔ 左右滑动",
                                fontSize = 9.5.sp,
                                color = PencilPen.copy(alpha = 0.82f),
                                maxLines = 1
                            )
                        }
                    }
                    // 0.4.52：纯 LaTeX 核心公式按块级公式渲染（支持 \text{中文}，不再显示源码）
                    // 0.4.60：超宽公式不折行不裁剪，放进横向滚动容器左右滑动查看
                    LatexMathText(
                        text = LatexHtml.formulaMarkdown(step.formula),
                        dark = p.isDark,
                        fontSize = 15.sp,
                        lineHeight = 24.sp,
                        modifier = Modifier.fillMaxWidth(),
                        marks = formulaMarks,
                        activeMarkCount = formulaMarks.size,
                        allowHorizontalScroll = true,
                        onHorizontalOverflow = { formulaOverflow = it }
                    )
                } else {
                    val boardMarks = allStepMarks.filter { it.target == "board" && it.text.isNotBlank() }
                    // 0.4.52：板书含 Markdown + 公式，统一交给 KaTeX/Markdown 渲染
                    LatexMathText(
                        text = step.board,
                        dark = p.isDark,
                        fontSize = 13.sp,
                        lineHeight = 21.sp,
                        modifier = Modifier.fillMaxWidth(),
                        marks = boardMarks,
                        activeMarkCount = boardMarks.size
                    )
                }
            }
        }
        // 逐句板书：已讲完的整行显示；正在讲的一行严格随文字稿逐字出现，未讲的还不出现
        lines.forEachIndexed { i, line ->
            val global = globalStart + i
            val lineMarks = line.marks.filter { it.target == "line" || it.target.isBlank() }
            when {
                global < cursor -> PencilText(
                    text = MathPretty.pretty(line.text),
                    marks = lineMarks,
                    color = p.text.copy(alpha = 0.9f),
                    fontSize = 12.5.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.onGloballyPositioned {
                        onLineTop(global, it.positionInParent().y.toInt())
                    },
                    // 已讲完的行直接显示完整批注，不重播「边讲边画」
                    animateMarks = false
                )
                global == cursor -> {
                    val shown = typed.coerceIn(0, line.text.length)
                    // 批注随文字稿同步出现：念到该短语才画上
                    val activeMarks = lineMarks.filter { m ->
                        val r = findMarkRange(line.text, m)
                        r != null && shown >= r.last + 1
                    }
                    PencilText(
                        text = MathPretty.pretty(line.text.take(shown)),
                        marks = activeMarks,
                        color = p.text,
                        fontSize = 12.5.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.onGloballyPositioned {
                            onLineTop(global, it.positionInParent().y.toInt())
                        }
                    )
                }
                else -> Unit
            }
        }
    }
}

/**
 * 0.4.52：老师追问/重讲时「继续写在黑板上」的区域。
 * 学生的问题以浅色小签显示，AI 的回答直接按板书（Markdown + LaTeX）继续写在下方，
 * 等待期间显示「老师正在黑板上继续写…」，出错也在黑板末尾提示。
 */
@Composable
private fun LectureTutorBoardSection(
    turns: List<LectureTutorTurn>,
    busy: Boolean,
    error: String?,
    p: GlassPalette,
    modifier: Modifier = Modifier
) {
    if (turns.isEmpty() && !busy && error.isNullOrBlank()) return
    val visible = turns.takeLast(6)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "✎ 老师继续写",
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = p.accent
            )
            Spacer(Modifier.weight(1f))
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = p.accent)
            }
        }
        visible.forEach { turn ->
            if (turn.role == "user") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(
                        (if (turn.label.isNotBlank()) "我（${turn.label}）：" else "我：") + turn.text,
                        fontSize = 11.5.sp,
                        lineHeight = 18.sp,
                        color = p.muted,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp))
                            .background(p.chipFill)
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            } else {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(p.codeFill)
                        .border(1.2.dp, p.accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(p.accent))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            turn.label.ifBlank { "板书补充" },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.accent
                        )
                    }
                    if (turn.board.isNotBlank()) {
                        LatexMathText(
                            text = turn.board,
                            dark = p.isDark,
                            fontSize = 13.5.sp,
                            lineHeight = 22.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (turn.text.isNotBlank() && turn.text.trim() != turn.board.trim()) {
                        Text(
                            MathPretty.pretty(turn.text),
                            fontSize = 12.5.sp,
                            lineHeight = 20.sp,
                            color = p.text.copy(alpha = 0.92f)
                        )
                    }
                }
            }
        }
        if (busy && (turns.isEmpty() || turns.lastOrNull()?.role != "ai")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = p.accent)
                Spacer(Modifier.width(8.dp))
                Text("老师正在黑板上继续写…", fontSize = 12.sp, color = p.muted)
            }
        }
        if (!error.isNullOrBlank()) {
            Text("答疑失败：$error", fontSize = 11.5.sp, lineHeight = 18.sp, color = p.accent)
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
