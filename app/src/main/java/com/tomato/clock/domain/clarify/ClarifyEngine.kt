package com.tomato.clock.domain.clarify

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 2026-12-27 v10 AI 主动追问引擎：
 * 输入场景 + 已知上下文 + 已问过的历史，输出「信息是否足够；不够则要问什么」。
 * AI 失败或解析不出时用本地规则兜底，保证任何情况下都有下一步。
 */
class ClarifyEngine(private val aiClient: AiClient) {

    suspend fun ask(
        scene: ClarifyScene,
        topic: String,
        context: String,
        state: ClarifyState
    ): ClarifyDecision {
        if (state.round >= state.maxRounds) {
            return ClarifyDecision(true, emptyList(), "已问满 ${state.maxRounds} 轮，按现有信息继续")
        }
        val local = localDecision(scene, state)
        val configured = runCatching { aiClient.isConfigured() }.getOrDefault(false)
        if (!configured) return local
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(SYSTEM)),
                ChatMessage(ChatRole.USER, ChatContent.Text(userPrompt(scene, topic, context, state)))
            ),
            jsonMode = true,
            maxTokens = 1024
        )
        return when (val r = aiClient.completeJsonObject(request)) {
            is AiResult.Success -> parse(r.data, state) ?: local
            is AiResult.Failure -> local
        }
    }

    private fun userPrompt(
        scene: ClarifyScene,
        topic: String,
        context: String,
        state: ClarifyState
    ): String = buildString {
        appendLine("场景：${scene.label}")
        appendLine("主题：$topic")
        appendLine("已知信息：")
        appendLine(context.ifBlank { "（无）" })
        if (state.history.isNotEmpty()) {
            appendLine("已经问过并得到的回答：")
            appendLine(state.historyText())
        }
        appendLine("已追问轮数：${state.round}/${state.maxRounds}")
        appendLine("请判断：为完成上述场景，现有信息是否足够？")
    }

    /** 解析 AI 判断；结构不合法返回 null → 上层走本地规则 */
    fun parse(root: JsonObject, state: ClarifyState): ClarifyDecision? = runCatching {
        val sufficient = root["sufficient"]?.jsonPrimitive?.booleanOrNull ?: false
        val raw = root["questions"]?.jsonArray.orEmpty()
        val asked = state.history.map { it.question }.toSet()
        val questions = raw.take(3).mapIndexedNotNull { index, element ->
            val o = runCatching { element.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
            val text = o["question"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (text.isEmpty() || text.length > 80 || text in asked) return@mapIndexedNotNull null
            val labels = o["options"]?.jsonArray.orEmpty()
                .mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                .distinct()
                .take(4)
            ClarifyQuestion(
                id = "ai_${state.round}_$index",
                text = text,
                options = labels.mapIndexed { i, label ->
                    ClarifyOption(('A' + i).toString(), label)
                },
                hint = o["hint"]?.jsonPrimitive?.contentOrNull.orEmpty().take(40)
            )
        }
        if (sufficient) {
            ClarifyDecision(true, emptyList(), root["reason"]?.jsonPrimitive?.contentOrNull.orEmpty().take(80))
        } else if (questions.isEmpty()) {
            null
        } else {
            ClarifyDecision(false, questions, root["reason"]?.jsonPrimitive?.contentOrNull.orEmpty().take(80))
        }
    }.getOrNull()

    /** 本地兜底：按场景取尚未问过的模板问题；全部问过则视为信息足够 */
    fun localDecision(scene: ClarifyScene, state: ClarifyState): ClarifyDecision {
        val asked = state.history.map { it.questionId }.toSet()
        val remaining = localQuestions(scene).filter { it.id !in asked }.take(2)
        return if (remaining.isEmpty()) {
            ClarifyDecision(true, emptyList(), "本地规则：关键信息已确认")
        } else {
            ClarifyDecision(false, remaining, "本地规则追问")
        }
    }

    /** 各场景的本地问题模板（同一 id 只问一次） */
    fun localQuestions(scene: ClarifyScene): List<ClarifyQuestion> = when (scene) {
        ClarifyScene.GOAL_REPLAN -> listOf(
            ClarifyQuestion(
                "goal_time", "最近几天，你每天实际能投入这个目标多久？",
                options = listOf("30 分钟以内", "30-60 分钟", "1-2 小时", "2 小时以上").asOptions()
            ),
            ClarifyQuestion(
                "goal_block", "有没有完全学不了的时间段？",
                options = listOf("工作日白天", "晚上 9 点以后", "周末", "没有特别限制").asOptions()
            ),
            ClarifyQuestion(
                "goal_focus", "这轮重排最想优先保证什么？",
                options = listOf("先补薄弱知识点", "先赶截止日期", "任务更短更轻", "保持原节奏只调时间").asOptions()
            )
        )
        ClarifyScene.TODO_CREATE -> listOf(
            ClarifyQuestion(
                "todo_deadline", "这件事的截止时间是？",
                options = listOf("今天", "三天内", "一周内", "没有明确截止").asOptions()
            ),
            ClarifyQuestion(
                "todo_block", "你每次能连续投入多久？",
                options = listOf("15 分钟", "30 分钟", "1 小时", "不确定").asOptions()
            )
        )
        ClarifyScene.SUBJECT_STUDY -> listOf(
            ClarifyQuestion(
                "study_level", "你目前的目标水平是？",
                options = listOf("入门了解", "能独立做基础题", "应对考试", "进阶精通").asOptions()
            ),
            ClarifyQuestion(
                "study_block", "最常卡住你的环节是？",
                options = listOf("概念理解", "做题应用", "记忆保持", "时间安排").asOptions()
            )
        )
        ClarifyScene.BUTLER_REVIEW -> listOf(
            ClarifyQuestion(
                "butler_sleep", "最近作息和你预期比如何？",
                options = listOf("明显晚睡", "略晚", "正常", "作息不固定").asOptions()
            ),
            ClarifyQuestion(
                "butler_focus", "更希望管家先关注什么？",
                options = listOf("专注时长", "任务完成率", "作息规律", "预算与消费").asOptions()
            )
        )
        ClarifyScene.GENERAL -> listOf(
            ClarifyQuestion(
                "general_goal", "你最想先解决的是哪一部分？",
                options = listOf("时间安排", "具体做法", "优先级排序", "都还不确定").asOptions()
            )
        )
    }

    private fun List<String>.asOptions(): List<ClarifyOption> =
        mapIndexed { i, label -> ClarifyOption(('A' + i).toString(), label) }

    companion object {
        /** 供各 AI 的 system prompt 复用：信息不全时先问，再动手 */
        fun protocol(): String =
            "在动手前先自检：完成任务所必需的信息（时间/截止、当前水平、范围与限制、优先级）是否齐全？" +
                "若不齐全，最多提出 3 个关键问题，每个问题给 A-D 选项并允许 E 其他；" +
                "拿到回答后再给出结论，不要凭空假设。"

        private const val SYSTEM =
            "你是「信息补全助手」，服务于目标规划、待办拆解、学科学习、管家复盘等场景。" +
                "根据已知信息判断是否足以完成任务，信息不足时提出 1-3 个最关键的问题。" +
                "只输出 JSON：{\"sufficient\":false,\"reason\":\"一句话\",\"questions\":[" +
                "{\"question\":\"不超过40字的问题\",\"options\":[\"选项A\",\"选项B\",\"选项C\",\"选项D\"],\"hint\":\"可选提示\"}]}。" +
                "要求：问题必须具体、可回答，不要重复已经问过的；选项 2-4 个且互斥；" +
                "如果信息足够，输出 {\"sufficient\":true,\"reason\":\"为什么足够\",\"questions\":[]}。只输出 JSON。"
    }
}
