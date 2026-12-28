package com.tomato.clock.domain.budget

import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BillCsvImporterTest {

    private val alipayCsv = """
        支付宝交易记录明细查询
        账号:test@example.com
        起始日期:[2026-12-01 00:00:00]    终止日期:[2026-12-28 00:00:00]
        ---------------------------------交易记录明细列表------------------------------------
        交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号
        2026-12-20 12:31:05,餐饮美食,肯德基,午餐,"支出",¥38.50,余额宝,交易成功,2026122022001
        2026-12-21 09:10:00,学习相关,得到App,课程购买,支出,199.00,花呗,交易成功,2026122122002
        2026-12-22 18:02:11,转账红包,张三,转账,不计收支,100.00,余额,交易成功,2026122222003
        2026-12-23 20:15:00,餐饮美食,美团,外卖,支出,25.00,余额宝,退款成功,2026122322004
        2026-12-24 08:00:00,交通出行,滴滴出行,快车,支出,18.80,余额宝,交易成功,2026122422005
    """.trimIndent()

    private val wechatCsv = """
        微信支付账单明细
        微信昵称：[测试]
        起始时间：[2026-12-01 00:00:00] 终止时间：[2026-12-28 00:00:00]
        导出类型：[全部]
        交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
        2026-12-25 13:00:00,商户消费,瑞幸咖啡,生椰拿铁,支出,¥19.90,零钱,支付成功,4200001234,10001,/
        2026-12-26 22:30:00,转账,李四,/,收入,¥52.00,零钱,已存入零钱,1000051234,0,/
        2026-12-27 10:00:00,商户消费,京东,牛津词典,支出,128.00,招商银行,已全额退款,4200005678,10002,/
    """.trimIndent()

    @Test
    fun parsesAlipayCsvAndSkipsIgnoredRows() {
        val result = BillCsvImporter.parse(alipayCsv)
        assertEquals("支付宝", result.source)
        assertNull(result.error)
        // 3 条有效：38.50 支出 / 199.00 支出 / 18.80 支出；不计收支与退款各跳过 1
        assertEquals(3, result.entries.size)
        assertEquals(2, result.skipped)
        assertTrue(result.entries.all { it.isExpense })
    }

    @Test
    fun mapsAlipayCategoriesAndNotes() {
        val result = BillCsvImporter.parse(alipayCsv)
        val lunch = result.entries.first { it.amountCents == 3850L }
        assertEquals("餐饮", lunch.category)
        assertEquals("肯德基 · 午餐", lunch.note)
        val course = result.entries.first { it.amountCents == 19900L }
        assertEquals("学习资料", course.category)
        val ride = result.entries.first { it.amountCents == 1880L }
        assertEquals("交通", ride.category)
    }

    @Test
    fun parsesWechatCsvWithIncomeAndRefund() {
        val result = BillCsvImporter.parse(wechatCsv)
        assertEquals("微信支付", result.source)
        assertNull(result.error)
        assertEquals(2, result.entries.size)
        assertEquals(1, result.skipped)
        val coffee = result.entries.first { it.amountCents == 1990L }
        assertEquals("餐饮", coffee.category)
        val income = result.entries.first { it.amountCents == 5200L }
        assertTrue(!income.isExpense)
    }

    @Test
    fun sortsEntriesByTimeDescending() {
        val result = BillCsvImporter.parse(alipayCsv)
        val times = result.entries.map { it.spentAt }
        assertEquals(times.sortedDescending(), times)
    }

    @Test
    fun decodesGbkBytes() {
        val gbk = alipayCsv.toByteArray(Charset.forName("GB18030"))
        val text = BillCsvImporter.decode(gbk)
        assertTrue(text.contains("肯德基"))
        assertEquals(3, BillCsvImporter.parse(text).entries.size)
    }

    @Test
    fun decodeStripsUtf8Bom() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "交易时间,金额\n2026-12-20 12:00:00,1.00".toByteArray(Charset.forName("UTF-8"))
        val text = BillCsvImporter.decode(bytes)
        assertTrue(text.startsWith("交易时间"))
    }

    @Test
    fun parsesAmountWithSymbolsAndThousands() {
        assertEquals(123456L, BillCsvImporter.parseAmountToCents("¥1,234.56"))
        assertEquals(1990L, BillCsvImporter.parseAmountToCents("\"19.90\""))
        assertEquals(500L, BillCsvImporter.parseAmountToCents("5元"))
        assertEquals(800L, BillCsvImporter.parseAmountToCents("-8.00"))
        assertNull(BillCsvImporter.parseAmountToCents(""))
        assertNull(BillCsvImporter.parseAmountToCents("abc"))
        assertNull(BillCsvImporter.parseAmountToCents("0.00"))
    }

    @Test
    fun splitCsvLineHandlesQuotedComma() {
        val cells = BillCsvImporter.splitCsvLine("a,\"b,c\",\"d\"\"e\"")
        assertEquals(listOf("a", "b,c", "d\"e"), cells)
    }

    @Test
    fun reportsErrorWhenHeaderMissing() {
        val result = BillCsvImporter.parse("随便一段文本\n没有表头")
        assertNotNull(result.error)
        assertTrue(result.isEmpty)
    }

    @Test
    fun parsesTimeInBothSeparators() {
        val a = BillCsvImporter.parse(
            "交易时间,收/支,金额\n2026/12/20 12:00:00,支出,10.00"
        )
        val expected = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
            .parse("2026-12-20 12:00:00")!!.time
        assertEquals(expected, a.entries.single().spentAt)
    }
}
