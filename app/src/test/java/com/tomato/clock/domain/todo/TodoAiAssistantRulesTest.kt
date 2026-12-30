package com.tomato.clock.domain.todo

import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.FakeAiClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.63：复盘行动规则会注入下一次 AI 待办规划提示词并参与拆解。 */
class TodoAiAssistantRulesTest {

    private fun userText(req: ChatRequest): String = req.messages
        .mapNotNull { (it.content as? ChatContent.Text)?.text }
        .joinToString("\n")

    @Test
    fun injectsActionRulesIntoPlanningPrompt() = runBlocking {
        val ai = FakeAiClient().apply {
            nextJsonObject = AiResult.Success(
                JsonObject(
                    mapOf(
                        "todos" to JsonArray(
                            listOf(
                                JsonObject(
                                    mapOf(
                                        "title" to JsonPrimitive("列 3 个代码 TODO"),
                                        "subject" to JsonPrimitive("计算机"),
                                        "priority" to JsonPrimitive(1),
                                        "estimatedMinutes" to JsonPrimitive(20)
                                    )
                                )
                            )
                        )
                    )
                )
            )
        }
        val assistant = TodoAiAssistant(ai)
        val result = assistant.generateTodos(
            userInput = "明天写课程设计代码",
            nowMillis = 1_700_000_000_000L,
            actionRules = listOf(
                "规则：写代码类任务，先列 3 个 TODO，再开始写。",
                "规则：复杂任务超过 60 分钟，必须拆成两个待办。"
            )
        )
        assertTrue(result is AiResult.Success)
        val prompt = userText(ai.lastRequest!!)
        assertTrue(prompt.contains("【历史复盘行动规则】（来自用户过往复盘的沉淀"))
        assertTrue(prompt.contains("先列 3 个 TODO"))
        assertTrue(prompt.contains("必须拆成两个待办"))
        assertEquals(1, (result as AiResult.Success).data.size)
    }

    @Test
    fun omitsRuleBlockWhenNoActionRules() = runBlocking {
        val ai = FakeAiClient().apply {
            nextJsonObject = AiResult.Success(JsonObject(mapOf("todos" to JsonArray(emptyList()))))
        }
        val assistant = TodoAiAssistant(ai)
        assistant.generateTodos("复习英语", 1_700_000_000_000L)
        val prompt = userText(ai.lastRequest!!)
        assertTrue(!prompt.contains("【历史复盘行动规则】（来自用户过往复盘的沉淀"))
    }
}
