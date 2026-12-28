package com.tomato.clock.domain.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** chat_messages.role 常量（000 §4.2：0=user 1=assistant 2=system） */
object ChatRoles {
    const val USER = 0
    const val ASSISTANT = 1
    const val SYSTEM = 2
    /** 内嵌终端工具卡（content 为 TerminalRunState JSON）；不进入 AI 对话上下文 */
    const val TOOL = 3
}

/** 021 压缩态（chat_summaries.stateJson）：{summary, progress, weak_points[], next_step} */
@Serializable
data class ChatCompressState(
    @SerialName("summary") val summary: String = "",
    @SerialName("progress") val progress: Int = 0,
    @SerialName("weak_points") val weakPoints: List<String> = emptyList(),
    @SerialName("next_step") val nextStep: String = ""
) {
    fun toJson(): String = Json.encodeToString(serializer(), this)

    companion object {
        private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

        fun parseOrNull(json: String): ChatCompressState? =
            runCatching { lenient.decodeFromString(serializer(), json) }.getOrNull()
    }
}

/** 021 T6：动态待办建议（AI JSON → 确认卡） */
@Serializable
data class TodoSuggestion(
    @SerialName("title") val title: String = "",
    @SerialName("minutes") val minutes: Int = 25,
    @SerialName("date") val date: String = ""   // yyyy-MM-dd 或空=今天
)

/** 021 T6：进度评估结果（AI JSON {progress, note}） */
@Serializable
data class ProgressEval(
    @SerialName("progress") val progress: Int = 0,
    @SerialName("note") val note: String = ""
)
