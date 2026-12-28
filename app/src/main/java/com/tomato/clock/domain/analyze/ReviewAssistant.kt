package com.tomato.clock.domain.analyze

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.contentOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** AI 复盘问题 + 状态分析（需求 #4） */
class ReviewAssistant(private val aiClient: AiClient) {

    data class DayFacts(
        val completedCount: Int,
        val focusMinutes: Int,
        val sleepDurationMinutes: Long?
    )

    suspend fun generateQuestion(facts: DayFacts, nowMillis: Long): AiResult<String> {
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(QUESTION_SYSTEM_PROMPT)),
                ChatMessage(ChatRole.USER, ChatContent.Text(factsPrompt(facts, nowMillis))),
            ),
            maxTokens = 300
        )
        return when (val r = aiClient.complete(request)) {
            is AiResult.Success ->
                if (r.data.content.isBlank()) AiResult.Failure.Parse(r.data.content)
                else AiResult.Success(r.data.content.trim())
            is AiResult.Failure -> r
        }
    }

    suspend fun classifyStatus(
        facts: DayFacts,
        answers: String,
        nowMillis: Long
    ): AiResult<Pair<String, Int>> {
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(CLASSIFY_SYSTEM_PROMPT)),
                ChatMessage(ChatRole.USER, ChatContent.Text("${factsPrompt(facts, nowMillis)}\n学生自述：$answers"))
            ),
            jsonMode = true
        )
        return when (val r = aiClient.completeJsonObject(request)) {
            is AiResult.Success -> {
                val obj = r.data
                val label = obj["classification"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
                val score = obj["score"]?.jsonPrimitive?.intOrNull ?: -1
                if (label in StatusClassifier.VALID_CLASSES && score in 0..100) {
                    AiResult.Success(label to score)
                } else {
                    AiResult.Failure.Parse(obj.toString().take(500))
                }
            }
            is AiResult.Failure -> r
        }
    }

    private fun factsPrompt(facts: DayFacts, nowMillis: Long): String {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(nowMillis))
        return "日期：$date；今日完成待办 ${facts.completedCount} 个；专注 ${facts.focusMinutes} 分钟；" +
            "最近睡眠时长：${facts.sleepDurationMinutes?.let { "$it 分钟" } ?: "无记录"}"
    }

    companion object {
        const val QUESTION_SYSTEM_PROMPT =
            "你是学习教练。基于学生今日客观数据，提出 1 个具体、可回答的复盘问题，" +
                "帮助了解学习状态。只输出问题本身，不要任何解释或前缀，不超过 60 字。"
        const val CLASSIFY_SYSTEM_PROMPT =
            "你是学习状态分析师。根据客观数据与学生自述，输出JSON对象：" +
                "{\"classification\":\"必须是这五个之一：高效专注|稳定推进|状态波动|疲惫低效|待观察\"," +
                "\"score\":0到100的整数}。只输出JSON，禁止其他文字。"
        /** AI 不可用时的本地问题库（需求 #19） */
        val FALLBACK_QUESTIONS = listOf(
            "今天哪个任务最费劲？卡在哪里？",
            "和昨天相比，今天的专注状态如何？",
            "接下来最想优先补上什么？"
        )
    }
}
