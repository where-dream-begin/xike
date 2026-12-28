package com.tomato.clock.domain.budget

/**
 * 0.4.2 支付后自动记账：从支付宝 / 微信的**通知文案**或**无障碍读到的界面文本**中
 * 抽出一条支付记录。纯函数，便于单测。
 *
 * 只认「已成功」的支付/收款，遇到退款、失败、待付款、收款码设置页一律放弃，
 * 避免把「请付款」「退款成功」误记成支出。
 */
data class PaymentCapture(
    val amountCents: Long,
    val isExpense: Boolean,
    /** 付款对象 / 收款人（取不到时为空串） */
    val merchant: String,
    /** 支付宝 / 微信支付 */
    val channel: String,
    val category: String
)

object PaymentCaptureParser {

    const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
    const val PKG_WECHAT = "com.tencent.mm"

    private val SUCCESS_WORDS = listOf("支付成功", "付款成功", "已支付", "交易成功", "收款成功", "收款到账", "已付款", "支付完成")
    private val REJECT_WORDS = listOf("退款", "失败", "待支付", "待付款", "未支付", "已取消", "取消支付", "支付超时", "收款码", "二维码")
    private val INCOME_WORDS = listOf("收款到账", "收款成功", "到账", "收到")

    private val AMOUNT_WITH_UNIT = Regex("""[¥￥]?\s*(\d{1,7}(?:\.\d{1,2})?)\s*元""")
    private val AMOUNT_WITH_SYMBOL = Regex("""[¥￥]\s*(\d{1,7}(?:\.\d{1,2})?)""")
    private val MERCHANT_PATTERNS = listOf(
        Regex("""收款方[:：]\s*([^\s，,。;；]{1,20})"""),
        Regex("""商户[:：]\s*([^\s，,。;；]{1,20})"""),
        Regex("""付款给\s*([^\s，,。;；]{1,20})"""),
        Regex("""向\s*([^\s，,。;；]{1,20})\s*付款"""),
        Regex("""在\s*([^\s，,。;；]{1,20})\s*消费""")
    )

    /** 只有支付宝与微信两个包名参与自动记账；其他应用返回 null */
    fun channelOf(packageName: String): String? = when (packageName) {
        PKG_ALIPAY -> "支付宝"
        PKG_WECHAT -> "微信支付"
        else -> null
    }

    fun parse(packageName: String, text: String): PaymentCapture? {
        val channel = channelOf(packageName) ?: return null
        val content = text.trim()
        if (content.isEmpty()) return null
        if (!SUCCESS_WORDS.any { content.contains(it) }) return null
        if (REJECT_WORDS.any { content.contains(it) }) return null
        val cents = extractAmountCents(content) ?: return null
        // 「收款到账」是收入；注意不能只看「收款」二字——付款通知里也常有「收款方：xxx」
        val isExpense = INCOME_WORDS.none { content.contains(it) }
        val extracted = extractMerchant(content)
        val merchant = maskSensitive(extracted).ifBlank { channel }
        return PaymentCapture(
            amountCents = cents,
            isExpense = isExpense,
            merchant = merchant,
            channel = channel,
            category = if (isExpense) BudgetDraftParser.inferCategory(extracted.ifBlank { channel }, true) else "其他"
        )
    }

    fun extractAmountCents(text: String): Long? {
        val raw = AMOUNT_WITH_UNIT.find(text)?.groupValues?.get(1)
            ?: AMOUNT_WITH_SYMBOL.find(text)?.groupValues?.get(1)
            ?: return null
        return BudgetCalc.parseYuanToCents(raw)
    }

    fun extractMerchant(text: String): String {
        MERCHANT_PATTERNS.forEach { p ->
            val hit = p.find(text)?.groupValues?.get(1)?.trim().orEmpty()
            if (hit.isNotBlank()) return hit
        }
        return ""
    }

    /** 0.4.23：隐私脱敏——抹除银行卡号/身份证/手机号/邮箱中间段，只保留可识别的前后缀 */
    private val BANK_CARD = Regex("""(?<!\d)(\d{4})\d{6,11}(\d{4})(?!\d)""")
    private val PHONE = Regex("""(?<!\d)(1[3-9]\d)\d{4}(\d{4})(?!\d)""")
    private val EMAIL = Regex("""([A-Za-z0-9._%+-]{1,2})[A-Za-z0-9._%+-]+@([A-Za-z0-9.-]+\.[A-Za-z]{2,})""")

    fun maskSensitive(raw: String): String {
        if (raw.isEmpty()) return raw
        var s = BANK_CARD.replace(raw) { "${it.groupValues[1]} **** ${it.groupValues[2]}" }
        s = PHONE.replace(s) { "${it.groupValues[1]}****${it.groupValues[2]}" }
        s = EMAIL.replace(s) { "${it.groupValues[1]}***@${it.groupValues[2]}" }
        return s.trim()
    }

    /** 入库备注：一眼能看出是自动记的，便于用户核对或删除（入库前统一做隐私脱敏） */
    fun noteOf(capture: PaymentCapture): String =
        "自动记账·${capture.channel}·${maskSensitive(capture.merchant)}".take(100)
}
