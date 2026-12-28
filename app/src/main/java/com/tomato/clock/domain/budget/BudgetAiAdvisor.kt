package com.tomato.clock.domain.budget

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole

class BudgetAiAdvisor(private val aiClient: AiClient) {

    data class MonthFacts(
        val month: String,                    // "yyyy-MM"
        val totalExpenseCents: Long,
        val limitCents: Long?,                // null=未设限额
        val byCategory: List<BudgetCalcCategory>
    )

    data class BudgetCalcCategory(val category: String, val amountCents: Long)

    suspend fun analyze(facts: MonthFacts): AiResult<String> {
        val request = ChatRequest(
            messages = listOf(
                // E-042：000 §3.3 冻结契约 ChatMessage.content 为 ChatContent，包 ChatContent.Text
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(ADVICE_SYSTEM_PROMPT)),
                ChatMessage(ChatRole.USER, ChatContent.Text(factsPrompt(facts)))
            ),
            maxTokens = 500
        )
        return when (val r = aiClient.complete(request)) {
            is AiResult.Success ->
                if (r.data.content.isBlank()) AiResult.Failure.Parse(r.data.content)
                else AiResult.Success(r.data.content.trim().take(400))
            is AiResult.Failure -> r
        }
    }

    /** 本地规则文案（AI 失败/未配置回退，需求 #19） */
    fun localFallback(facts: MonthFacts): String {
        val top = facts.byCategory.maxByOrNull { it.amountCents }
        val totalYuan = BudgetCalc.centsToYuanDisplay(facts.totalExpenseCents)
        return when (BudgetCalc.statusOf(facts.totalExpenseCents, facts.limitCents)) {
            BudgetCalc.BudgetStatus.OVER ->
                "本月已支出 ¥$totalYuan，超过限额 ¥${BudgetCalc.centsToYuanDisplay(facts.limitCents ?: 0)}。" +
                    (top?.let { "最大类目为${it.category}（¥${BudgetCalc.centsToYuanDisplay(it.amountCents)}），建议暂停该类目非必要消费。" } ?: "")
            BudgetCalc.BudgetStatus.NEAR ->
                "本月已支出 ¥$totalYuan，接近限额的 80%。建议控制「${top?.category ?: "日常"}」类目支出，月底前留有余量。"
            BudgetCalc.BudgetStatus.OK ->
                "本月已支出 ¥$totalYuan，在限额内，状态健康。" +
                    (top?.let { "支出最多的是${it.category}（¥${BudgetCalc.centsToYuanDisplay(it.amountCents)}）。" } ?: "暂无支出记录。")
        }
    }

    private fun factsPrompt(facts: MonthFacts): String {
        val cats = facts.byCategory.joinToString(",") { "{\"category\":\"${it.category}\",\"amountCents\":${it.amountCents}}" }
        return "月份 ${facts.month}：总支出 ${facts.totalExpenseCents} 分；" +
            "月限额 ${facts.limitCents ?: "未设置"} 分；分类目：[$cats]"
    }

    companion object {
        const val ADVICE_SYSTEM_PROMPT =
            "你是预算分析助手。根据月度支出数据，输出不超过150字的分析，并给出2-3条具体可行的省钱建议。" +
                "金额用「元」表述（输入为分，自行换算）。只输出正文，不要标题。"
    }
}
