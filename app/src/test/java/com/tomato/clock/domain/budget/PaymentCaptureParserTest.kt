package com.tomato.clock.domain.budget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentCaptureParserTest {

    @Test
    fun parsesAlipayPaymentSuccess() {
        val c = PaymentCaptureParser.parse(
            PaymentCaptureParser.PKG_ALIPAY,
            "支付宝 支付成功 ¥12.00 收款方：瑞幸咖啡"
        )!!
        assertEquals(1200L, c.amountCents)
        assertTrue(c.isExpense)
        assertEquals("支付宝", c.channel)
        assertEquals("瑞幸咖啡", c.merchant)
        assertEquals("餐饮", c.category)
    }

    @Test
    fun parsesWechatMerchant() {
        val c = PaymentCaptureParser.parse(
            PaymentCaptureParser.PKG_WECHAT,
            "微信支付 交易成功 商户：美宜佳 金额 35.50 元"
        )!!
        assertEquals(3550L, c.amountCents)
        assertTrue(c.isExpense)
        assertEquals("微信支付", c.channel)
        assertEquals("美宜佳", c.merchant)
    }

    @Test
    fun ignoresRefundAndFailure() {
        assertNull(
            PaymentCaptureParser.parse(PaymentCaptureParser.PKG_ALIPAY, "退款成功 ¥12.00 收款方：瑞幸咖啡")
        )
        assertNull(
            PaymentCaptureParser.parse(PaymentCaptureParser.PKG_WECHAT, "支付失败 ¥12.00 收款方：美团")
        )
        assertNull(
            PaymentCaptureParser.parse(PaymentCaptureParser.PKG_WECHAT, "待支付 ¥12.00 收款方：美团")
        )
    }

    @Test
    fun ignoresUnknownPackageAndMissingSuccessWord() {
        assertNull(PaymentCaptureParser.parse("com.tencent.mobileqq", "支付成功 ¥12.00"))
        assertNull(PaymentCaptureParser.parse(PaymentCaptureParser.PKG_ALIPAY, "你有 12.00 元红包即将过期"))
    }

    @Test
    fun incomeWhenReceivingMoney() {
        val c = PaymentCaptureParser.parse(
            PaymentCaptureParser.PKG_ALIPAY,
            "收款到账 ¥52.00 来自：张三"
        )!!
        assertEquals(5200L, c.amountCents)
        assertTrue(!c.isExpense)
        assertEquals("其他", c.category)
    }

    @Test
    fun noteMarksAutoRecorded() {
        val c = PaymentCaptureParser.parse(
            PaymentCaptureParser.PKG_ALIPAY, "支付成功 ¥8.80 收款方：便利店"
        )!!
        assertEquals("自动记账·支付宝·便利店", PaymentCaptureParser.noteOf(c))
    }

    @Test
    fun masksSensitiveInfoInMerchantAndNote() {
        val phone = PaymentCaptureParser.parse(
            PaymentCaptureParser.PKG_ALIPAY, "支付成功 ¥20.00 收款方：13812345678"
        )!!
        assertEquals("138****5678", phone.merchant)
        assertEquals("自动记账·支付宝·138****5678", PaymentCaptureParser.noteOf(phone))

        val card = PaymentCaptureParser.parse(
            PaymentCaptureParser.PKG_WECHAT, "支付成功 ¥88.00 商户：6222021234567890123"
        )!!
        assertEquals("6222 **** 0123", card.merchant)

        assertEquals("ab***@example.com", PaymentCaptureParser.maskSensitive("abc@example.com"))
        assertEquals("瑞幸咖啡", PaymentCaptureParser.maskSensitive("瑞幸咖啡"))
    }

    @Test
    fun extractsAmountInSeveralWays() {
        assertEquals(1200L, PaymentCaptureParser.extractAmountCents("支付成功 ¥12.00"))
        assertEquals(1500L, PaymentCaptureParser.extractAmountCents("支付成功 15 元"))
        assertNull(PaymentCaptureParser.extractAmountCents("支付成功"))
    }
}
