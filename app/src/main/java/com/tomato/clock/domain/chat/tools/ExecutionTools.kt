package com.tomato.clock.domain.chat.tools

import java.io.File

/**
 * 2026-12-27 0.2.11 执行类工具桥接：
 * 系统日历（查询/创建）、系统闹钟、应用内番茄计时、本地 Markdown 笔记。
 * 接口留在 domain（可单测），Android 实现在 service/chat/ChatToolBridges.kt。
 */
data class CalendarEvent(val title: String, val startAt: Long, val endAt: Long)

sealed interface CalendarCreateResult {
    val message: String

    data class Created(override val message: String) : CalendarCreateResult
    data class NeedPermission(override val message: String) : CalendarCreateResult
    data class Failed(override val message: String) : CalendarCreateResult
}

interface CalendarGateway {
    fun canRead(): Boolean

    /** 查询 [startAt, endAt] 区间内的日程，按开始时间升序 */
    suspend fun query(startAt: Long, endAt: Long, limit: Int): List<CalendarEvent>

    /** 创建日程；无写入权限时返回可读提示（不抛异常） */
    suspend fun create(title: String, startAt: Long, endAt: Long, detail: String): CalendarCreateResult
}

interface AlarmGateway {
    /** 设置系统闹钟；失败抛异常由执行器兜底 */
    fun setAlarm(at: Long, label: String): String
}

interface FocusStarter {
    /** 启动应用内番茄钟，返回可读回执 */
    suspend fun start(minutes: Int, title: String): String
}

/** 0.4.37：开始/停止待办与学习——直接驱动应用内番茄钟状态机 */
interface PomodoroController {
    suspend fun startTodo(todoId: Long, minutes: Int?): String
    suspend fun startStudy(minutes: Int?, title: String): String
    suspend fun stop(): String
}

interface WidgetRefresher {
    /** 主动刷新桌面小组件（待办/当前状态），返回可读回执 */
    suspend fun refresh(): String
}

interface NoteStore {
    fun write(name: String, content: String): String
    fun read(name: String): String?
    fun list(): List<String>
}

/** 笔记正文单次读写上限（约 2 万字，避免把整本资料塞进上下文） */
const val NOTE_MAX_CHARS = 20_000

/**
 * 笔记名安全化：去掉目录分隔符、限制长度、补 .md；
 * 返回 null 表示名字非法（空 / 只有符号 / 以点开头）。
 */
fun safeNoteName(raw: String): String? {
    var name = raw.trim().replace('\\', '/').substringAfterLast('/')
    if (name.isBlank()) return null
    name = name.replace(Regex("""[<>:"|?*\u0000-\u001f]"""), "_").trim()
    if (name.isBlank() || name.startsWith(".")) return null
    if (!name.endsWith(".md", ignoreCase = true)) name += ".md"
    if (name.length > 60) name = name.take(57) + ".md"
    return name
}

/** 应用沙盒 notes/ 目录下的 Markdown 笔记 */
class FileNoteStore(private val dir: File) : NoteStore {

    override fun write(name: String, content: String): String {
        val safe = safeNoteName(name) ?: throw IllegalArgumentException("笔记名不合法")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, safe)
        file.writeText(content.take(NOTE_MAX_CHARS))
        return file.absolutePath
    }

    override fun read(name: String): String? {
        val safe = safeNoteName(name) ?: return null
        val file = File(dir, safe)
        if (!file.isFile) return null
        return runCatching { file.readText().take(NOTE_MAX_CHARS) }.getOrNull()
    }

    override fun list(): List<String> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".md", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { it.name }
            .orEmpty()
}
