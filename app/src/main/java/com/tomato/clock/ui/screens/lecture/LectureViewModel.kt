package com.tomato.clock.ui.screens.lecture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.ai.AiModelSelection
import com.tomato.clock.domain.lecture.FollowUpMode
import com.tomato.clock.domain.lecture.LectureActivity
import com.tomato.clock.domain.lecture.LectureQuickCheck
import com.tomato.clock.domain.lecture.LectureTutorTurn
import com.tomato.clock.domain.lecture.LectureVariant
import com.tomato.clock.domain.lecture.LectureInteractionRules
import com.tomato.clock.domain.lecture.LectureTeachBack
import com.tomato.clock.domain.lecture.LectureTeachBackRules
import com.tomato.clock.domain.lecture.LectureWarmupRules
import com.tomato.clock.domain.lecture.LectureVerifyStatus
import com.tomato.clock.domain.lecture.LectureCheckpoint
import com.tomato.clock.domain.lecture.LectureCheckpointStore
import com.tomato.clock.domain.lecture.LectureDemo
import com.tomato.clock.domain.lecture.LectureEvent
import com.tomato.clock.domain.lecture.LectureFallback
import com.tomato.clock.domain.lecture.LectureInput
import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.lecture.LectureOutlineItem
import com.tomato.clock.domain.lecture.LecturePipeline
import com.tomato.clock.domain.lecture.LectureProblem
import com.tomato.clock.domain.lecture.LectureReadOutcome
import com.tomato.clock.domain.lecture.LectureResult
import com.tomato.clock.domain.lecture.LectureScenesDemo
import com.tomato.clock.domain.lecture.LectureSource
import com.tomato.clock.domain.lecture.LectureStage
import com.tomato.clock.domain.lecture.LectureStageStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 讲题页阶段：输入 → 自动流程运行中 → 教案就绪（可授课）/ 失败可重试。
 * 0.4.25：有图片时先进入 [CONFIRM] 让用户核对题干，确认后再跑规范题/检索/备课。
 */
enum class LecturePhase { INPUT, RUNNING, CONFIRM, READY, ERROR }

/** 0.4.38：课后「换我来讲」角色互换状态。 */
data class LectureTeachBackState(
    val open: Boolean = false,
    val startLine: String = "",
    val expectedSteps: List<String> = emptyList(),
    val acceptedSteps: List<String> = emptyList(),
    val prompt: String = "",
    val busy: Boolean = false,
    val feedback: String? = null,
    /** 最近一次提交的学生回答，配合 lastOk 保留错答供原地订正 */
    val lastAttempt: String = "",
    val lastOk: Boolean? = null,
    val error: String? = null,
    val complete: Boolean = false,
    val workParagraphs: List<String> = emptyList(),
    val workBusy: Boolean = false,
    val workError: String? = null,
    val editingParagraph: Int? = null
)

data class LectureUiState(
    val phase: LecturePhase = LecturePhase.INPUT,
    val stages: Map<LectureStage, LectureStageStatus> = emptyMap(),
    val stageNotes: Map<LectureStage, String> = emptyMap(),
    val activeStage: LectureStage? = null,
    val originalText: String = "",
    val ocrText: String = "",
    val problem: LectureProblem? = null,
    val sources: List<LectureSource> = emptyList(),
    val retrievalNote: String = "",
    val outline: List<LectureOutlineItem> = emptyList(),
    val lesson: LectureLesson? = null,
    val errorMessage: String? = null,
    val errorStage: LectureStage? = null,
    val lastText: String = "",
    val lastImage: String? = null,
    val lastSubject: String = "",
    /** 0.4.4：同一对话的上下文快照，重试时继续沿用 */
    val lastConversationContext: String = "",
    /** 0.4.2 实时进度：当前在做什么（缩略一句话）+ 补充说明，由流水线 [LectureEvent.Progress] 推送 */
    val liveHeadline: String = "",
    val liveDetail: String = "",
    /** 已用时长（毫秒），由 ViewModel 计时器每 250ms 刷新，保证一直有东西在动 */
    val liveElapsedMs: Long = 0L,
    /** 最近几条进展（最多 5 条），像终端日志一样让用户看到流程在推进 */
    val liveLog: List<String> = emptyList(),
    /** 0.4.17：真实流程时间线（每个真实动作一条，带相对耗时与成败），运行页逐条展示 */
    val activities: List<LectureActivity> = emptyList(),
    /** 0.4.17：各阶段真实耗时（毫秒），阶段结束后填充 */
    val stageDurationsMs: Map<LectureStage, Long> = emptyMap(),
    /** 0.4.56：SSE 流式输出预览（AI 还在生成时边写边显示题干/骨架/大纲） */
    val streamStage: LectureStage? = null,
    val streamTitle: String = "",
    val streamBody: String = "",
    val streamLines: List<String> = emptyList(),
    val streamChars: Int = 0,
    /** 0.4.9：分段分镜是否已全部写完；false 时即使已可播放，后台仍在续写 */
    val generationComplete: Boolean = false,
    val generatedSteps: Int = 0,
    val plannedSteps: Int = 0,
    /** 边讲边写时续写失败：已得到的步骤仍可播放，点「继续续写」从断点重试 */
    val continuationError: String? = null,
    /** 失败重试会从哪一步接着做（供失败页/续写提示展示） */
    val resumeLabel: String = "",
    /** 0.4.25：题干确认页——识别出的题面（可编辑）、模型自标的不确定位置、最终读题引擎 */
    val confirmText: String = "",
    val confirmUnsure: List<String> = emptyList(),
    val readEngine: String = "",
    /** 0.4.33：互动讲题——随堂小测、变式题、追问/没听懂多轮对话状态 */
    val quickChecks: List<LectureQuickCheck> = emptyList(),
    val variant: LectureVariant? = null,
    val quizAnswers: Map<Int, Int> = emptyMap(),
    val tutorTurns: List<LectureTutorTurn> = emptyList(),
    val tutorBusy: Boolean = false,
    val tutorError: String? = null,
    val confusedSteps: Set<Int> = emptySet(),
    val variantBusy: Boolean = false,
    val variantError: String? = null,
    val variantRevealed: Boolean = false,
    /** 0.4.38：「先想一想」作答记录（选项下标 / 写下想法），答错也保留在板书上 */
    val warmupAnswers: Map<Int, Int> = emptyMap(),
    val warmupNotes: Map<Int, String> = emptyMap(),
    /** 0.4.38：课后「换我来讲」角色互换 */
    val teachBack: LectureTeachBackState = LectureTeachBackState(),
    /** 0.4.34：独立复算校验结果 */
    val verifyStatus: LectureVerifyStatus? = null,
    val verifyNote: String = "",
    val verifySecondAnswer: String = ""
)

/**
 * 0.3.0 AI 讲题页状态机。持有 [LecturePipeline]；图片 OCR / 规范题 / 联网检索 / 备课都在 pipeline 内，
 * 这里只负责把 LectureEvent 累积成 UI 状态、取消旧任务、加载离线示例课。
 */
class LectureViewModel(
    private val pipeline: LecturePipeline,
    private val now: () -> Long = { System.currentTimeMillis() },
    /** 打开讲题时原对话实际手选的模型快照；null = auto */
    private val inheritedSelection: () -> AiModelSelection? = { null },
    /** 0.4.66：断点落盘——进程被杀后恢复检查点，已完成阶段不重复计费；null 时不启用 */
    private val checkpointStore: LectureCheckpointStore? = null
) : ViewModel() {

    private val _state = MutableStateFlow(LectureUiState())
    val state: StateFlow<LectureUiState> = _state

    private var runJob: Job? = null
    private var readJob: Job? = null
    private var runToken: Long = 0L

    /** 同一次讲解的断点；重试复用，重新出题/换道题才换新。 */
    private var checkpoint: LectureCheckpoint = LectureCheckpoint()
    private var runModel: AiModelSelection? = null

    /** 0.4.66：当前检查点是否来自磁盘恢复（进程被杀前未讲完/未播完的课）——此后的 run 复用断点而不是新建 */
    private var checkpointRestored = false

    init {
        restoreCheckpoint()
    }

    /**
     * 0.4.66：进程被杀 / 页面回收后从磁盘恢复断点。
     * - 整课已生成完 → 直接恢复到授课页（可回看，不重新计费）；
     * - 只完成部分阶段 → 恢复输入题面，再次「开始讲题」时 pipeline 从断点继续（已完成的阶段不重跑）。
     */
    private fun restoreCheckpoint() {
        val saved = checkpointStore?.load() ?: return
        val cp = saved.checkpoint
        if (cp.lesson != null) {
            checkpoint = cp
            checkpointRestored = true
            val lesson = cp.lesson!!
            _state.value = LectureUiState(
                phase = LecturePhase.READY,
                lesson = lesson,
                problem = lesson.problem,
                originalText = lesson.originalText,
                sources = lesson.sources,
                retrievalNote = lesson.retrievalNote,
                outline = lesson.outline,
                activeStage = LectureStage.TEACH,
                stages = mapOf(LectureStage.TEACH to LectureStageStatus.RUNNING),
                generationComplete = true,
                generatedSteps = lesson.steps.size,
                plannedSteps = maxOf(lesson.outline.size, lesson.steps.size),
                resumeLabel = cp.resumeLabel
            )
        } else if (cp.readDone || cp.normalizeDone || cp.retrieveDone || cp.outlineDone) {
            checkpoint = cp
            checkpointRestored = true
            _state.value = LectureUiState(
                originalText = saved.originalText,
                lastText = saved.originalText,
                lastSubject = saved.subjectHint,
                lastImage = saved.imageBase64Jpeg
            )
        } else {
            checkpointStore?.clear()
        }
    }

    /** 0.4.66：把当前检查点快照异步落盘（阶段完成事件与讲题结束时调用）。 */
    private fun persistCheckpoint() {
        val store = checkpointStore ?: return
        val cp = checkpoint.copy()
        val s = _state.value
        val text = s.originalText.ifBlank { cp.raw }
        val subject = s.lastSubject
        val image = s.lastImage
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            store.save(cp, text, subject, image)
        }
    }

    /** 0.4.17：各阶段真实开始时间，用于计算阶段耗时 */
    private val stageStartedAt = mutableMapOf<LectureStage, Long>()

    /** 0.4.2：运行期的计时器，只负责让「已用 N 秒」一直往上走 */
    private var tickerJob: Job? = null

    private fun startTicker() {
        tickerJob?.cancel()
        val startedAt = now()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(250)
                _state.update { it.copy(liveElapsedMs = now() - startedAt) }
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    fun run(
        text: String,
        imageBase64Jpeg: String? = null,
        subjectHint: String = "",
        conversationContext: String = ""
    ) {
        val cleanText = text.trim()
        val image = imageBase64Jpeg?.takeIf { it.isNotBlank() }
        if (cleanText.isEmpty() && image == null) return
        // 0.4.65：重入守卫——已经在跑（读题/讲题）时忽略本次调用，
        // 防止快速双击并发两条流水线、重复调用模型（第二次只是取消第一次，请求已发出照常计费）
        if (_state.value.phase == LecturePhase.RUNNING) return
        // 新题：检查点和模型归属都重新开始；之后同一道题的失败重试/缺段续写沿用。
        // 0.4.66：若检查点来自磁盘恢复（进程被杀前的同一道题），复用断点继续，已完成阶段不重跑。
        if (!checkpointRestored) checkpoint = LectureCheckpoint()
        checkpointRestored = false
        // 0.4.64：同时取消可能在后台跑着的旧读题任务，防止其完成后把页面劫持到确认页/错误页（串题）。
        readJob?.cancel()
        runModel = runCatching { inheritedSelection() }.getOrNull()
        stageStartedAt.clear()
        _state.value = LectureUiState(
            phase = LecturePhase.RUNNING,
            originalText = cleanText,
            lastText = cleanText,
            lastImage = image,
            lastSubject = subjectHint.trim(),
            lastConversationContext = conversationContext.trim(),
            liveLog = listOf("开始讲题，准备读题"),
            activities = listOf(LectureActivity(0L, LectureStage.READ, "开始讲题，准备读题")),
            generationComplete = false
        )
        launchRun(cleanText, image, subjectHint.trim(), conversationContext.trim())
    }

    /**
     * 0.4.25：先只读题，识别完把题面交给用户核对/修改，再进入规范题。
     * 只在有图片时调用——纯文字输入用户已经自己写过，不需要多一步确认。
     */
    fun prepareRead(
        text: String,
        imageBase64Jpeg: String?,
        subjectHint: String = "",
        conversationContext: String = ""
    ) {
        val cleanText = text.trim()
        val image = imageBase64Jpeg?.takeIf { it.isNotBlank() } ?: return
        // 0.4.65：重入守卫，已在跑时忽略（防双击重复计费）
        if (_state.value.phase == LecturePhase.RUNNING) return
        readJob?.cancel()
        runJob?.cancel()
        // 0.4.66：磁盘恢复的断点只服务于「重新讲同一题」；读题确认页是新会话，始终新建检查点
        if (!checkpointRestored) checkpoint = LectureCheckpoint()
        checkpointRestored = false
        runModel = runCatching { inheritedSelection() }.getOrNull()
        stageStartedAt.clear()
        startTicker()
        _state.value = LectureUiState(
            phase = LecturePhase.RUNNING,
            originalText = cleanText,
            lastText = cleanText,
            lastImage = image,
            lastSubject = subjectHint.trim(),
            lastConversationContext = conversationContext.trim(),
            liveLog = listOf("开始读题，识别题图"),
            activities = listOf(LectureActivity(0L, LectureStage.READ, "开始读题，识别题图")),
            generationComplete = false
        )
        readJob = viewModelScope.launch {
            // 0.4.64：读题完成后若用户已重新出题/取消（runToken 变化），丢弃结果，
            // 不再写 CONFIRM/ERROR 也不再停新任务的计时器——旧读题不得劫持新状态。
            val token = runToken
            val outcome = pipeline.readQuestionOnly(
                LectureInput(
                    text = cleanText,
                    imageBase64Jpeg = image,
                    subjectHint = subjectHint.trim(),
                    inheritedModel = runModel
                )
            ) { event ->
                if (token == runToken) {
                    _state.update { applyEvent(it, event) }
                    // 0.4.66：读题完成的中间结果也落盘断点
                    if (event is LectureEvent.Read) persistCheckpoint()
                }
            }
            if (token != runToken) return@launch
            stopTicker()
            when (outcome) {
                is LectureReadOutcome.Success -> _state.update {
                    it.copy(
                        phase = LecturePhase.CONFIRM,
                        confirmText = outcome.raw,
                        confirmUnsure = outcome.unsure,
                        readEngine = outcome.engine,
                        originalText = outcome.raw,
                        ocrText = outcome.ocrText,
                        errorMessage = null,
                        errorStage = null
                    )
                }
                is LectureReadOutcome.Failure -> _state.update {
                    it.copy(
                        phase = LecturePhase.ERROR,
                        errorMessage = outcome.message,
                        errorStage = LectureStage.READ
                    )
                }
            }
        }
    }

    /** 用户确认（可编辑）题干后，从规范题继续；读题结果写入断点，重试时不再重复识别。 */
    fun confirmRead(editedText: String) {
        val text = editedText.trim()
        if (text.isEmpty()) return
        checkpoint.readDone = true
        checkpoint.raw = text
        checkpoint.ocrText = ""
        checkpoint.readNote = "已确认题干（用户核对）"
        persistCheckpoint()
        _state.update {
            it.copy(
                phase = LecturePhase.RUNNING,
                confirmText = text,
                originalText = text,
                liveLog = appendLog(it.liveLog, "题干已确认，开始规范题"),
                activities = it.activities + LectureActivity(
                    it.liveElapsedMs, LectureStage.READ, "题干已确认", done = true
                )
            )
        }
        launchRun(text, null, _state.value.lastSubject, _state.value.lastConversationContext)
    }

    /** 识别有误时回到输入页重新选图/改字。 */
    fun backToInput() {
        readJob?.cancel()
        runJob?.cancel()
        stopTicker()
        // 0.4.66：回到输入页意味着重新读题/换题，断点作废并清空落盘
        checkpoint = LectureCheckpoint()
        checkpointRestored = false
        checkpointStore?.clear()
        _state.value = LectureUiState()
    }

    private fun launchRun(cleanText: String, image: String?, subject: String, context: String) {
        val token = ++runToken
        runJob?.cancel()
        startTicker()
        runJob = viewModelScope.launch {
            try {
                val result = pipeline.run(
                    LectureInput(
                        text = cleanText, imageBase64Jpeg = image, subjectHint = subject,
                        conversationContext = context, inheritedModel = runModel, checkpoint = checkpoint
                    )
                ) { event ->
                    if (token == runToken) {
                        _state.update { applyEvent(it, event) }
                        // 0.4.66：各阶段完成时把检查点快照落盘，进程被杀后可从断点恢复
                        when (event) {
                            is LectureEvent.Read,
                            is LectureEvent.Normalized,
                            is LectureEvent.Verified,
                            is LectureEvent.Retrieved,
                            is LectureEvent.Prepared,
                            is LectureEvent.LessonDraft -> persistCheckpoint()
                            else -> Unit
                        }
                    }
                }
                stopTicker()
                if (token != runToken) return@launch
                when (result) {
                    is LectureResult.Success -> {
                        val lesson = result.lesson
                        _state.update {
                            it.copy(
                                phase = LecturePhase.READY,
                                lesson = lesson,
                                problem = lesson.problem,
                                originalText = lesson.originalText,
                                sources = lesson.sources,
                                retrievalNote = lesson.retrievalNote,
                                outline = lesson.outline,
                                quickChecks = lesson.quickChecks.ifEmpty { it.quickChecks },
                                variant = lesson.variant ?: it.variant,
                                errorMessage = null,
                                errorStage = null,
                                activeStage = LectureStage.TEACH,
                                stages = it.stages + (LectureStage.TEACH to LectureStageStatus.RUNNING),
                                generationComplete = true,
                                generatedSteps = lesson.steps.size,
                                plannedSteps = maxOf(lesson.outline.size, lesson.steps.size),
                                continuationError = null,
                                resumeLabel = checkpoint.resumeLabel
                            )
                        }
                        persistCheckpoint()
                    }
                    is LectureResult.Failure -> {
                        // 0.4.47：备课分镜多次修复/重试仍失败 → 降级为纯文本讲解（不分镜），不把用户卡在失败页
                        val snapshot = _state.value
                        val problem = snapshot.problem
                        val fallback = if (snapshot.lesson == null && result.stage == LectureStage.PREPARE && problem != null) {
                            LectureFallback.plainLesson(
                                problem,
                                snapshot.originalText.ifBlank { problem.normalizedText }
                            )
                        } else null
                        _state.update {
                            val hasPlayableDraft = it.lesson != null
                            if (fallback != null) {
                                it.copy(
                                    phase = LecturePhase.READY,
                                    lesson = fallback,
                                    problem = problem,
                                    originalText = fallback.originalText,
                                    sources = fallback.sources,
                                    retrievalNote = fallback.retrievalNote,
                                    outline = fallback.outline,
                                    quickChecks = emptyList(),
                                    variant = null,
                                    errorMessage = null,
                                    errorStage = null,
                                    activeStage = LectureStage.TEACH,
                                    stages = it.stages + (LectureStage.TEACH to LectureStageStatus.RUNNING),
                                    generationComplete = true,
                                    generatedSteps = fallback.steps.size,
                                    plannedSteps = fallback.outline.size,
                                    continuationError = null,
                                    liveLog = appendLog(it.liveLog, "分镜生成失败，已降级为纯文本讲解"),
                                    resumeLabel = checkpoint.resumeLabel
                                )
                            } else it.copy(
                                // 第一段已经能听：失败不再把用户踢出播放器，保留当前步骤等续写。
                                phase = if (hasPlayableDraft) LecturePhase.READY else LecturePhase.ERROR,
                                errorMessage = result.message,
                                errorStage = result.stage,
                                continuationError = result.message.takeIf { _ -> hasPlayableDraft },
                                activeStage = if (hasPlayableDraft) LectureStage.TEACH else null,
                                resumeLabel = checkpoint.resumeLabel
                            )
                        }
                        // 0.4.66：失败时也落盘断点（空断点会被 Store 清空），供下次从断点继续
                        persistCheckpoint()
                    }
                }
            } catch (e: CancellationException) {
                stopTicker()
                throw e
            } catch (e: Exception) {
                stopTicker()
                if (token == runToken) {
                    _state.update {
                        val hasPlayableDraft = it.lesson != null
                        it.copy(
                            phase = if (hasPlayableDraft) LecturePhase.READY else LecturePhase.ERROR,
                            errorMessage = "讲题失败：${e.message ?: "未知错误"}",
                            continuationError = if (hasPlayableDraft) "讲题失败：${e.message ?: "未知错误"}" else null,
                            activeStage = if (hasPlayableDraft) LectureStage.TEACH else null,
                            resumeLabel = checkpoint.resumeLabel
                        )
                    }
                }
            }
        }
    }

    /**
     * 0.4.70：从对话/其他模块带入一道新题（如 AI 调用 teach_problem）。
     * 磁盘恢复的旧课断点只服务于「重开同一题」，不能覆盖用户刚带来的新题：
     * 这里先丢弃恢复断点回到输入态，auto 时再立即开讲。
     */
    fun startNewQuestion(text: String, subjectHint: String, conversationContext: String, auto: Boolean) {
        if (checkpointRestored) {
            ++runToken
            stopTicker()
            runJob?.cancel()
            readJob?.cancel()
            checkpoint = LectureCheckpoint()
            checkpointRestored = false
            checkpointStore?.clear()
            runModel = null
            stageStartedAt.clear()
            _state.value = LectureUiState()
        }
        if (auto && text.isNotBlank() && _state.value.phase == LecturePhase.INPUT) {
            run(text, null, subjectHint, conversationContext)
        }
    }

    /** 从断点继续：已完成的读题/规范题/检索/分镜全部复用；边讲边写时不会重置播放器。 */
    fun retry() {
        val s = _state.value
        if (s.lastText.isBlank() && s.lastImage == null) return
        if (s.phase == LecturePhase.RUNNING) return
        _state.update {
            it.copy(
                phase = if (it.lesson != null) LecturePhase.READY else LecturePhase.RUNNING,
                errorMessage = null,
                errorStage = null,
                continuationError = null,
                activeStage = if (it.lesson != null) LectureStage.TEACH else it.activeStage,
                liveLog = listOf("从断点继续：" + checkpoint.resumeLabel),
                activities = (it.activities + LectureActivity(
                    it.liveElapsedMs, LectureStage.READ, "从断点继续：${checkpoint.resumeLabel}"
                )).takeLast(40)
            )
        }
        launchRun(s.lastText, s.lastImage, s.lastSubject, s.lastConversationContext)
    }

    /** 已能播放但后续分镜中断时的明确入口（与失败页的「从断点继续」共用同一个检查点）。 */
    fun resumeAfterInterruption() = retry()


    /** 载入内置示例课（不依赖 AI / 网络 / OCR），供真机演示与首次体验 */
    fun loadDemo() = loadDemoLesson(LectureDemo.lesson(now()))

    /** 0.4.0 动态几何示例：讲到哪，辅助线画到哪 */
    fun loadGeometryDemo() = loadDemoLesson(LectureScenesDemo.midline(now()))

    /** 0.4.0 立体几何示例：可拖动旋转与截面高亮 */
    fun loadSolidDemo() = loadDemoLesson(LectureScenesDemo.dihedral(now()))

    private fun loadDemoLesson(lesson: LectureLesson) {
        ++runToken
        stopTicker()
        runJob?.cancel()
        _state.value = LectureUiState(
            phase = LecturePhase.READY,
            stages = mapOf(
                LectureStage.READ to LectureStageStatus.DONE,
                LectureStage.NORMALIZE to LectureStageStatus.DONE,
                LectureStage.RETRIEVE to LectureStageStatus.DONE,
                LectureStage.PREPARE to LectureStageStatus.DONE,
                LectureStage.TEACH to LectureStageStatus.RUNNING
            ),
            stageNotes = mapOf(
                LectureStage.READ to "示例题已就绪",
                LectureStage.RETRIEVE to lesson.retrievalNote
            ),
            activeStage = LectureStage.TEACH,
            originalText = lesson.originalText,
            problem = lesson.problem,
            sources = lesson.sources,
            retrievalNote = lesson.retrievalNote,
            outline = lesson.outline,
            lesson = lesson,
            quickChecks = lesson.quickChecks,
            variant = lesson.variant,
            generationComplete = true,
            generatedSteps = lesson.steps.size,
            plannedSteps = maxOf(lesson.outline.size, lesson.steps.size)
        )
    }

    /**
     * 0.4.7：「再听一次」——直接载入上一课的原教案快照，不重新调用 AI、不重算题目。
     * 与正常生成后的 READY 状态一致，动画/语音可从头再播一遍。
     */
    fun loadReplayLesson(lesson: LectureLesson) {
        ++runToken
        stopTicker()
        runJob?.cancel()
        _state.value = LectureUiState(
            phase = LecturePhase.READY,
            stages = mapOf(
                LectureStage.READ to LectureStageStatus.DONE,
                LectureStage.NORMALIZE to LectureStageStatus.DONE,
                LectureStage.RETRIEVE to LectureStageStatus.DONE,
                LectureStage.PREPARE to LectureStageStatus.DONE,
                LectureStage.TEACH to LectureStageStatus.RUNNING
            ),
            activeStage = LectureStage.TEACH,
            originalText = lesson.originalText,
            lastText = lesson.originalText,
            lastSubject = lesson.subject,
            problem = lesson.problem,
            sources = lesson.sources,
            retrievalNote = lesson.retrievalNote,
            outline = lesson.outline,
            lesson = lesson,
            quickChecks = lesson.quickChecks,
            variant = lesson.variant,
            generationComplete = true,
            generatedSteps = lesson.steps.size,
            plannedSteps = maxOf(lesson.outline.size, lesson.steps.size)
        )
    }

    /* ------------------------- 0.4.33：互动讲题 ------------------------- */

    /** 学生点「没听懂」：记下卡住的步骤，并让 AI 换一种更简单的方式重讲。 */
    fun markConfused(stepIndex: Int) = requestFollowUp(stepIndex, FollowUpMode.CONFUSED, "")

    /** 学生追问：结合当前步骤与最近对话回答。 */
    fun askQuestion(stepIndex: Int, question: String) {
        val q = question.trim()
        if (q.isEmpty()) return
        requestFollowUp(stepIndex, FollowUpMode.QUESTION, q)
    }

    fun clearTutorError() {
        _state.update { it.copy(tutorError = null) }
    }

    private fun requestFollowUp(stepIndex: Int, mode: FollowUpMode, question: String) {
        val s = _state.value
        val lesson = s.lesson ?: return
        if (s.tutorBusy) return
        val shown = when (mode) {
            FollowUpMode.CONFUSED -> "没听懂，请换一种更简单的方式再讲讲这一步"
            FollowUpMode.QUESTION -> question
        }
        val userTurn = LectureTutorTurn(
            role = "user", text = shown, stepIndex = stepIndex,
            label = if (mode == FollowUpMode.CONFUSED) "没听懂" else "追问"
        )
        _state.update { st ->
            st.copy(
                tutorTurns = LectureInteractionRules.appendTurn(st.tutorTurns, userTurn),
                tutorBusy = true,
                tutorError = null,
                confusedSteps = if (mode == FollowUpMode.CONFUSED) st.confusedSteps + stepIndex else st.confusedSteps
            )
        }
        // 0.4.65：记录发起时的课题与 token——重新出题/取消后到达的旧回复不再串进新题的互动面板
        val lessonId = lesson.createdAt
        val token = runToken
        viewModelScope.launch {
            val history = _state.value.tutorTurns
            val result = runCatching { pipeline.followUp(lesson, stepIndex, mode, question, history, runModel) }
            if (token != runToken) return@launch
            val inner = result.getOrNull()
            if (inner == null) {
                _state.update {
                    if (it.lesson?.createdAt == lessonId) {
                        it.copy(tutorBusy = false, tutorError = result.exceptionOrNull()?.message ?: "答疑失败，请重试")
                    } else it
                }
                return@launch
            }
            inner.onSuccess { reply ->
                _state.update { st ->
                    if (st.lesson?.createdAt != lessonId) st else st.copy(
                        tutorTurns = LectureInteractionRules.appendTurn(
                            st.tutorTurns,
                            LectureTutorTurn(role = "ai", text = reply.say, stepIndex = stepIndex, board = reply.board, label = "续写")
                        ),
                        tutorBusy = false,
                        tutorError = null
                    )
                }
            }.onFailure { e ->
                _state.update {
                    if (it.lesson?.createdAt == lessonId) {
                        it.copy(tutorBusy = false, tutorError = e.message ?: "答疑失败，请重试")
                    } else it
                }
            }
        }
    }

    /** 随堂小测作答（只记第一次选择）。 */
    fun answerQuiz(quizIndex: Int, optionIndex: Int) {
        _state.update { st ->
            if (st.quizAnswers.containsKey(quizIndex)) st
            else st.copy(quizAnswers = st.quizAnswers + (quizIndex to optionIndex))
        }
    }

    /** 请求变式题：教案自带就用自带，否则按需让 AI 生成。 */
    fun requestVariant() {
        val s = _state.value
        val lesson = s.lesson ?: return
        if (s.variantBusy) return
        val existing = s.variant
        if (existing != null && existing.question.isNotBlank()) {
            _state.update { it.copy(variantRevealed = false, variantError = null) }
            return
        }
        _state.update { it.copy(variantBusy = true, variantError = null) }
        viewModelScope.launch {
            val result = runCatching { pipeline.generateVariant(lesson, runModel) }
            val inner = result.getOrNull()
            if (inner == null) {
                _state.update { it.copy(variantBusy = false, variantError = result.exceptionOrNull()?.message ?: "变式题生成失败") }
                return@launch
            }
            inner.onSuccess { v ->
                _state.update { it.copy(variant = v, variantBusy = false, variantError = null) }
            }.onFailure { e ->
                _state.update { it.copy(variantBusy = false, variantError = e.message ?: "变式题生成失败") }
            }
        }
    }

    fun toggleVariantAnswer() {
        _state.update { it.copy(variantRevealed = !it.variantRevealed, variantError = null) }
    }

    /* ------------------------- 0.4.38：先想一想 / 换我来讲 ------------------------- */

    /** 「先想一想」选选项（只记第一次，错选会作为错答留在板书上）。 */
    fun answerWarmup(index: Int, optionIndex: Int) {
        _state.update { st ->
            if (st.warmupAnswers.containsKey(index)) st
            else st.copy(warmupAnswers = st.warmupAnswers + (index to optionIndex))
        }
    }

    /** 无选项的「先想一想」：学生可写下想法或点「我想好了」。 */
    fun answerWarmupNote(index: Int, note: String) {
        val clean = note.trim().ifBlank { "（已思考）" }
        _state.update { st ->
            if (st.warmupNotes[index].isNullOrBlank()) st.copy(warmupNotes = st.warmupNotes + (index to clean))
            else st
        }
    }

    /** 打开课后「换我来讲」：AI 只给起点，学生补全剩余关键步骤。 */
    fun openTeachBack() {
        val lesson = _state.value.lesson ?: return
        val scaffold = LectureTeachBackRules.resolve(lesson)
        val expected = scaffold.steps.filter { it.isNotBlank() }
        _state.update { st ->
            st.copy(
                teachBack = LectureTeachBackState(
                    open = true,
                    startLine = scaffold.startLine,
                    expectedSteps = expected,
                    prompt = LectureTeachBackRules.promptFor(0, expected),
                    complete = expected.isEmpty()
                )
            )
        }
    }

    fun closeTeachBack() {
        _state.update { it.copy(teachBack = it.teachBack.copy(open = false, editingParagraph = null)) }
    }

    /** 学生提交「换我来讲」的一步：AI 校验是否到位，通过才计入并进入下一步。 */
    fun submitTeachBackStep(input: String) {
        val ans = input.trim()
        val s = _state.value
        val lesson = s.lesson ?: return
        val tb = s.teachBack
        if (!tb.open || tb.busy || tb.complete || ans.isEmpty()) return
        val idx = tb.acceptedSteps.size
        val expected = tb.expectedSteps.getOrNull(idx).orEmpty()
        _state.update { it.copy(teachBack = it.teachBack.copy(busy = true, error = null, feedback = null, lastAttempt = ans, lastOk = null)) }
        viewModelScope.launch {
            val scaffold = LectureTeachBackRules.resolve(lesson)
            val evaluated = runCatching {
                pipeline.evaluateTeachBackStep(lesson, scaffold, idx, tb.acceptedSteps, ans, runModel)
            }.getOrNull()
            val verdict = evaluated?.getOrNull() ?: LectureTeachBackRules.judgeStep(expected, ans)
            _state.update { st ->
                val cur = st.teachBack
                if (!cur.open) return@update st
                val accepted = if (verdict.ok) cur.acceptedSteps + ans else cur.acceptedSteps
                val done = accepted.size >= cur.expectedSteps.size
                val nextPrompt = if (!verdict.ok) {
                    cur.prompt
                } else if (done) {
                    "你已经补全全部关键步骤，可以生成自己的讲解了。"
                } else {
                    LectureTeachBackRules.promptFor(accepted.size, cur.expectedSteps)
                }
                st.copy(
                    teachBack = cur.copy(
                        busy = false,
                        acceptedSteps = accepted,
                        complete = done,
                        prompt = nextPrompt,
                        feedback = verdict.reply,
                        lastAttempt = ans,
                        lastOk = verdict.ok,
                        error = null
                    )
                )
            }
        }
    }

    /** 补全全部关键步骤后解锁：生成以学生口吻为主的个人讲解作品。 */
    fun generateTeachBackWork() {
        val s = _state.value
        val lesson = s.lesson ?: return
        val tb = s.teachBack
        if (!tb.complete || tb.workBusy) return
        _state.update { it.copy(teachBack = it.teachBack.copy(workBusy = true, workError = null)) }
        viewModelScope.launch {
            val scaffold = LectureTeachBackRules.resolve(lesson)
            val composed = runCatching {
                pipeline.composeTeachBackWork(lesson, scaffold, tb.acceptedSteps, runModel)
            }.getOrNull()
            val paragraphs = composed?.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: LectureTeachBackRules.composeLocal(lesson, tb.acceptedSteps, scaffold)
            _state.update { st ->
                st.copy(teachBack = st.teachBack.copy(workBusy = false, workParagraphs = paragraphs, workError = null))
            }
        }
    }

    fun beginEditParagraph(index: Int) {
        _state.update { it.copy(teachBack = it.teachBack.copy(editingParagraph = index)) }
    }

    fun cancelEditParagraph() {
        _state.update { it.copy(teachBack = it.teachBack.copy(editingParagraph = null)) }
    }

    fun saveParagraph(index: Int, text: String) {
        val clean = text.trim()
        _state.update { st ->
            val list = st.teachBack.workParagraphs.toMutableList()
            if (index in list.indices && clean.isNotEmpty()) list[index] = clean
            st.copy(teachBack = st.teachBack.copy(workParagraphs = list, editingParagraph = null))
        }
    }

    fun reset() {
        ++runToken
        stopTicker()
        runJob?.cancel()
        readJob?.cancel()
        checkpoint = LectureCheckpoint()
        checkpointRestored = false
        checkpointStore?.clear()
        runModel = null
        stageStartedAt.clear()
        _state.value = LectureUiState()
    }

    /** 进展日志：追加一行，最多保留 5 条，重复行不重复追加 */
    private fun appendLog(log: List<String>, line: String): List<String> {
        val clean = line.trim()
        if (clean.isEmpty() || log.lastOrNull() == clean) return log
        return (log + clean).takeLast(5)
    }

    private fun applyEvent(s: LectureUiState, e: LectureEvent): LectureUiState = when (e) {
        is LectureEvent.Stage -> {
            val wasActive = s.activeStage == e.stage
            val ts = now()
            val durations = when (e.status) {
                LectureStageStatus.RUNNING -> {
                    stageStartedAt[e.stage] = ts
                    s.stageDurationsMs
                }
                else -> {
                    val started = stageStartedAt.remove(e.stage)
                    if (started != null) s.stageDurationsMs + (e.stage to (ts - started).coerceAtLeast(0L))
                    else s.stageDurationsMs
                }
            }
            s.copy(
                stages = s.stages + (e.stage to e.status),
                stageDurationsMs = durations,
                stageNotes = if (e.note.isNotBlank()) s.stageNotes + (e.stage to e.note) else s.stageNotes,
                activeStage = when (e.status) {
                    LectureStageStatus.RUNNING -> e.stage
                    else -> if (wasActive) null else s.activeStage
                },
                liveLog = when (e.status) {
                    LectureStageStatus.RUNNING -> appendLog(s.liveLog, "开始「${e.stage.label}」环节")
                    LectureStageStatus.DONE ->
                        appendLog(s.liveLog, "「${e.stage.label}」完成" + if (e.note.isNotBlank()) "：${e.note}" else "")
                    LectureStageStatus.FAILED -> appendLog(s.liveLog, "「${e.stage.label}」中断")
                },
                liveHeadline = when (e.status) {
                    LectureStageStatus.RUNNING -> ""
                    else -> s.liveHeadline
                },
                liveDetail = when (e.status) {
                    LectureStageStatus.RUNNING -> ""
                    else -> s.liveDetail
                }
            )
        }
        is LectureEvent.Progress -> s.copy(
            liveHeadline = e.headline,
            liveDetail = e.detail,
            liveLog = appendLog(s.liveLog, e.headline)
        )
        is LectureEvent.Partial -> s.copy(
            streamStage = e.stage,
            streamTitle = e.title,
            streamBody = e.body,
            streamLines = e.lines,
            streamChars = e.receivedChars
        )
        is LectureEvent.Activity -> s.copy(
            activities = (s.activities + LectureActivity(
                atMs = e.elapsedMs,
                stage = e.stage,
                text = e.text,
                detail = e.detail,
                done = e.done,
                failed = e.failed
            )).takeLast(40),
            liveHeadline = e.text,
            liveDetail = e.detail,
            liveLog = appendLog(s.liveLog, e.text)
        )
        is LectureEvent.Read -> s.copy(originalText = e.originalText, ocrText = e.ocrText)
        is LectureEvent.Verified -> s.copy(verifyStatus = e.status, verifyNote = e.note, verifySecondAnswer = e.secondAnswer)
        is LectureEvent.Normalized -> s.copy(
            problem = e.problem,
            streamStage = null, streamTitle = "", streamBody = "", streamLines = emptyList(), streamChars = 0
        )
        is LectureEvent.Retrieved -> s.copy(sources = e.sources, retrievalNote = e.note)
        is LectureEvent.Prepared -> s.copy(
            outline = e.outline,
            streamStage = null, streamTitle = "", streamBody = "", streamLines = emptyList(), streamChars = 0
        )
        is LectureEvent.LessonDraft -> {
            val sameLesson = s.lesson != null && s.lesson.createdAt == e.lesson.createdAt
            s.copy(
            streamStage = null, streamTitle = "", streamBody = "", streamLines = emptyList(), streamChars = 0,
            // 第一段写完就进入授课页；后续段继续到达时同一播放器原地追加时间轴。
            phase = LecturePhase.READY,
            lesson = e.lesson,
            problem = e.lesson.problem,
            originalText = e.lesson.originalText,
            sources = e.lesson.sources,
            retrievalNote = e.lesson.retrievalNote,
            outline = e.lesson.outline,
            quickChecks = e.lesson.quickChecks.ifEmpty { if (sameLesson) s.quickChecks else emptyList() },
            variant = e.lesson.variant ?: if (sameLesson) s.variant else null,
            tutorTurns = if (sameLesson) s.tutorTurns else emptyList(),
            confusedSteps = if (sameLesson) s.confusedSteps else emptySet(),
            quizAnswers = if (sameLesson) s.quizAnswers else emptyMap(),
            warmupAnswers = if (sameLesson) s.warmupAnswers else emptyMap(),
            warmupNotes = if (sameLesson) s.warmupNotes else emptyMap(),
            teachBack = if (sameLesson) s.teachBack else LectureTeachBackState(),
            variantError = if (sameLesson) s.variantError else null,
            variantRevealed = if (sameLesson) s.variantRevealed else false,
            generationComplete = e.complete,
            generatedSteps = e.generatedSteps,
            plannedSteps = e.plannedSteps,
            continuationError = null,
            errorMessage = null,
            errorStage = null,
            activeStage = if (e.complete) LectureStage.TEACH else s.activeStage,
            stages = if (e.complete) s.stages + (LectureStage.TEACH to LectureStageStatus.RUNNING) else s.stages,
            resumeLabel = checkpoint.resumeLabel
        )
        }
    }
}
