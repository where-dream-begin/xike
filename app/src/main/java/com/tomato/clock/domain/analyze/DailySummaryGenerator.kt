package com.tomato.clock.domain.analyze

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

class DailySummaryGenerator(private val aiClient: AiClient) {

    suspend fun generate(facts: DayFacts): AiResult<Pair<List<SubjectSummary>, String>> {
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(SUMMARY_SYSTEM_PROMPT)),
                ChatMessage(ChatRole.USER, ChatContent.Text(factsPrompt(facts)))
            ),
            jsonMode = true,
            maxTokens = 1200
        )
        return when (val r = aiClient.completeJsonObject(request)) {
            is AiResult.Success -> validate(r.data, facts)
            is AiResult.Failure -> r
        }
    }

    /** 本地模板总结（AI 失败/未配置回退，需求 #19） */
    fun localFallback(facts: DayFacts): Pair<List<SubjectSummary>, String> {
        val subjects = facts.subjects.map { s ->
            SubjectSummary(
                subject = s.subject.ifBlank { "未分类" },
                todoCompleted = s.todoCompleted, focusMinutes = s.focusMinutes,
                cardsReviewed = s.cardsReviewed, photosTaken = s.photosTaken,
                text = "完成 ${s.todoCompleted} 个任务，专注 ${s.focusMinutes} 分钟，" +
                    "复习 ${s.cardsReviewed} 张卡片，拍摄 ${s.photosTaken} 张笔记。"
            )
        }
        val yuan = { c: Long -> com.tomato.clock.domain.budget.BudgetCalc.centsToYuanDisplay(c) }
        val budgetLine = if (facts.budgetTodayExpenseCents > 0 || facts.budgetMonthExpenseCents != null) {
            buildString {
                append("今日支出 ¥").append(yuan(facts.budgetTodayExpenseCents))
                val month = facts.budgetMonthExpenseCents
                val limit = facts.budgetMonthLimitCents
                if (month != null && limit != null && limit > 0) {
                    val pct = (month * 100 / limit).coerceAtLeast(0)
                    append("，本月已用 ¥").append(yuan(month)).append(" / 限额 ¥").append(yuan(limit)).append("（$pct%）")
                } else if (month != null) {
                    append("，本月已用 ¥").append(yuan(month))
                }
                append("。")
            }
        } else ""
        val overall = "今天完成 ${facts.todoCompleted} 个待办，专注 ${facts.focusMinutes} 分钟。" +
            budgetLine +
            if (facts.todoCompleted == 0) "还没有记录，明天继续加油。" else "继续保持节奏。"
        return subjects to overall
    }

    private fun validate(obj: JsonObject, facts: DayFacts):
        AiResult<Pair<List<SubjectSummary>, String>> {
        return try {
            val overall = obj["overallSummary"]?.jsonPrimitive?.contentOrNull ?: ""
            if (overall.isBlank()) return AiResult.Failure.Parse(obj.toString().take(500))
            // 014 §3.2 硬性要求：原代码块为错误语法，落盘改为扩展属性调用
            val subjects = obj["subjects"]?.jsonArray?.mapNotNull { el ->
                val o = el.jsonObject
                val subject = o["subject"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                SubjectSummary(
                    subject = subject.take(30),
                    todoCompleted = o["todoCompleted"]?.jsonPrimitive?.intOrNull ?: 0,
                    focusMinutes = o["focusMinutes"]?.jsonPrimitive?.intOrNull ?: 0,
                    cardsReviewed = o["cardsReviewed"]?.jsonPrimitive?.intOrNull ?: 0,
                    photosTaken = o["photosTaken"]?.jsonPrimitive?.intOrNull ?: 0,
                    text = (o["text"]?.jsonPrimitive?.contentOrNull ?: "").take(100)
                )
            } ?: return AiResult.Failure.Parse(obj.toString().take(500))
            AiResult.Success(subjects to overall)
        } catch (e: Exception) {
            AiResult.Failure.Parse(obj.toString().take(500))
        }
    }

    private fun factsPrompt(facts: DayFacts): String {
        val subjects = facts.subjects.joinToString(",") { s ->
            "{\"subject\":\"${s.subject}\",\"todoCompleted\":${s.todoCompleted}," +
                "\"focusMinutes\":${s.focusMinutes},\"cardsReviewed\":${s.cardsReviewed}," +
                "\"photosTaken\":${s.photosTaken}}"
        }
        val yuan = { c: Long -> com.tomato.clock.domain.budget.BudgetCalc.centsToYuanDisplay(c) }
        val budget = buildString {
            if (facts.budgetTodayExpenseCents > 0) append("；今日支出 ¥${yuan(facts.budgetTodayExpenseCents)}")
            val month = facts.budgetMonthExpenseCents
            val limit = facts.budgetMonthLimitCents
            if (month != null && limit != null && limit > 0) {
                val pct = (month * 100 / limit).coerceAtLeast(0)
                append("；本月已用 ¥${yuan(month)} / 限额 ¥${yuan(limit)}（占比 $pct%）")
            } else if (month != null) {
                append("；本月已用 ¥${yuan(month)}")
            }
        }
        return "日期 ${facts.date}：完成待办 ${facts.todoCompleted} 个，专注 ${facts.focusMinutes} 分钟，" +
            "复习卡片 ${facts.cardsReviewed} 张，拍照 ${facts.photosTaken} 张$budget。分学科数据：[$subjects]" +
            if (budget.isNotEmpty()) "。请在 overallSummary 中用一句话点评今天的学习投入与消费是否平衡。" else ""
    }

    companion object {
        const val SUMMARY_SYSTEM_PROMPT =
            "你是学习日报助手。根据当日分学科数据，输出JSON对象：" +
                "{\"subjects\":[{\"subject\":\"学科名\",\"todoCompleted\":0,\"focusMinutes\":0," +
                "\"cardsReviewed\":0,\"photosTaken\":0,\"text\":\"不超过100字的学科总结\"}]," +
                "\"overallSummary\":\"不超过200字的全天总结\"}。" +
                "subjects 必须覆盖输入的每个学科（subject 原样返回），text 结合数据给出具体评价。只输出JSON。"
    }
}
