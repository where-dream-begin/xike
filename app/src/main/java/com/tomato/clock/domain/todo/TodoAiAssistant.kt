package com.tomato.clock.domain.todo

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.double
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TodoAiAssistant(private val aiClient: AiClient) {

    /**
     * 输入 → AI 拆解为待办草稿（已过 §4.3 校验清洗；全部条目无效时返回 Parse）。
     * 0.4.63：[actionRules] 为历史复盘沉淀的行动规则，规划时必须遵守。
     */
    suspend fun generateTodos(
        userInput: String,
        nowMillis: Long,
        actionRules: List<String> = emptyList()
    ): AiResult<List<GeneratedTodoDraft>> {
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(GENERATE_SYSTEM_PROMPT)),
                ChatMessage(ChatRole.USER, ChatContent.Text(generateUserPrompt(userInput, nowMillis, actionRules)))
            ),
            jsonMode = true
        )
        return when (val result = aiClient.completeJsonObject(request)) {
            is AiResult.Success -> validateDrafts(result.data, nowMillis)
            is AiResult.Failure -> result
        }
    }

    /** 输入待办集合 → AI 权重（覆盖不全 / 多余 id / 非法值时返回 Parse，000 §4.6） */
    suspend fun sortWeights(inputs: List<TodoSortInput>, nowMillis: Long): AiResult<List<TodoSortItem>> {
        if (inputs.isEmpty()) return AiResult.Success(emptyList())
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(SORT_SYSTEM_PROMPT)),
                ChatMessage(ChatRole.USER, ChatContent.Text(sortUserPrompt(inputs, nowMillis)))
            ),
            jsonMode = true
        )
        return when (val result = aiClient.completeJsonObject(request)) {
            is AiResult.Success -> validateWeights(result.data, inputs)
            is AiResult.Failure -> result
        }
    }

    private fun generateUserPrompt(
        userInput: String,
        nowMillis: Long,
        actionRules: List<String> = emptyList()
    ): String {
        val nowText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(nowMillis))
        return buildString {
            append("当前时间：$nowText（epoch毫秒=$nowMillis）\n用户输入：$userInput")
            if (actionRules.isNotEmpty()) {
                append("\n\n【历史复盘行动规则】（来自用户过往复盘的沉淀，本次拆解待办必须遵守）")
                actionRules.take(5).forEachIndexed { i, rule ->
                    append("\n${i + 1}. ${rule.take(120)}")
                }
            }
        }
    }

    private fun sortUserPrompt(inputs: List<TodoSortInput>, nowMillis: Long): String {
        val items = inputs.joinToString(",") { input ->
            "{\"id\":${input.id},\"title\":\"${input.title}\",\"subject\":\"${input.subject}\"," +
                "\"priority\":${input.priority},\"estimatedMinutes\":${input.estimatedMinutes}," +
                "\"startTime\":${input.startTimeMillis ?: "null"}}"
        }
        return "当前时间epoch毫秒=$nowMillis。待办列表：[$items]"
    }

    private fun validateDrafts(root: kotlinx.serialization.json.JsonObject, nowMillis: Long):
        AiResult<List<GeneratedTodoDraft>> {
        return try {
            val array = root["todos"]?.jsonArray
                ?: return AiResult.Failure.Parse(root.toString().take(500))
            val drafts = array.mapNotNull { element ->
                val obj = element.jsonObject
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
                if (title.isEmpty() || title.length > 50) return@mapNotNull null
                val rawPriority = runCatching { obj["priority"]?.jsonPrimitive?.int }.getOrNull() ?: 2
                val rawMinutes = runCatching { obj["estimatedMinutes"]?.jsonPrimitive?.int }.getOrNull() ?: 30
                val rawStart = obj["startTime"]?.jsonPrimitive?.longOrNull
                GeneratedTodoDraft(
                    title = title,
                    subject = (obj["subject"]?.jsonPrimitive?.contentOrNull ?: "").take(30),
                    detail = (obj["detail"]?.jsonPrimitive?.contentOrNull ?: "").take(200),
                    priority = if (rawPriority in 1..3) rawPriority else 2,
                    estimatedMinutes = if (rawMinutes in 1..240) rawMinutes else 30,
                    startTimeMillis = rawStart?.takeIf { it >= 0 }
                )
            }
            if (drafts.isEmpty()) AiResult.Failure.Parse(root.toString().take(500))
            else AiResult.Success(drafts)
        } catch (e: IllegalArgumentException) {
            AiResult.Failure.Parse(root.toString().take(500))
        }
    }

    private fun validateWeights(root: kotlinx.serialization.json.JsonObject, inputs: List<TodoSortInput>):
        AiResult<List<TodoSortItem>> {
        return try {
            val array = root["weights"]?.jsonArray
                ?: return AiResult.Failure.Parse(root.toString().take(500))
            val expectedIds = inputs.map { it.id }.toSet()
            val items = array.map { element ->
                val obj = element.jsonObject
                val id = obj["id"]?.jsonPrimitive?.long
                    ?: return AiResult.Failure.Parse(root.toString().take(500))
                val weight = obj["sortWeight"]?.jsonPrimitive?.double
                    ?: return AiResult.Failure.Parse(root.toString().take(500))
                TodoSortItem(id, weight.coerceIn(0.0, 10.0))
            }
            val seenIds = items.map { it.id }.toSet()
            if (seenIds != expectedIds || items.size != expectedIds.size) {
                AiResult.Failure.Parse(root.toString().take(500))
            } else {
                AiResult.Success(items)
            }
        } catch (e: IllegalArgumentException) {
            AiResult.Failure.Parse(root.toString().take(500))
        }
    }

    companion object {
        const val GENERATE_SYSTEM_PROMPT =
            "你是学习计划助手。把用户输入拆解为具体可执行的待办事项。只输出JSON对象，禁止输出任何其他文字。" +
                "输出格式：{\"todos\":[{\"title\":\"不超过50字的具体任务\",\"subject\":\"学科，无法判断填空字符串\"," +
                "\"detail\":\"补充说明\",\"priority\":1,\"estimatedMinutes\":30,\"startTime\":null}]}。" +
                "priority取值1/2/3：1=紧急重要，2=常规，3=低优先级。estimatedMinutes为预估分钟数(1到240)。" +
                "startTime为建议开始时间的epoch毫秒数，无法判断填null。" +
                "若用户消息带有【历史复盘行动规则】，必须遵守其中的拆分、时长与任务粒度要求。"
        const val SORT_SYSTEM_PROMPT =
            "你是学习任务排序助手。根据截止时间紧迫度、优先级(1最高)、预估时长与当前时间，" +
                "为每个待办计算0到10之间的sortWeight，越大越靠前。只输出JSON对象，禁止输出任何其他文字。" +
                "输出格式：{\"weights\":[{\"id\":1,\"sortWeight\":5.0}]}。" +
                "weights必须包含输入列表中的每一个id，且每个id恰好出现一次。"
    }
}
