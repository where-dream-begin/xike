package com.tomato.clock.domain.goal

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** AI 拆解（020 §3.4：jsonMode，校验违例 → Parse，由 GoalDecomposer 统一回退） */
class GoalAiAssistant(private val aiClient: AiClient) {

    suspend fun decompose(input: DecomposeInput): AiResult<List<PlannedTodo>> {
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(SYSTEM_PROMPT)),
                ChatMessage(ChatRole.USER, ChatContent.Text(userPrompt(input)))
            ),
            jsonMode = true
        )
        return when (val r = aiClient.completeJsonObject(request)) {
            is AiResult.Success -> parseSubtasks(r.data, input)
            is AiResult.Failure -> r
        }
    }

    /** 校验：1≤subtasks≤30、minutes∈5..480、title 非空；违反 → Parse */
    private fun parseSubtasks(obj: JsonObject, input: DecomposeInput): AiResult<List<PlannedTodo>> {
        val arr = obj["subtasks"]?.jsonArray
            ?: return AiResult.Failure.Parse("缺少 subtasks 字段")
        if (arr.size < 1 || arr.size > GoalDecomposer.MAX_SUBTASKS) {
            return AiResult.Failure.Parse("subtasks 条数越界: ${arr.size}")
        }
        val out = mutableListOf<PlannedTodo>()
        for (element in arr) {
            val o = element.jsonObject
            val title = o["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val minutes = o["minutes"]?.jsonPrimitive?.intOrNull
            if (title.isEmpty()) return AiResult.Failure.Parse("子任务标题为空")
            if (minutes == null || minutes !in 5..480) {
                return AiResult.Failure.Parse("minutes 越界: $minutes")
            }
            val difficulty = (o["difficulty"]?.jsonPrimitive?.intOrNull ?: 2).coerceIn(1, 3)
            val dayOffset = (o["dayOffset"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
            val dayBase = startOfDay(input.now)
            out += PlannedTodo(
                title = title,
                estimatedMinutes = minutes,
                startAt = dayBase + dayOffset * DAY_MS,   // dayOffset → 自然日 0 点；deadline 分支由 scheduleByDeadline 重排
                // 难度→优先级：难(3)→高(1)，易(1)→低(3)
                priority = 4 - difficulty,
                difficulty = difficulty
            )
        }
        return AiResult.Success(out)
    }

    private fun userPrompt(input: DecomposeInput): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        return "目标：${input.title}\n" +
            "描述：${input.description.ifBlank { "（无）" }}\n" +
            "截止：${input.deadlineAt?.let { fmt.format(Date(it)) } ?: "无明确限制"}\n" +
            "每日可投入：${input.dailyMinutes} 分钟\n" +
            "今天：${fmt.format(Date(input.now))}"
    }

    companion object {
        const val SYSTEM_PROMPT =
            "你是学习计划拆解助手。把用户的宏观目标拆成颗粒度适中的可执行子任务，输出 JSON 对象：" +
                "{\"subtasks\":[{\"title\":\"子任务标题\",\"minutes\":预计分钟,\"difficulty\":1到3,\"dayOffset\":距今天数}]}。" +
                "要求：条数 1-30；minutes 为 5-480 的整数；difficulty 1易2中3难；dayOffset 为非负整数；" +
                "结合用户每日可投入时间与截止日期分配节奏。只输出 JSON，禁止其他文字。"
    }
}

private const val DAY_MS = 86_400_000L

private fun startOfDay(millis: Long): Long {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = millis
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}
