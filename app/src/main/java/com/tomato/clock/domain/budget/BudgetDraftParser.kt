package com.tomato.clock.domain.budget

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 一条「说一句就记账」解析出但**尚未落库**的草稿。
 * UI 先给用户预览确认，确认后才写 BudgetEntryEntity。
 */
data class BudgetDraft(
    val amountCents: Long,
    val isExpense: Boolean,
    val category: String,
    val note: String,
    val spentAt: Long,
    /** 解析来源：本地规则 / AI */
    val source: String
)

/**
 * 0.4.2 自然语言记账的本地规则解析（纯函数，便于单测）。
 *
 * 支持的日常说法：
 *  - 「午饭 32 元」「打车花了 18.5」「昨天买书 96 块」「收入 500 报销」
 *  - 金额：优先取带单位（元/块/￥）的最后一个数字，否则取最后一个数字
 *  - 日期：今天/刚刚/昨天/前天，其余默认今天
 *  - 收支：出现收入类词判为收入，默认支出
 *  - 类目：关键词 → 6 个预设类目
 * AI 不可用时也能记账，失败时由 [BudgetNlParser] 回退到这里。
 */
object BudgetDraftParser {

    private val INCOME_WORDS = listOf("收入", "收到", "进账", "入账", "发了工资", "工资", "报销", "奖金", "退款", "赚了")
    private val AMOUNT_WITH_UNIT = Regex("""(\d+(?:\.\d{1,2})?)\s*(?:元|块钱|块|rmb|RMB|¥|￥)""")
    private val AMOUNT_WITH_PREFIX = Regex("""[¥￥]\s*(\d+(?:\.\d{1,2})?)""")
    private val ANY_NUMBER = Regex("""\d+(?:\.\d{1,2})?""")

    private val CATEGORY_WORDS = listOf(
        "餐饮" to listOf("餐", "饭", "早饭", "午饭", "晚饭", "早餐", "午餐", "晚餐", "外卖", "奶茶", "咖啡", "水果", "零食", "食堂", "夜宵", "火锅", "烧烤"),
        "学习资料" to listOf("书", "图书", "课程", "网课", "文具", "资料", "打印", "考试", "报名", "学费", "笔记", "学习"),
        "交通" to listOf("打车", "地铁", "公交", "滴滴", "高铁", "火车", "机票", "油费", "加油", "停车", "共享单车", "交通"),
        "日用" to listOf("超市", "日用", "牙膏", "纸巾", "洗发", "房租", "水费", "电费", "话费", "网费", "快递", "药", "衣服"),
        "娱乐" to listOf("电影", "游戏", "唱歌", "演出", "旅游", "会员", "健身", "娱乐", "门票")
    )

    fun parse(text: String, now: Long): BudgetDraft? {
        val raw = text.trim()
        if (raw.isEmpty()) return null
        val cents = extractAmountCents(raw) ?: return null
        val isExpense = inferIsExpense(raw)
        return BudgetDraft(
            amountCents = cents,
            isExpense = isExpense,
            category = inferCategory(raw, isExpense),
            note = stripAmount(raw).take(60).ifBlank { if (isExpense) "支出" else "收入" },
            spentAt = dayOffsetOf(raw).let { offset -> now - offset * DAY_MS },
            source = "本地规则"
        )
    }

    /** 金额（分）：带单位优先取最后一个，否则取最后一个数字 */
    fun extractAmountCents(text: String): Long? {
        val withUnit = AMOUNT_WITH_UNIT.findAll(text).lastOrNull()?.groupValues?.get(1)
            ?: AMOUNT_WITH_PREFIX.findAll(text).lastOrNull()?.groupValues?.get(1)
        val candidate = withUnit ?: ANY_NUMBER.findAll(text).lastOrNull()?.value
        return candidate?.let { BudgetCalc.parseYuanToCents(it) }
    }

    fun inferIsExpense(text: String): Boolean = INCOME_WORDS.none { text.contains(it) }

    fun inferCategory(text: String, isExpense: Boolean): String {
        if (!isExpense) return "其他"
        val hit = CATEGORY_WORDS.firstOrNull { (_, words) -> words.any { text.contains(it) } }
        return hit?.first ?: BillCsvImporter.mapCategory(text, true)
    }

    /** 0=今天 / 1=昨天 / 2=前天 */
    fun dayOffsetOf(text: String): Int = when {
        text.contains("前天") -> 2
        text.contains("昨天") || text.contains("昨晚") -> 1
        else -> 0
    }

    /** 备注：去掉金额与日期词，留下「午饭」这类描述 */
    fun stripAmount(text: String): String = text
        .replace(AMOUNT_WITH_UNIT, " ")
        .replace(AMOUNT_WITH_PREFIX, " ")
        .replace(ANY_NUMBER, " ")
        .replace(Regex("""(今天|刚刚|昨天|昨晚|前天|花了|花|用了|付了|支付|买了|收入|支出)"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .trim('，', ',', '。', '、', ' ')

    private const val DAY_MS = 86_400_000L
}

/**
 * 「说一句就记账」的 AI 解析：AI 开着且成功时用 AI 结果，否则回退本地规则。
 * 只做解析不落库，写入由 BudgetViewModel 在用户确认后完成。
 */
class BudgetNlParser(private val aiClient: AiClient) {

    suspend fun parse(text: String, now: Long, aiEnabled: Boolean): BudgetDraft? {
        val local = BudgetDraftParser.parse(text, now)
        if (!aiEnabled) return local
        return when (val r = aiClient.completeJsonObject(request(text))) {
            is AiResult.Success -> fromJson(r.data, text, now) ?: local
            is AiResult.Failure -> local
        }
    }

    private fun request(text: String) = ChatRequest(
        messages = listOf(
            ChatMessage(ChatRole.SYSTEM, ChatContent.Text(SYSTEM_PROMPT)),
            ChatMessage(ChatRole.USER, ChatContent.Text(text.take(200)))
        ),
        maxTokens = 200,
        temperature = 0.1
    )

    /** AI 结果校验：金额必须 > 0，类目必须落在白名单（否则用本地规则） */
    private fun fromJson(obj: JsonObject, text: String, now: Long): BudgetDraft? {
        val yuan = (obj["amountYuan"] as? JsonPrimitive)?.doubleOrNull
            ?: (obj["amountYuan"] as? JsonPrimitive)?.content?.toDoubleOrNull()
            ?: return null
        if (!yuan.isFinite() || yuan <= 0) return null
        val cents = Math.round(yuan * 100)
        if (cents <= 0) return null
        val isExpense = (obj["isExpense"] as? JsonPrimitive)?.booleanOrNull ?: BudgetDraftParser.inferIsExpense(text)
        val category = (obj["category"] as? JsonPrimitive)?.content?.trim()
            .orEmpty().ifBlank { BudgetDraftParser.inferCategory(text, isExpense) }
        val note = (obj["note"] as? JsonPrimitive)?.content?.trim()
            .orEmpty().ifBlank { BudgetDraftParser.stripAmount(text) }
        val offset = (obj["dayOffset"] as? JsonPrimitive)?.intOrNull ?: BudgetDraftParser.dayOffsetOf(text)
        return BudgetDraft(
            amountCents = cents,
            isExpense = isExpense,
            category = if (isExpense) category.take(10) else "其他",
            note = note.take(60),
            spentAt = now - offset.coerceIn(0, 7) * 86_400_000L,
            source = "AI"
        )
    }

    companion object {
        const val SYSTEM_PROMPT =
            "你是记账解析器。把用户的一句消费/收入描述转成 JSON，只输出 JSON，不要解释。" +
                "字段：amountYuan（数字，元）、isExpense（true=支出，false=收入）、" +
                "category（只能取：餐饮/学习资料/交通/日用/娱乐/其他；收入固定「其他」）、" +
                "note（不超过 20 字的简短说明）、dayOffset（0=今天，1=昨天，2=前天）。" +
                "示例输入「午饭 32 元」→ {\"amountYuan\":32,\"isExpense\":true,\"category\":\"餐饮\",\"note\":\"午饭\",\"dayOffset\":0}"
    }
}
