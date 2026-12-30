package com.tomato.clock.domain.lecture

/**
 * 一次讲题的内存检查点：重试时从断掉的那一步继续，已读完的题 / 规范题 / 检索结果 / 已写分镜不重跑。
 * 仅属于当前 ViewModel 的这次讲解；点「重新出题」会新建检查点，不会串到下一题。
 */
class LectureCheckpoint internal constructor() {
    internal var readDone: Boolean = false
    internal var raw: String = ""
    internal var ocrText: String = ""
    internal var readNote: String = ""

    internal var normalizeDone: Boolean = false
    internal var problem: LectureProblem? = null
    internal var normalizeNote: String = ""

    // 0.4.34：独立复算校验断点
    internal var verifyDone: Boolean = false
    internal var verifyStatus: LectureVerifyStatus = LectureVerifyStatus.UNKNOWN
    internal var verifyNote: String = ""
    internal var verifySecond: String = ""

    internal var retrieveDone: Boolean = false
    internal var sources: List<LectureSource> = emptyList()
    internal var retrievalNote: String = ""

    internal var prepareDone: Boolean = false
    internal var lesson: LectureLesson? = null
    internal var outline: List<LectureOutlineItem> = emptyList()
    /** 0.4.59：大纲阶段独立断点，重试时不必重新生成课程骨架 */
    internal var outlineDone: Boolean = false
    internal var outlineTitle: String = ""
    internal var remainingTitles: List<String> = emptyList()

    /** 此检查点完成到哪一步，供界面展示「将从…继续」。 */
    val resumeLabel: String get() = when {
        !readDone -> "读题"
        !normalizeDone -> "规范题"
        !retrieveDone -> "知识检索"
        !prepareDone -> "写分镜（已完成 ${lesson?.steps?.size ?: 0} 步）"
        else -> "已完成"
    }
}
