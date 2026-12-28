package com.tomato.clock.domain.termux

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 对话内嵌终端工具卡的持久化状态（存于 role=TOOL 的 chat_messages.content JSON）。
 * 无新增表 / 列：复用现有 chat_messages + ChatRepository.updateContent。
 * status：planning → (auto) running → ok|failed|timeout|termux_missing|rejected；
 *           或 planning → awaiting_confirm → running / cancelled；plan_error=AI 未规划出来。
 */
@Serializable
data class TerminalRunState(
    val task: String = "",
    val command: String = "",
    val reason: String = "",
    val declaredRisk: Int = 0,
    val actualRisk: Int = 0,
    val status: String = PLANNING,
    val hazards: List<String> = emptyList(),
    val output: String = "",
    val error: String = "",
    val durationMs: Long = 0L,
    /** "command"=运行命令；"edit"=编辑文件（command 由 base64 安全写入命令生成） */
    val kind: String = KIND_COMMAND,
    val editPath: String = "",
    val editContent: String = "",
    val append: Boolean = false
) {
    val isActive: Boolean get() = status == PLANNING || status == RUNNING
    val isFinished: Boolean get() = status == OK || status == FAILED || status == TIMEOUT ||
        status == TERMUX_MISSING || status == REJECTED || status == CANCELLED || status == PLAN_ERROR ||
        status == BLOCKED

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val KIND_COMMAND = "command"
        const val KIND_EDIT = "edit"
        const val PLANNING = "planning"
        const val AWAITING_CONFIRM = "awaiting_confirm"
        const val RUNNING = "running"
        const val OK = "ok"
        const val FAILED = "failed"
        const val TIMEOUT = "timeout"
        const val TERMUX_MISSING = "termux_missing"
        const val REJECTED = "rejected"
        const val CANCELLED = "cancelled"
        const val PLAN_ERROR = "plan_error"
        /** 专注进行中，按 024 约定暂缓终端执行 */
        const val BLOCKED = "blocked"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decodeOrNull(raw: String): TerminalRunState? =
            runCatching { json.decodeFromString(serializer(), raw) }.getOrNull()
    }
}
