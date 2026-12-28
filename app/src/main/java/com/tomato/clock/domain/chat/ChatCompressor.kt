package com.tomato.clock.domain.chat

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.data.db.ChatMessageEntity
import com.tomato.clock.data.repository.ChatRepository
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * 021 §3.2 对话压缩：未压缩消息 > 30 条触发；jsonMode 生成 {summary, progress, weak_points[], next_step}；
 * 任何 AI 失败 → 本地回退（末 10 条拼接 summary、progress 取 fallbackProgress）。
 */
object ChatCompressor {

    const val COMPRESS_THRESHOLD = 30      // >30 触发
    const val KEEP_RECENT = 10             // 压缩后上下文保留最近 10 条

    fun needCompress(uncompressedCount: Int): Boolean = uncompressedCount > COMPRESS_THRESHOLD

    /** jsonMode 生成压缩态 JSON 字符串；失败 → 本地回退（仍返回 Success） */
    suspend fun compress(
        messages: List<ChatMessageEntity>,
        ai: AiClient?,
        fallbackProgress: Int
    ): AiResult<String> {
        if (ai == null) return AiResult.Success(localFallback(messages.filter { it.role != ChatRoles.TOOL }, fallbackProgress))
        val visible = messages.filter { it.role != ChatRoles.TOOL }
        val transcript = visible.joinToString("\n") { m ->
            val text = if (m.role == ChatRoles.ASSISTANT) ChatTools.visibleText(m.content) else m.content
            "${roleName(m.role)}：${text.take(300)}"
        }
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(SYSTEM_PROMPT)),
                ChatMessage(ChatRole.USER, ChatContent.Text("以下是需要压缩的对话记录：\n$transcript"))
            ),
            jsonMode = true
        )
        return when (val r = ai.completeJsonObject(request)) {
            is AiResult.Success -> {
                val parsed = parseState(r.data)
                if (parsed != null) AiResult.Success(parsed.toJson())
                else AiResult.Success(localFallback(visible, fallbackProgress))
            }
            is AiResult.Failure -> AiResult.Success(localFallback(visible, fallbackProgress))
        }
    }

    /**
     * 压缩闭环：未压缩数 > 阈值 → compress → putSummary → markCompressed（保留最近 KEEP_RECENT 条未压缩）。
     * @return true=本次执行了压缩
     */
    suspend fun compressIfNeeded(
        chatRepository: ChatRepository,
        scopeType: Int,
        scopeId: Long,
        ai: AiClient?,
        fallbackProgress: Int,
        now: Long
    ): Boolean {
        if (!needCompress(chatRepository.uncompressedCount(scopeType, scopeId))) return false
        val all = chatRepository.observeMessages(scopeType, scopeId, 1000).first()
        val pending = all.filter { !it.compressed }
        val json = when (val r = compress(pending, ai, fallbackProgress)) {
            is AiResult.Success -> r.data
            is AiResult.Failure -> return false
        }
        chatRepository.putSummary(chatRepository.scopeKey(scopeType, scopeId), json, now)
        val keepFromId = pending.takeLast(KEEP_RECENT).firstOrNull()?.id
        if (keepFromId != null && keepFromId > 0) {
            chatRepository.markCompressed(scopeType, scopeId, keepFromId)
        }
        return true
    }

    private fun parseState(obj: JsonObject): ChatCompressState? {
        val summary = obj["summary"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (summary.isEmpty()) return null
        val progress = obj["progress"]?.jsonPrimitive?.intOrNull?.coerceIn(0, 100) ?: 0
        val weak = obj["weak_points"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        val next = obj["next_step"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        return ChatCompressState(summary = summary, progress = progress, weakPoints = weak, nextStep = next)
    }

    private fun localFallback(messages: List<ChatMessageEntity>, fallbackProgress: Int): String {
        val recent = messages.takeLast(KEEP_RECENT)
        val summary = recent.joinToString(" / ") { m ->
            val text = if (m.role == ChatRoles.ASSISTANT) ChatTools.visibleText(m.content) else m.content
            roleName(m.role) + "：" + text.replace("\n", " ").take(60)
        }.take(500)
        return ChatCompressState(
            summary = summary.ifBlank { "（暂无对话内容）" },
            progress = fallbackProgress.coerceIn(0, 100),
            weakPoints = emptyList(),
            nextStep = ""
        ).toJson()
    }

    private fun roleName(role: Int): String = when (role) {
        ChatRoles.USER -> "用户"
        ChatRoles.ASSISTANT -> "助手"
        else -> "系统"
    }

    private const val SYSTEM_PROMPT =
        "你是学习对话压缩器。把下面的对话压成 JSON 对象：" +
            "{\"summary\":\"对话要点总结\",\"progress\":0到100的整数,\"weak_points\":[\"薄弱点\"],\"next_step\":\"下一步建议\"}。" +
            "只输出 JSON，禁止其他文字。"
}