package com.tomato.clock.ui.screens.lecture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.ai.AiModelSelection
import com.tomato.clock.domain.lecture.LectureActivity
import com.tomato.clock.domain.lecture.LectureCheckpoint
import com.tomato.clock.domain.lecture.LectureDemo
import com.tomato.clock.domain.lecture.LectureEvent
import com.tomato.clock.domain.lecture.LectureInput
import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.lecture.LectureOutlineItem
import com.tomato.clock.domain.lecture.LecturePipeline
import com.tomato.clock.domain.lecture.LectureProblem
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

/** 讲题页阶段：输入 → 自动流程运行中 → 教案就绪（可授课）/ 失败可重试 */
enum class LecturePhase { INPUT, RUNNING, READY, ERROR }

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
    /** 0.4.9：分段分镜是否已全部写完；false 时即使已可播放，后台仍在续写 */
    val generationComplete: Boolean = false,
    val generatedSteps: Int = 0,
    val plannedSteps: Int = 0,
    /** 边讲边写时续写失败：已得到的步骤仍可播放，点「继续续写」从断点重试 */
    val continuationError: String? = null,
    /** 失败重试会从哪一步接着做（供失败页/续写提示展示） */
    val resumeLabel: String = ""
)

/**
 * 0.3.0 AI 讲题页状态机。持有 [LecturePipeline]；图片 OCR / 规范题 / 联网检索 / 备课都在 pipeline 内，
 * 这里只负责把 LectureEvent 累积成 UI 状态、取消旧任务、加载离线示例课。
 */
class LectureViewModel(
    private val pipeline: LecturePipeline,
    private val now: () -> Long = { System.currentTimeMillis() },
    /** 打开讲题时原对话实际手选的模型快照；null = auto */
    private val inheritedSelection: () -> AiModelSelection? = { null }
) : ViewModel() {

    private val _state = MutableStateFlow(LectureUiState())
    val state: StateFlow<LectureUiState> = _state

    private var runJob: Job? = null
    private var runToken: Long = 0L

    /** 同一次讲解的断点；重试复用，重新出题/换道题才换新。 */
    private var checkpoint: LectureCheckpoint = LectureCheckpoint()
    private var runModel: AiModelSelection? = null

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
        // 新题：检查点和模型归属都重新开始；之后同一道题的失败重试/缺段续写沿用。
        checkpoint = LectureCheckpoint()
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
                    if (token == runToken) _state.update { applyEvent(it, event) }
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
                    }
                    is LectureResult.Failure -> {
                        _state.update {
                            val hasPlayableDraft = it.lesson != null
                            it.copy(
                                // 第一段已经能听：失败不再把用户踢出播放器，保留当前步骤等续写。
                                phase = if (hasPlayableDraft) LecturePhase.READY else LecturePhase.ERROR,
                                errorMessage = result.message,
                                errorStage = result.stage,
                                continuationError = result.message.takeIf { _ -> hasPlayableDraft },
                                activeStage = if (hasPlayableDraft) LectureStage.TEACH else null,
                                resumeLabel = checkpoint.resumeLabel
                            )
                        }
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
            generationComplete = true,
            generatedSteps = lesson.steps.size,
            plannedSteps = maxOf(lesson.outline.size, lesson.steps.size)
        )
    }

    fun reset() {
        ++runToken
        stopTicker()
        runJob?.cancel()
        checkpoint = LectureCheckpoint()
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
        is LectureEvent.Normalized -> s.copy(problem = e.problem)
        is LectureEvent.Retrieved -> s.copy(sources = e.sources, retrievalNote = e.note)
        is LectureEvent.Prepared -> s.copy(outline = e.outline)
        is LectureEvent.LessonDraft -> s.copy(
            // 第一段写完就进入授课页；后续段继续到达时同一播放器原地追加时间轴。
            phase = LecturePhase.READY,
            lesson = e.lesson,
            problem = e.lesson.problem,
            originalText = e.lesson.originalText,
            sources = e.lesson.sources,
            retrievalNote = e.lesson.retrievalNote,
            outline = e.lesson.outline,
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
