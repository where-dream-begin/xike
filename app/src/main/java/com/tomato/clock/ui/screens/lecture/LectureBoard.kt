package com.tomato.clock.ui.screens.lecture

import android.os.SystemClock

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tomato.clock.domain.lecture.LatexHtml
import com.tomato.clock.domain.lecture.LectureBoardLayout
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
internal data class BoardLine(
    val step: Int,
    val lineInStep: Int,
    val lineCount: Int,
    val text: String,
    /** 0.4.69：这句对应的短板书（模型 cue.board），上黑板；say 长文字稿只进字幕与全屏文字稿 */
    val board: String = "",
    val marks: List<LectureMark> = emptyList()
)

internal fun buildBoardLines(lesson: LectureLesson): List<BoardLine> =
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
                board = cue.board,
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
    /** 0.4.69：备课阶段生成的随堂小测（关键知识点讲完后按顺序推送 1 道） */
    quickChecks: List<com.tomato.clock.domain.lecture.LectureQuickCheck> = emptyList(),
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

    // 0.4.64：播放进度改用 rememberSaveable——旋转/返回再进不再从头播放
    var cursor by rememberSaveable(lesson.createdAt) { mutableIntStateOf(0) }
    var typed by rememberSaveable(lesson.createdAt) { mutableIntStateOf(0) }
    var playing by rememberSaveable(lesson.createdAt) { mutableStateOf(lines.isNotEmpty()) }
    // 0.4.65：区分「0 步时被动没播」与「用户主动暂停」——分镜到达后只有前者自动开播
    var userPaused by remember(lesson.createdAt) { mutableStateOf(false) }
    var speed by rememberSaveable(lesson.createdAt) { mutableFloatStateOf(1f) }
    var moreMenuOpen by remember(lesson.createdAt) { mutableStateOf(false) }
    // 0.4.44：先显示「先想一想」，等首句语音开始合成（或语音不可用时回退）后才展开板书
    var boardReady by rememberSaveable(lesson.createdAt) { mutableStateOf(false) }
    // 已经发起过朗读的 cursor，避免首句被重复 speak 打断
    var spokenCursor by rememberSaveable(lesson.createdAt) { mutableIntStateOf(-1) }
    var replayTick by remember(lesson.createdAt) { mutableIntStateOf(0) }
    // 0.4.61：讲完已生成内容时是否正等待后续分镜；新分镜到达后自动接着讲
    var waitingMore by rememberSaveable(lesson.createdAt) { mutableStateOf(false) }
    var resumeKey by remember(lesson.createdAt) { mutableIntStateOf(0) }
    // 0.4.69：互动弹窗恢复播放时，句间停顿/动画滑回已经做过，跳过一次避免重演
    var skipInterlude by remember(lesson.createdAt) { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf<Boolean?>(null) }
    var speechUnavailable by remember { mutableStateOf(false) }
    // 0.4.64：当前句正在云端合成语音（缓存未命中/弱网时给用户反馈，不再像死机）
    var voiceLoading by remember(lesson.createdAt) { mutableStateOf(false) }
    // 0.4.69：全屏文字稿——点字幕弹出，打开时暂停讲题、关闭自动恢复
    var transcriptOpen by remember(lesson.createdAt) { mutableStateOf(false) }
    var pausedByTranscript by remember(lesson.createdAt) { mutableStateOf(false) }
    // 0.4.69：随堂互动——关键知识点讲完自动问「跟上了吗」，答「跟上了」后推 1 道随堂练习
    var askStepIdx by remember(lesson.createdAt) { mutableStateOf<Int?>(null) }
    var quizIdx by remember(lesson.createdAt) { mutableStateOf<Int?>(null) }
    var quizSelection by remember(lesson.createdAt) { mutableIntStateOf(-1) }
    var askedSteps by remember(lesson.createdAt) { mutableStateOf(setOf<Int>()) }
    var quizUsed by remember(lesson.createdAt) { mutableIntStateOf(0) }
    val interactionOpen = askStepIdx != null || quizIdx != null
    val narrator = remember { LectureNarrator(context) }
    DisposableEffect(Unit) {
        narrator.onSystemReady = { ok -> ttsReady = ok }
        // 系统引擎可能在本组合挂载前就初始化完成，补读一次结果避免一直停在「想一想」
        narrator.systemLastReady()?.let { ttsReady = it }
        onDispose { narrator.release() }
    }

    val scroll = rememberScrollState()
    // 0.4.64：用户手动拖动回看时暂停自动跟随 5 秒，不再被强行拽回当前行；
    // 松手后一旦进入新行（下一分镜）会自然恢复跟随
    var userScrollPauseUntil by remember(lesson.createdAt) { mutableLongStateOf(0L) }
    LaunchedEffect(scroll.interactionSource, lesson.createdAt) {
        scroll.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                userScrollPauseUntil = SystemClock.elapsedRealtime() + 5_000L
            }
        }
    }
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

    // 0.4.69：打开全屏文字稿——参照豆包爱学：弹出时自动暂停讲题，关闭后自动恢复播放
    val openTranscript = {
        pausedByTranscript = playing
        if (playing) {
            narrator.stop()
            playing = false
            userPaused = false
        }
        transcriptOpen = true
        Unit
    }
    val closeTranscript = {
        transcriptOpen = false
        if (pausedByTranscript && !finished && cursor <= lines.lastIndex) {
            // 恢复播放：本句只写了一半就回到句首重新朗读，写完则直接续播
            val lineText = lines.getOrNull(cursor)?.text.orEmpty()
            if (typed < lineText.length) {
                typed = 0
                spokenCursor = -1
            } else {
                spokenCursor = cursor
            }
            playing = true
        }
        pausedByTranscript = false
        Unit
    }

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
        voiceLoading = true
        val cloudClip = narrator.clip(line.text)
        voiceLoading = false
        if (cloudClip != null && narrator.playClip(cloudClip) { }) {
            speechUnavailable = false
            spokenCursor = 0
            boardReady = true
            return@LaunchedEffect
        }
        // 2) 云端失败：回退系统 TTS（0.4.65：冷启动初始化常见超过 1.5 秒，放宽到 4 秒再判定不可用）
        var waited = 0L
        while (ttsReady == null && waited < 4000L) {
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
            // 0.4.69：发声前先停掉残留的云端播放器与系统队列——这是「云端与本地 TTS 同时出声」
            // 冲突的根因之一（上一句走了系统回退、这一句换了云端片段，两路音频叠着放）
            narrator.stop()
            voiceLoading = true
            val clip = narrator.clip(line.text)
            voiceLoading = false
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
        if (skipInterlude) {
            skipInterlude = false
        } else if (lastOfStep && stepHasVisual) {
            delay((1100f / speed).toLong().coerceAtLeast(400L))
            val back = stepTops[line.step] ?: -1
            if (back >= 0) runCatching { scroll.animateScrollTo(adjustedScrollTarget(back)) }
            delay((700f / speed).toLong().coerceAtLeast(260L))
        } else {
            delay(((if (lastOfStep) 1200f else 420f) / speed).toLong().coerceAtLeast(150L))
        }
        // 0.4.69：关键知识点（keyPoint 非空）讲完 → 自动暂停问「跟上了吗」；答「跟上了」后再推随堂练习。
        // 每节课最多问 2 次、推 2 道练习，避免打断整体节奏。
        if (lastOfStep && askStepIdx == null && quizIdx == null && !transcriptOpen &&
            steps.getOrNull(line.step)?.keyPoint?.isNotBlank() == true &&
            line.step !in askedSteps && askedSteps.size < 2
        ) {
            askedSteps = askedSteps + line.step
            askStepIdx = line.step
            return@LaunchedEffect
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
        // 0.4.65：进入授课页时还没有分镜（后台仍在写），第一批分镜到达后自动开始播放
        if (lines.isNotEmpty() && !playing && !userPaused && cursor == 0 && typed == 0) {
            playing = true
        }
        // 0.4.69：全屏文字稿 / 随堂互动弹窗打开时不自动续播，等弹窗关闭后由关闭逻辑恢复
        if (waitingMore && cursor < lines.size && !finished &&
            !transcriptOpen && askStepIdx == null && quizIdx == null
        ) {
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
        // 0.4.65：用户正在页面中部阅读（刚拖动过 5 秒内）时不抢滚动
        if (SystemClock.elapsedRealtime() < userScrollPauseUntil) return@LaunchedEffect
        if (tutorTurns.isEmpty() && !tutorBusy && tutorError.isNullOrBlank()) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val target = if (followUpTop >= 0) adjustedScrollTarget(followUpTop) else scroll.maxValue
        runCatching { scroll.animateScrollTo(target) }
    }

    // 0.4.44：文字稿讲到哪，页面就跟到哪（吸顶原题不遮挡当前板书）
    LaunchedEffect(cursor, boardReady, finished, hasVisual, animTop, problemTop, viewportHeight, replayTick) {
        if (!boardReady || finished) return@LaunchedEffect
        // 0.4.64：用户刚拖动回看过（5 秒内）不自动跟随，等下一次推进再自然接上
        if (SystemClock.elapsedRealtime() < userScrollPauseUntil) return@LaunchedEffect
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
                            p = p,
                            katexLines = index == currentStep,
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

            // 中间：字幕（与按钮同色系玻璃胶囊，轻背景 + 细描边，不抢主视野）；0.4.69 可点开全屏文字稿
            if (subtitle.isNotBlank()) {
                Row(
                    Modifier.weight(1f)
                        .padding(horizontal = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.chipFill)
                        .border(1.dp, p.chipBorder, RoundedCornerShape(14.dp))
                        .clickable(onClick = openTranscript)
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(4.dp).clip(CircleShape)
                            .background(if (playing) p.accent else p.muted)
                    )
                    Spacer(Modifier.width(6.dp))
                    // 0.4.70：悬浮字幕流式展示当前正在播报的完整单句——已播部分逐字流出（带光标），
                    // 未播部分淡显保留整句上下文，随语音进度实时推进；不再用 maxLines=2 把长句截断
                    Text(
                        buildAnnotatedString {
                            val shown = typed.coerceIn(0, subtitle.length)
                            withStyle(SpanStyle(color = p.text)) { append(subtitle.take(shown)) }
                            if (playing && shown < subtitle.length) {
                                withStyle(SpanStyle(color = p.accent)) { append("▏") }
                            }
                            withStyle(SpanStyle(color = p.muted.copy(alpha = if (playing) 0.42f else 0.78f))) {
                                append(subtitle.drop(shown))
                            }
                        },
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 4,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "全文",
                        fontSize = 9.sp,
                        color = p.muted,
                        maxLines = 1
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
                        // 0.4.69：重看一节课，随堂互动从头来
                        askedSteps = emptySet()
                        quizUsed = 0
                        quizIdx = null
                        askStepIdx = null
                        quizSelection = -1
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
                        // 0.4.65：「正在思考下一步…」等待卡时没有内容可播，避免假启动（图标变暂停却无反应）
                        if (cursor > lines.lastIndex && !finished) {
                            if (!waitingMore && !interrupted) waitingMore = true
                            return@clickable
                        }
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
                                // 0.4.69：暂停只停声音，保留 spokenCursor——之前置成 -1 会让恢复时
                                // 主循环把本句整句重读一遍（重复朗读 bug 的根因）
                                narrator.stop()
                                userPaused = true
                            } else {
                                userPaused = false
                                // 0.4.65：本句只写了一半才回到句首重新朗读，保证音画同步；
                                // 已完整写出时明确保持 spokenCursor=cursor，绝不重讲
                                val lineText = lines.getOrNull(cursor)?.text.orEmpty()
                                if (typed < lineText.length) {
                                    typed = 0
                                    spokenCursor = -1
                                } else {
                                    spokenCursor = cursor
                                }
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
        if (voiceLoading && !speechUnavailable) {
            Text(
                "语音合成中…",
                fontSize = 10.sp, color = p.muted,
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = 90.dp)
            )
        }
    }

    // 0.4.69：全屏文字稿（点字幕弹出；打开时已暂停，关闭自动恢复播放）
    if (transcriptOpen) {
        LectureTranscriptDialog(
            steps = steps,
            lines = lines,
            cursor = cursor,
            boardReady = boardReady,
            revealed = revealed,
            onDismiss = closeTranscript
        )
    }

    // 0.4.69：随堂互动弹窗——「跟上了吗？」+ 随堂练习
    if (interactionOpen) {
        LectureCheckpointDialog(
            step = steps.getOrNull(askStepIdx ?: 0),
            askMode = quizIdx == null,
            quiz = quickChecks.getOrNull(quizIdx ?: -1),
            quizSelection = quizSelection,
            p = p,
            onFollowUp = {
                // 没跟上，重讲这一步
                val sIdx = askStepIdx ?: return@LectureCheckpointDialog
                askStepIdx = null
                narrator.stop()
                cursor = stepStart[sIdx] ?: 0
                typed = 0
                spokenCursor = -1
                userPaused = false
                playing = true
            },
            onFollowed = {
                // 跟上了：若还有没用过的随堂练习就推 1 道（保留 askStepIdx 用于弹窗标题），否则直接继续讲
                val next = if (quizUsed < 2) quickChecks.getOrNull(quizUsed) else null
                if (next != null && next.question.isNotBlank() && next.options.size >= 2) {
                    quizIdx = quizUsed
                    quizSelection = -1
                } else {
                    askStepIdx = null
                    skipInterlude = true
                    resumeKey += 1
                }
            },
            onSelectQuiz = { quizSelection = it },
            onContinue = {
                quizIdx = null
                quizUsed += 1
                quizSelection = -1
                askStepIdx = null
                skipInterlude = true
                resumeKey += 1
            },
            onDismiss = {
                // 点弹窗外部 = 跟上了但跳过练习，直接继续讲
                askStepIdx = null
                quizIdx = null
                quizSelection = -1
                skipInterlude = true
                resumeKey += 1
            }
        )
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
            // 0.4.64：题干中的超宽公式可左右滑动（文本仍按容器宽折行）
            allowHorizontalScroll = true,
            wrapText = true,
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
    p: GlassPalette,
    /** 0.4.73：只有正在讲的这一屏板书行才走 KaTeX（每个 KaTeX 块都是一个 WebView，全课都走会拖垮内存） */
    katexLines: Boolean = false,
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
        // 0.4.70：公式全部收进公式框、框内只放纯公式；非公式的解题过程文字（含表格）在公式框外渲染；
        // 标签移到框外、框默认最小高度调高，避免公式内容被裁切遮挡
        val (formulas, prose) = remember(step.formula, step.board) {
            LectureBoardLayout.split(step.formula, step.board)
        }
        if (formulas.isNotEmpty()) {
            val formulaMarks = allStepMarks.filter { it.target == "formula" && it.text.isNotBlank() }
            var formulaOverflow by remember(formulas) { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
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
            Box(
                // 0.4.73：最小高度 72 → 96dp，底部留 14dp——大积分/大根号这类高公式不再从下缘被裁
                Modifier.fillMaxWidth().heightIn(min = 96.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.codeFill)
                    .border(1.5.dp, PencilPenSoft.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                    .padding(start = 11.dp, end = 11.dp, top = 10.dp, bottom = 14.dp)
            ) {
                // 0.4.70：公式框只承载纯公式（块级 KaTeX 渲染），超宽可左右滑动
                LatexMathText(
                    text = LectureBoardLayout.formulasMarkdown(formulas),
                    dark = p.isDark,
                    fontSize = 16.sp,
                    lineHeight = 26.sp,
                    modifier = Modifier.fillMaxWidth(),
                    marks = formulaMarks,
                    activeMarkCount = formulaMarks.size,
                    allowHorizontalScroll = true,
                    onHorizontalOverflow = { formulaOverflow = it }
                )
            }
        }
        if (prose.isNotBlank()) {
            val boardMarks = allStepMarks.filter {
                it.target == "board" && it.text.isNotBlank() && findMarkRange(prose, it) != null
            }
            // 0.4.70：非公式的解题过程（含表格、列表、文字说明）直接在公式框外部渲染
            LatexMathText(
                text = prose,
                dark = p.isDark,
                fontSize = 13.sp,
                lineHeight = 21.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                marks = boardMarks,
                activeMarkCount = boardMarks.size,
                allowHorizontalScroll = true,
                wrapText = true
            )
        }
        // 0.4.69：板书行只写短板书（cue.board）——say 长文字稿不再上黑板，只进字幕与全屏文字稿；
        // 批注（target=line）随全屏文字稿呈现，板书行内只画能与短板书文字对应的批注。
        // 没给短板书的句子不上黑板（板书区只留核心步骤、公式与重点批注）。
        lines.forEachIndexed { i, line ->
            val global = globalStart + i
            if (line.board.isBlank()) return@forEachIndexed
            val isCurrent = global == cursor
            val lineModifier = Modifier.onGloballyPositioned {
                onLineTop(global, it.positionInParent().y.toInt())
            }
            // 0.4.70：文字稿说「列个小表格」时，cue.board 是一张 Markdown 表格——板书同步渲染成真实表格
            val table = remember(line.board) { parseBoardTable(line.board) }
            val lineMarks = line.marks.filter { m ->
                m.text.isNotBlank() && findMarkRange(line.board, m) != null
            }
            // 0.4.73：板书行里带 LaTeX（\frac、\sqrt、$…$ 等）时改走 KaTeX 渲染，
            // 不再用纯文本 PencilText 把反斜杠命令原样露出来；非当前步为了省 WebView 用 MathPretty 转成可读文本
            val hasTex = remember(line.board, katexLines) { katexLines && boardHasTex(line.board) }
            when {
                global < cursor -> if (table != null) {
                    LectureBoardTable(rows = table, current = false, p = p, modifier = lineModifier)
                } else if (hasTex) {
                    LatexMathText(
                        text = line.board,
                        dark = p.isDark,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        modifier = lineModifier.fillMaxWidth(),
                        marks = lineMarks,
                        activeMarkCount = lineMarks.size,
                        allowHorizontalScroll = true,
                        wrapText = true,
                        inkColor = hexColor(p.text.copy(alpha = 0.9f))
                    )
                } else {
                    PencilText(
                        text = MathPretty.pretty(line.board),
                        marks = lineMarks,
                        color = p.text.copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        modifier = lineModifier,
                        // 已讲完的行直接显示完整批注，不重播「边讲边画」
                        animateMarks = false
                    )
                }
                isCurrent -> if (table != null) {
                    LectureBoardTable(rows = table, current = true, p = p, modifier = lineModifier)
                } else if (hasTex) {
                    LatexMathText(
                        text = line.board,
                        dark = p.isDark,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        modifier = lineModifier.fillMaxWidth(),
                        marks = lineMarks,
                        activeMarkCount = 0,
                        allowHorizontalScroll = true,
                        wrapText = true,
                        inkColor = hexColor(p.accent)
                    )
                } else {
                    PencilText(
                        text = MathPretty.pretty(line.board),
                        marks = lineMarks,
                        color = p.accent,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = lineModifier
                    )
                }
                else -> Unit
            }
        }
    }
}

/** 0.4.73：板书行是否含需要 KaTeX 渲染的内容（LaTeX 命令 / 显式公式定界符）。 */
internal fun boardHasTex(text: String): Boolean {
    if (text.isBlank()) return false
    if (text.contains('\\') || text.contains('$')) return true
    return LatexHtml.containsMath(text)
}

/** 0.4.73：Compose Color → #RRGGBB（KaTeX 墨色覆盖用）。 */
internal fun hexColor(c: Color): String =
    "#" + Integer.toHexString((c.value shr 32).toInt() and 0xFFFFFF).padStart(6, '0')

/**
 * 0.4.70：解析 cue.board 里的 Markdown 表格（| 列 | 列 | + | --- | --- | 分隔行 + 数据行）。
 * 不是表格返回 null，调用方按普通文本渲染。
 */
internal fun parseBoardTable(text: String): List<List<String>>? {
    val lines = text.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.size < 2) return null
    if (!lines.all { it.startsWith("|") }) return null
    if (!LatexHtml.isTableSeparator(lines[1])) return null
    val header = LatexHtml.splitTableRow(lines[0])
    if (header.isEmpty()) return null
    val rows = lines.drop(2).filter { it.startsWith("|") }.map { LatexHtml.splitTableRow(it) }
    return listOf(header) + rows
}

/** 0.4.70：板书里的轻量表格（与文字稿内容严格对应） */
@Composable
private fun LectureBoardTable(
    rows: List<List<String>>,
    current: Boolean,
    p: GlassPalette,
    modifier: Modifier = Modifier
) {
    val cols = rows.maxOf { it.size }.coerceAtLeast(1)
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .border(1.dp, if (current) p.accent.copy(alpha = 0.7f) else PencilPenSoft.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
    ) {
        rows.forEachIndexed { r, row ->
            Row(Modifier.fillMaxWidth().background(
                if (r == 0) p.accent.copy(alpha = if (current) 0.16f else 0.09f)
                else p.text.copy(alpha = if (r % 2 == 0) 0.035f else 0.0f)
            )) {
                for (c in 0 until cols) {
                    val cell = MathPretty.pretty(row.getOrElse(c) { "" })
                    Text(
                        text = cell,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        fontWeight = if (r == 0) FontWeight.Bold else FontWeight.Normal,
                        color = if (current && r >= 0) p.text else p.text.copy(alpha = 0.86f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f).padding(horizontal = 5.dp, vertical = 5.dp)
                    )
                }
            }
            if (r < rows.lastIndex) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(PencilPenSoft.copy(alpha = 0.45f)))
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
                            modifier = Modifier.fillMaxWidth(),
                            // 0.4.64：追问板书里的超宽公式可左右滑动（文本仍按容器宽折行）
                            allowHorizontalScroll = true,
                            wrapText = true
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

/**
 * 0.4.69：全屏文字稿。点底部字幕胶囊弹出：按步骤列出每句朗读稿（与板书、批注一一对应），
 * 当前进度行高亮、短板书以小字同步展示、target=line 的批注在对应句上呈现。
 * 打开时讲题已暂停，关闭由调用方恢复播放。
 */
@Composable
private fun LectureTranscriptDialog(
    steps: List<LectureStep>,
    lines: List<BoardLine>,
    cursor: Int,
    boardReady: Boolean,
    revealed: Int,
    onDismiss: () -> Unit
) {
    val p = rememberGlassPalette()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 44.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(p.strongBottom.copy(alpha = 0.99f))
                .border(1.dp, p.chipBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "✎ 全屏文字稿",
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = p.text
                )
                Text("  点字幕随时打开 · 关闭后自动接着讲", fontSize = 10.sp, color = p.muted)
                Spacer(Modifier.weight(1f))
                GlassPillButton(text = "关闭", onClick = onDismiss)
            }
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                steps.take(revealed.coerceAtMost(steps.size)).forEachIndexed { index, step ->
                    val stepLines = lines.filter { it.step == index }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(18.dp).clip(CircleShape).background(p.accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${index + 1}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = p.onAccent
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                MathPretty.pretty(step.title.ifBlank { "第 ${index + 1} 步" }),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = p.text
                            )
                        }
                        stepLines.forEach { line ->
                            val global = lines.indexOf(line)
                            val spoken = boardReady && global <= cursor
                            val isCurrent = boardReady && global == cursor
                            val lineMarks = line.marks.filter { it.target == "line" || it.target.isBlank() }
                            Column(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isCurrent) p.accent.copy(alpha = 0.10f) else Color.Transparent)
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                PencilText(
                                    text = MathPretty.pretty(line.text),
                                    marks = lineMarks,
                                    color = when {
                                        !spoken -> p.muted.copy(alpha = 0.55f)
                                        isCurrent -> p.accent
                                        else -> p.text.copy(alpha = 0.9f)
                                    },
                                    fontSize = 12.sp,
                                    lineHeight = 19.sp,
                                    animateMarks = false
                                )
                                if (line.board.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "板书 · " + MathPretty.pretty(line.board),
                                        fontSize = 10.5.sp,
                                        lineHeight = 16.sp,
                                        color = p.muted
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 0.4.69：随堂互动弹窗。askMode=true 时问「跟上了吗？」（跟上了 → 可能推随堂练习；没跟上 → 重讲本步）；
 * askMode=false 展示 1 道随堂练习，作答后立即给对错与一句话解析，然后继续讲解。
 */
@Composable
private fun LectureCheckpointDialog(
    step: LectureStep?,
    askMode: Boolean,
    quiz: com.tomato.clock.domain.lecture.LectureQuickCheck?,
    quizSelection: Int,
    p: GlassPalette,
    onFollowUp: () -> Unit,
    onFollowed: () -> Unit,
    onSelectQuiz: (Int) -> Unit,
    onContinue: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(p.strongBottom.copy(alpha = 0.99f))
                .border(1.dp, p.chipBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(p.accent))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (askMode) "老师想确认一下" else "随堂练习",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.accent
                )
                Spacer(Modifier.weight(1f))
                GlassPillButton(text = if (askMode) "跳过" else "先不做了", onClick = onDismiss)
            }
            if (askMode) {
                Text(
                    "「${step?.title ?: "这一步"}」讲完了——${
                        step?.keyPoint?.takeIf { it.isNotBlank() }?.let { "关键点是：$it。" } ?: ""
                    }这部分思路跟上了吗？",
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    color = p.text
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassPrimaryButton(
                        text = "跟上了",
                        onClick = onFollowed,
                        modifier = Modifier.weight(1f).height(46.dp)
                    )
                    GlassPillButton(
                        text = "没跟上，再讲一遍",
                        onClick = onFollowUp,
                        modifier = Modifier.weight(1f).height(46.dp)
                    )
                }
            } else if (quiz != null) {
                Text(
                    MathPretty.pretty(quiz.question),
                    fontSize = 13.5.sp,
                    lineHeight = 21.sp,
                    color = p.text
                )
                quiz.options.forEachIndexed { i, option ->
                    val selected = quizSelection == i
                    val revealedAnswer = quizSelection >= 0
                    val isCorrect = i == quiz.answerIndex
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when {
                                    revealedAnswer && isCorrect -> SummaryFill
                                    revealedAnswer && selected && !isCorrect -> Color(0x22C25B4A)
                                    selected -> p.accent.copy(alpha = 0.12f)
                                    else -> p.chipFill
                                }
                            )
                            .border(
                                1.dp,
                                when {
                                    revealedAnswer && isCorrect -> SummaryBorder
                                    revealedAnswer && selected && !isCorrect -> Color(0x66C25B4A)
                                    selected -> p.accent.copy(alpha = 0.5f)
                                    else -> p.chipBorder
                                },
                                RoundedCornerShape(10.dp)
                            )
                            .clickable(enabled = quizSelection < 0) { onSelectQuiz(i) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "ABCD".getOrNull(i)?.toString() ?: "${i + 1}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.accent
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            MathPretty.pretty(option),
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = p.text
                        )
                    }
                }
                if (quizSelection >= 0) {
                    Text(
                        buildString {
                            append(
                                if (quizSelection == quiz.answerIndex) {
                                    "答对了！"
                                } else {
                                    "再想想：正确答案是 ${"ABCD".getOrNull(quiz.answerIndex) ?: quiz.answerIndex + 1}。"
                                }
                            )
                            if (quiz.explanation.isNotBlank()) append(" " + MathPretty.pretty(quiz.explanation))
                        },
                        fontSize = 11.5.sp,
                        lineHeight = 18.sp,
                        color = p.muted
                    )
                    GlassPrimaryButton(
                        text = "继续讲解",
                        onClick = onContinue,
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    )
                } else {
                    Text("选一个答案，老师看看你掌握得怎么样", fontSize = 10.5.sp, color = p.muted)
                }
            }
        }
    }
}
