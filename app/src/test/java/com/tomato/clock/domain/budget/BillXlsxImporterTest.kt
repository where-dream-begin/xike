package com.tomato.clock.domain.budget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.LocalDateTime
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 0.4.6：微信 / 支付宝 XLSX 账单（真实导出会带标题行、共享字符串、数字日期）。 */
class BillXlsxImporterTest {

    private fun cell(col: Int, row: Int, value: Any?): String {
        val ref = ('A' + col).toString() + row
        return when (value) {
            null -> ""
            is Number -> "<c r=\"$ref\"><v>$value</v></c>"
            is String -> "<c r=\"$ref\" t=\"inlineStr\"><is><t>${value.replace("&", "&amp;").replace("<", "&lt;")}</t></is></c>"
            else -> ""
        }
    }

    private fun xlsx(rows: List<List<Any?>>, sheetName: String = "Sheet1"): ByteArray {
        val sheet = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
            rows.forEachIndexed { ri, row ->
                append("<row r=\"${ri + 1}\">")
                row.forEachIndexed { ci, v -> append(cell(ci, ri + 1, v)) }
                append("</row>")
            }
            append("</sheetData></worksheet>")
        }
        val files = linkedMapOf(
            "xl/workbook.xml" to "<?xml version=\"1.0\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"$sheetName\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
            "xl/worksheets/sheet1.xml" to sheet
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            files.forEach { (name, text) ->
                z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val wechatRows = listOf<List<Any?>>(
        listOf("微信支付账单明细"),
        listOf("微信昵称：[测试]"),
        listOf("起始时间：[2026-12-01 00:00:00] 终止时间：[2026-12-28 00:00:00]"),
        listOf("交易时间", "交易类型", "交易对方", "商品", "收/支", "金额(元)", "支付方式", "当前状态", "交易单号"),
        listOf("2026-12-25 13:00:00", "商户消费", "瑞幸咖啡", "生椰拿铁", "支出", "¥19.90", "零钱", "支付成功", "4200001234"),
        listOf("2026-12-26 22:30:00", "转账", "李四", "/", "收入", "¥52.00", "零钱", "已存入零钱", "1000051234"),
        listOf("2026-12-27 10:00:00", "商户消费", "京东", "牛津词典", "支出", 128.0, "招商银行", "已全额退款", "4200005678")
    )

    @Test
    fun parsesWechatXlsxWithIntroRowsAndTextDate() {
        val r = BillCsvImporter.parseBytes(xlsx(wechatRows))
        assertNull(r.error)
        assertEquals("微信支付", r.source)
        assertEquals(2, r.entries.size)
        assertEquals(1, r.skipped)
        val coffee = r.entries.first { it.amountCents == 1990L }
        assertEquals("餐饮", coffee.category)
        assertEquals("瑞幸咖啡 · 生椰拿铁", coffee.note)
        assertTrue(!r.entries.first { it.amountCents == 5200L }.isExpense)
    }

    @Test
    fun parsesAlipayXlsxWithNumericExcelSerialDate() {
        val serial = Duration.between(
            LocalDateTime.of(1899, 12, 30, 0, 0),
            LocalDateTime.of(2026, 12, 20, 12, 31, 5)
        ).toMillis() / 86_400_000.0
        val bytes = xlsx(listOf(
            listOf<Any?>("支付宝交易记录明细查询"),
            listOf<Any?>("账号:test@example.com"),
            listOf<Any?>("交易时间", "交易分类", "交易对方", "商品说明", "收/支", "金额", "交易状态"),
            listOf<Any?>(serial, "餐饮美食", "肯德基", "午餐", "支出", "38.50", "交易成功")
        ), sheetName = "支付宝账单")
        val r = BillCsvImporter.parseBytes(bytes)
        assertNull(r.error)
        assertEquals("支付宝", r.source)
        val e = r.entries.single()
        assertEquals(3850L, e.amountCents)
        val expected = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).parse("2026-12-20 12:31:05")!!.time
        assertEquals(expected, e.spentAt)
    }

    @Test
    fun parseBytesStillReadsCsvAndRejectsNonBillXlsx() {
        val csv = "交易时间,收/支,金额\n2026-12-20 12:00:00,支出,10.00"
        assertEquals(1000L, BillCsvImporter.parseBytes(csv.toByteArray()).entries.single().amountCents)
        val bad = BillCsvImporter.parseBytes(xlsx(listOf(listOf<Any?>("说明"), listOf<Any?>("x", "y"))))
        assertNotNull(bad.error)
        assertTrue(bad.isEmpty)
    }

    @Test
    fun readsSharedStringsAndMultipleSheets() {
        // 用真正的 sharedStrings 结构 + 第二个 sheet 才出现账单表头
        val strings = listOf("说明页", "交易时间", "收/支", "金额", "支出", "2026-12-20 12:00:00", "午餐", "商品")
        val si = strings.joinToString("") { "<si><t>$it</t></si>" }
        fun sCell(c: Int, r: Int, idx: Int) = "<c r=\"${('A' + c)}$r\" t=\"s\"><v>$idx</v></c>"
        val sheet1 = "<worksheet><sheetData><row r=\"1\">${sCell(0,1,0)}</row></sheetData></worksheet>"
        val sheet2 = "<worksheet><sheetData>" +
            "<row r=\"1\">${sCell(0,1,1)}${sCell(1,1,2)}${sCell(2,1,3)}${sCell(3,1,7)}</row>" +
            "<row r=\"2\">${sCell(0,2,5)}${sCell(1,2,4)}<c r=\"C2\"><v>12.00</v></c>${sCell(3,2,6)}</row>" +
            "</sheetData></worksheet>"
        val files = mapOf(
            "xl/sharedStrings.xml" to "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">$si</sst>",
            "xl/workbook.xml" to "<workbook><sheets><sheet name=\"说明\" sheetId=\"1\" r:id=\"rId1\"/><sheet name=\"账单\" sheetId=\"2\" r:id=\"rId2\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships><Relationship Id=\"rId1\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Target=\"worksheets/sheet2.xml\"/></Relationships>",
            "xl/worksheets/sheet1.xml" to sheet1,
            "xl/worksheets/sheet2.xml" to sheet2
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        val r = BillCsvImporter.parseBytes(out.toByteArray())
        assertNull(r.error)
        assertEquals(1, r.entries.size)
        assertEquals(1200L, r.entries.single().amountCents)
        assertEquals("午餐", r.entries.single().note)
    }
}
