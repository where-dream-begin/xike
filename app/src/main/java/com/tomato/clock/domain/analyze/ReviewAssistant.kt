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

    // ------------------------------------------------------------------
    // 0.4.63：教练式两轮复盘（先观察 → 1 个关键问题 → 追问 → 建议 + 行动规则）
    // ------------------------------------------------------------------

    data class CoachResult(
        val label: String,
        val score: Int,
        val advice: String,
        val rule: String,
        val fromAi: Boolean
    )

    private fun coachFactsPrompt(ctx: TodoReviewContext): String = buildString {
        append("任务：${ctx.title}")
        if (ctx.subject.isNotBlank()) append("（学科：${ctx.subject}）")
        append("\n场景：${ReviewCoach.scenarioLabel(ctx.scenario)}")
        append("\n是否完成：${if (ctx.completed) "已完成" else "未完成"}")
        append("\n预估 ${ctx.estimatedMinutes.coerceAtLeast(0)} 分钟，实际专注 ${ctx.actualMinutes.coerceAtLeast(0)} 分钟")
        append("\n中断/失败次数：${ctx.failedAttempts}，任务创建至今 ${ctx.ageDays} 天")
        append("\n教练观察：${ReviewCoach.observation(ctx)}")
    }

    suspend fun generateCoachQuestion(ctx: TodoReviewContext, nowMillis: Long): AiResult<String> {
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(COACH_QUESTION_SYSTEM_PROMPT)),
                ChatMessage(
                    ChatRole.USER,
                    ChatContent.Text(coachFactsPrompt(ctx) + "\n参考问法：${ReviewCoach.firstQuestion(ctx.scenario)}")
                )
            ),
            maxTokens = 200
        )
        return when (val r = aiClient.complete(request)) {
            is AiResult.Success ->
                if (r.data.content.isBlank()) AiResult.Failure.Parse(r.data.content)
                else AiResult.Success(r.data.content.trim().take(120))
            is AiResult.Failure -> r
        }
    }

    suspend fun generateCoachFollowUp(
        ctx: TodoReviewContext,
        firstQuestion: String,
        firstAnswer: String,
        nowMillis: Long
    ): AiResult<String> {
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(COACH_FOLLOWUP_SYSTEM_PROMPT)),
                ChatMessage(
                    ChatRole.USER,
                    ChatContent.Text(
                        coachFactsPrompt(ctx) +
                            "\n上一问：$firstQuestion\n用户回答：${firstAnswer.trim().take(300)}" +
                            "\n参考追问：${ReviewCoach.followUpQuestion(ctx.scenario, firstAnswer, ctx)}"
                    )
                )
            ),
            maxTokens = 200
        )
        return when (val r = aiClient.complete(request)) {
            is AiResult.Success ->
                if (r.data.content.isBlank()) AiResult.Failure.Parse(r.data.content)
                else AiResult.Success(r.data.content.trim().take(120))
            is AiResult.Failure -> r
        }
    }

    suspend fun generateCoachResult(
        ctx: TodoReviewContext,
        facts: DayFacts,
        firstQuestion: String,
        firstAnswer: String,
        followQuestion: String,
        followAnswer: String,
        nowMillis: Long
    ): AiResult<CoachResult> {
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(COACH_RESULT_SYSTEM_PROMPT)),
                ChatMessage(
                    ChatRole.USER,
                    ChatContent.Text(
                        coachFactsPrompt(ctx) + "\n" + factsPrompt(facts, nowMillis) +
                            "\n第一问：$firstQuestion\n回答：${firstAnswer.trim().take(300)}" +
                            "\n追问：$followQuestion\n回答：${followAnswer.trim().take(300)}" +
                            "\n参考建议（可改写得更贴合回答）：${ReviewCoach.localAdvice(ctx, firstAnswer, followAnswer)}" +
                            "\n参考规则：${ReviewCoach.localRule(ctx, firstAnswer, followAnswer)}"
                    )
                )
            ),
            jsonMode = true,
            maxTokens = 500
        )
        return when (val r = aiClient.completeJsonObject(request)) {
            is AiResult.Success -> {
                val obj = r.data
                val label = obj["classification"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
                val score = obj["score"]?.jsonPrimitive?.intOrNull ?: -1
                if (label !in StatusClassifier.VALID_CLASSES || score !in 0..100) {
                    AiResult.Failure.Parse(obj.toString().take(500))
                } else {
                    val advice = obj["advice"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().take(160)
                    val rule = obj["rule"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().take(120)
                    AiResult.Success(CoachResult(label, score, advice, rule, fromAi = true))
                }
            }
            is AiResult.Failure -> r
        }
    }

    companion object {
        const val QUESTION_SYSTEM_PROMPT =
            "你是学习教练。基于学生今日客观数据，提出 1 个具体、可回答的复盘问题，" +
                "帮助了解学习状态。只输出问题本身，不要任何解释或前缀，不超过 60 字。"
        const val CLASSIFY_SYSTEM_PROMPT =
            "你是学习状态分析师。根据客观数据与学生自述，输出JSON对象：" +
                "{\"classification\":\"必须是这五个之一：高效专注|稳定推进|状态波动|疲惫低效|待观察\"," +
                "\"score\":0到100的整数}。只输出JSON，禁止其他文字。"
        const val COACH_QUESTION_SYSTEM_PROMPT =
            "你是学习教练。先根据客观数据给出一句很短的观察，再只问 1 个最关键的问题（不要一次问多个、不要像问卷）。" +
                "只输出这一个问题（不超过 50 字），不要任何解释或前缀。"
        const val COACH_FOLLOWUP_SYSTEM_PROMPT =
            "你是学习教练。用户刚回答了第一问，请只追问 1 个更具体的问题，把原因落到可执行的小步骤上。" +
                "只输出追问本身（不超过 50 字），不要解释或编号。"
        const val COACH_RESULT_SYSTEM_PROMPT =
            "你是学习教练，负责一次待办复盘收尾。根据任务事实与两轮回答，输出 JSON 对象：" +
                "{\"classification\":\"必须是这五个之一：高效专注|稳定推进|状态波动|疲惫低效|待观察\"," +
                "\"score\":0到100的整数,\"advice\":\"不超过120字的可执行建议\",\"rule\":\"一条不超过60字的可复用行动规则，以「规则：」开头\"}。" +
                "建议要具体到下一步动作、时间或拆分方式；规则要能反哺下一次待办规划。只输出 JSON，禁止其他文字。"
        /** AI 不可用时的本地问题库（需求 #19） */
        val FALLBACK_QUESTIONS = listOf(
            "今天哪个任务最费劲？卡在哪里？",
            "和昨天相比，今天的专注状态如何？",
            "接下来最想优先补上什么？"
        )
    }
}
