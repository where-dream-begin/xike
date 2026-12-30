package com.tomato.clock.domain.lecture

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 一次讲题的内存检查点：重试时从断掉的那一步继续，已读完的题 / 规范题 / 检索结果 / 已写分镜不重跑。
 * 仅属于当前 ViewModel 的这次讲解；点「重新出题」会新建检查点，不会串到下一题。
 * 0.4.66：支持快照序列化——进程被杀后可从磁盘恢复断点，已完成阶段不重新计费。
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

    /** 0.4.66：字段级拷贝（模型对象本身是不可变 data class，浅拷贝安全），供后台落盘避免与流水线并发写竞争。 */
    internal fun copy(): LectureCheckpoint = LectureCheckpoint().also { c ->
        c.readDone = readDone
        c.raw = raw
        c.ocrText = ocrText
        c.readNote = readNote
        c.normalizeDone = normalizeDone
        c.problem = problem
        c.normalizeNote = normalizeNote
        c.verifyDone = verifyDone
        c.verifyStatus = verifyStatus
        c.verifyNote = verifyNote
        c.verifySecond = verifySecond
        c.retrieveDone = retrieveDone
        c.sources = sources
        c.retrievalNote = retrievalNote
        c.prepareDone = prepareDone
        c.lesson = lesson
        c.outline = outline
        c.outlineDone = outlineDone
        c.outlineTitle = outlineTitle
        c.remainingTitles = remainingTitles
    }

    /** 0.4.66：序列化为 JSON 快照（供断点落盘）；空检查点返回 null。 */
    fun toJson(): String? {
        if (!readDone && !normalizeDone && !retrieveDone && !outlineDone && !prepareDone) return null
        val snap = Snapshot(
            readDone = readDone, raw = raw, ocrText = ocrText, readNote = readNote,
            normalizeDone = normalizeDone, problem = problem, normalizeNote = normalizeNote,
            verifyDone = verifyDone, verifyStatus = verifyStatus.name, verifyNote = verifyNote,
            verifySecond = verifySecond, retrieveDone = retrieveDone, sources = sources,
            retrievalNote = retrievalNote, prepareDone = prepareDone, lesson = lesson,
            outline = outline, outlineDone = outlineDone, outlineTitle = outlineTitle,
            remainingTitles = remainingTitles
        )
        return runCatching { CHECKPOINT_JSON.encodeToString(Snapshot.serializer(), snap) }.getOrNull()
    }

    /** 0.4.66：从 JSON 快照恢复字段；解析失败返回 false（检查点保持不变）。 */
    fun restoreFrom(json: String): Boolean {
        val snap = runCatching { CHECKPOINT_JSON.decodeFromString(Snapshot.serializer(), json) }.getOrNull()
            ?: return false
        readDone = snap.readDone
        raw = snap.raw
        ocrText = snap.ocrText
        readNote = snap.readNote
        normalizeDone = snap.normalizeDone
        problem = snap.problem
        normalizeNote = snap.normalizeNote
        verifyDone = snap.verifyDone
        verifyStatus = runCatching { LectureVerifyStatus.valueOf(snap.verifyStatus) }.getOrDefault(LectureVerifyStatus.UNKNOWN)
        verifyNote = snap.verifyNote
        verifySecond = snap.verifySecond
        retrieveDone = snap.retrieveDone
        sources = snap.sources
        retrievalNote = snap.retrievalNote
        prepareDone = snap.prepareDone
        lesson = snap.lesson
        outline = snap.outline
        outlineDone = snap.outlineDone
        outlineTitle = snap.outlineTitle
        remainingTitles = snap.remainingTitles
        return true
    }

    @Serializable
    private data class Snapshot(
        val readDone: Boolean = false,
        val raw: String = "",
        val ocrText: String = "",
        val readNote: String = "",
        val normalizeDone: Boolean = false,
        val problem: LectureProblem? = null,
        val normalizeNote: String = "",
        val verifyDone: Boolean = false,
        val verifyStatus: String = "UNKNOWN",
        val verifyNote: String = "",
        val verifySecond: String = "",
        val retrieveDone: Boolean = false,
        val sources: List<LectureSource> = emptyList(),
        val retrievalNote: String = "",
        val prepareDone: Boolean = false,
        val lesson: LectureLesson? = null,
        val outline: List<LectureOutlineItem> = emptyList(),
        val outlineDone: Boolean = false,
        val outlineTitle: String = "",
        val remainingTitles: List<String> = emptyList()
    )

    private companion object {
        val CHECKPOINT_JSON = Json { ignoreUnknownKeys = true }
    }
}
