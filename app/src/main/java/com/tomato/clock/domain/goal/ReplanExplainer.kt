package com.tomato.clock.domain.goal

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole

/**
 * 2026-12-27 v9 重排「人话解释」：
 * replan_logs 存的是结构化原因，这里让 AI 折成一句用户能看懂的话；AI 不可用则用本地模板。
 */
class ReplanExplainer(private val aiClient: AiClient) {

    suspend fun explain(lines: List<String>): String {
        if (lines.isEmpty()) return "最近没有重排，计划一直按原安排执行。"
        val local = localSummary(lines)
        if (!runCatching { aiClient.isConfigured() }.getOrDefault(false)) return local
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(SYSTEM)),
                ChatMessage(ChatRole.USER, ChatContent.Text(lines.joinToString("\n")))
            ),
            maxTokens = 256
        )
        return when (val r = aiClient.complete(request)) {
            is AiResult.Success -> r.data.content.trim().take(200).ifBlank { local }
            is AiResult.Failure -> local
        }
    }

    /** 本地兜底：直接说清楚「为什么动」和「动了多少」 */
    fun localSummary(lines: List<String>): String {
        val latest = lines.first()
        return if (lines.size <= 1) {
            "最近一次调整：$latest"
        } else {
            "最近 ${lines.size} 次调整都基于完成率与掌握度变化；最新这次是——$latest"
        }
    }

    private companion object {
        const val SYSTEM =
            "你是学习助手的解释员。下面是一个学习目标的计划重排日志（时间、移动数量、原因）。" +
                "请用一句中文（不超过 60 字）向用户解释「为什么计划变了」，口语化、不要罗列数字、不要 Markdown、不要引号。"
    }
}
