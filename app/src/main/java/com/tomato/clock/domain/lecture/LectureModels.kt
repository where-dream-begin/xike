package com.tomato.clock.domain.lecture

import com.tomato.clock.ai.AiModelSelection
import kotlinx.serialization.Serializable

/**
 * 0.3.0 AI 讲题：读题 → 规范题 → 联网检索 → 备课 → 动画授课。
 * 模型只产出结构化数据；动画绘制、TTS 朗读与音画同步全部在本地完成。
 */
enum class LectureStage(val label: String) {
    READ("读题"),
    NORMALIZE("规范题"),
    RETRIEVE("知识检索"),
    PREPARE("备课"),
    TEACH("动画授课")
}

enum class LectureStageStatus { RUNNING, DONE, FAILED }

/** 用户输入：文本题 / 拍照图片（JPEG base64）/ 可选学科提示 */
data class LectureInput(
    val text: String = "",
    val imageBase64Jpeg: String? = null,
    val subjectHint: String = "",
    /** 0.4.4：同一 AI 对话的近期历史 / 当前空间事实（讲题只是换一个界面） */
    val conversationContext: String = "",
    /** 0.4.9：原对话手动选择的模型；本次讲题的全部主模型调用都只使用它 */
    val inheritedModel: AiModelSelection? = null,
    /** 0.4.9：同一道题的内存检查点；重试时从断掉的步骤继续，不重跑已完成步骤 */
    val checkpoint: LectureCheckpoint? = null
)

/**
 * 0.4.25：读题结果。识别出的题面在进入规范题之前先交给用户确认，
 * [unsure] 是模型自己标注的「看不清」位置，[engine] 记录最终由哪个引擎读出，便于排查。
 */
sealed interface LectureReadOutcome {
    data class Success(
        val raw: String,
        val ocrText: String,
        val note: String,
        val engine: String,
        val unsure: List<String> = emptyList()
    ) : LectureReadOutcome

    data class Failure(val message: String) : LectureReadOutcome
}

@Serializable
data class LectureSource(
    val title: String = "",
    val url: String = "",
    val snippet: String = "",
    val provider: String = ""
)

@Serializable
data class LectureApproach(
    val name: String = "",
    val idea: String = "",
    val keySteps: List<String> = emptyList(),
    val caution: String = ""
)

@Serializable
data class LectureProblem(
    val title: String = "",
    val subject: String = "",
    val normalizedText: String,
    val knowledgePoints: List<String> = emptyList(),
    val answer: String = "",
    val keyMethod: String = "",
    val difficulty: String = "",
    /** 0.4.36：解法择优——首项为主推解法，其余为备选思路 */
    val approaches: List<LectureApproach> = emptyList()
)

@Serializable
data class LectureOutlineItem(
    val title: String,
    val seconds: Int = 20,
    /** 0.4.59：大纲阶段的一句话要点，让课程骨架一眼看懂 */
    val keyPoint: String = ""
)

@Serializable
data class LectureMarker(val x: Double, val label: String = "", val y: Double? = null)
@Serializable
data class LecturePoint(val id: String = "", val x: Double, val y: Double, val label: String = "")
@Serializable
data class LectureSegment(val from: String = "", val to: String = "")
@Serializable
data class LectureRange(val from: Double, val to: Double, val label: String = "")
@Serializable
data class LectureBar(val label: String, val value: Double, val max: Double? = null)

/**
 * 分镜可视化。type：none（只显示板书）/ graph（函数图像）/ number_line（数轴/区间）/
 * geometry（点线几何）/ bars（条形/分数条）。未知 type 由渲染器降级为板书。
 */
@Serializable
data class LectureVisual(
    val type: String = "none",
    val expression: String = "",
    val xMin: Double = -5.0,
    val xMax: Double = 5.0,
    val yMin: Double? = null,
    val yMax: Double? = null,
    val markers: List<LectureMarker> = emptyList(),
    val points: List<LecturePoint> = emptyList(),
    val segments: List<LectureSegment> = emptyList(),
    val ranges: List<LectureRange> = emptyList(),
    val bars: List<LectureBar> = emptyList(),
    val caption: String = ""
)

@Serializable
data class LectureStep(
    val title: String,
    /** 朗读稿：纯口语中文，不说 Markdown/LaTeX 符号；TTS 直接读它，字幕同步显示 */
    val narration: String,
    /** 板书：Markdown + $行内公式$ / $$块级公式$$ 均可 */
    val board: String = "",
    /** 可选：本步核心公式（纯 LaTeX，无 $ 定界符） */
    val formula: String = "",
    val visual: LectureVisual = LectureVisual(),
    val estimatedSeconds: Int = 20,
    val keyPoint: String = "",
    /** 0.4.0：一句话一动作的指令流；空则由 [narration] 自动分句 */
    val cues: List<LectureCue> = emptyList(),
    /** 0.4.0：函数题可调参数（生成滑块） */
    val params: List<LectureParam> = emptyList()
) {
    /** 播放器实际使用的分句：模型给了就用，没给就本地切句 */
    val effectiveCues: List<LectureCue>
        get() = cues.filter { it.say.isNotBlank() }.ifEmpty { LectureCueSplitter.split(narration) }
}

@Serializable
data class LectureLesson(
    val title: String = "",
    val subject: String = "",
    val originalText: String = "",
    val problem: LectureProblem,
    val sources: List<LectureSource> = emptyList(),
    val outline: List<LectureOutlineItem> = emptyList(),
    val steps: List<LectureStep> = emptyList(),
    val retrievalNote: String = "",
    val createdAt: Long = 0L,
    val demo: Boolean = false,
    /** 0.4.0：整节课共用的基础图，各步 cues 在它上面增量作图 */
    val scene: LectureScene = LectureScene(),
    /** 0.4.33：随堂小测（讲到中途抽 1 题检验参与感） */
    val quickChecks: List<LectureQuickCheck> = emptyList(),
    /** 0.4.33：讲完后的同类变式题 */
    val variant: LectureVariant? = null,
    /** 0.4.38：正式授课前的「先想一想」启发式提问 */
    val warmups: List<LectureWarmup> = emptyList(),
    /** 0.4.38：课后「换我来讲」角色互换脚手架 */
    val teachBack: LectureTeachBack? = null
) {
    /** 播放器预计总秒数（每步钳制到 4–90s） */
    val totalSeconds: Int get() = steps.sumOf { it.estimatedSeconds.coerceIn(4, 90) }

    val usesScene: Boolean get() = scene.isNotEmpty
}

/**
 * 0.4.17：一条真实的流程活动记录——每个 AI 请求 / 检索 / 识别真正开始与结束时写入，
 * 带真实时间偏移与成败标记，供运行页时间线逐条展示（不再靠轮播假文案）。
 */
data class LectureActivity(
    val atMs: Long = 0L,
    val stage: LectureStage,
    val text: String,
    val detail: String = "",
    val done: Boolean = false,
    val failed: Boolean = false
)

/** 流程事件：UI 边跑边点亮阶段，并逐步填入题目、检索结果、备课大纲、最终教案 */
sealed interface LectureEvent {
    data class Stage(val stage: LectureStage, val status: LectureStageStatus, val note: String = "") : LectureEvent

    /**
     * 0.4.2 备课实时进度：流水线在等待 AI / 网络时按节拍播报当前在做什么（缩略一句话），
     * 让运行页一直有东西在动，避免「看起来卡死」。0.4.17 起只播报真实等待状态（已等待秒数）。
     */
    data class Progress(
        val stage: LectureStage,
        val headline: String,
        val detail: String = "",
        val elapsedMs: Long = 0L
    ) : LectureEvent

    /**
     * 0.4.17：真实活动事件——每个环节里真实发生的动作（提交请求、返回结果、重试、降级）都发一条，
     * [elapsedMs] 是相对本次讲题开始的真实耗时，UI 按时间线展示而不是猜进度。
     */
    data class Activity(
        val stage: LectureStage,
        val text: String,
        val detail: String = "",
        val elapsedMs: Long = 0L,
        val done: Boolean = false,
        val failed: Boolean = false
    ) : LectureEvent
    /**
     * 0.4.56：SSE 流式预览——规范题/备课首段还在生成时，把已解析出的题干、解题骨架、
     * 大纲标题与当前步骤旁白实时推给运行页，实现「边生成边渲染」。
     */
    data class Partial(
        val stage: LectureStage,
        val title: String = "",
        val body: String = "",
        val lines: List<String> = emptyList(),
        val receivedChars: Int = 0
    ) : LectureEvent

    /** 0.4.25：附带最终读题引擎与模型自标的不确定位置，供确认页提示「这里请核对」。 */
    data class Read(
        val originalText: String,
        val ocrText: String,
        val engine: String = "",
        val unsure: List<String> = emptyList()
    ) : LectureEvent
    /** 0.4.34：独立复算校验结果 */
    data class Verified(
        val status: LectureVerifyStatus,
        val note: String = "",
        val secondAnswer: String = ""
    ) : LectureEvent
    data class Normalized(val problem: LectureProblem) : LectureEvent
    data class Retrieved(val sources: List<LectureSource>, val note: String) : LectureEvent
    data class Prepared(val outline: List<LectureOutlineItem>, val title: String = "") : LectureEvent

    /**
     * 分段分镜：第一段刚写完就推给播放器（phase=READY），后续段在后台继续写。
     * [complete] = 所有步骤都已完成；[plannedSteps] 是已规划的大纲步数。
     */
    data class LessonDraft(
        val lesson: LectureLesson,
        val complete: Boolean = false,
        val generatedSteps: Int = lesson.steps.size,
        val plannedSteps: Int = maxOf(lesson.outline.size, lesson.steps.size)
    ) : LectureEvent
}

sealed interface LectureResult {
    data class Success(val lesson: LectureLesson) : LectureResult
    data class Failure(val stage: LectureStage, val message: String) : LectureResult
}
