package com.tomato.clock.domain.budget

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Locale
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.floor
import kotlin.math.roundToLong

/** 一条待入库的账单流水（UI 层预览后再写入） */
data class ImportedBill(
    val amountCents: Long,
    val isExpense: Boolean,
    val category: String,
    val note: String,
    val spentAt: Long
)

data class BillImportResult(
    /** 识别出的来源：支付宝 / 微信支付 / 通用账单 */
    val source: String,
    val entries: List<ImportedBill> = emptyList(),
    val skipped: Int = 0,
    val error: String? = null
) {
    val isEmpty: Boolean get() = entries.isEmpty()
}

/**
 * 0.4.2 支付宝 / 微信 账单 CSV 导入（纯函数，便于单测）。
 *
 * 两家导出的 CSV 都是「表头 + 若干行」结构，列顺序并不固定，这里按**表头名**取列：
 *  - 支付宝：交易时间 / 交易分类 / 交易对方 / 商品说明 / 收/支 / 金额 / 交易状态
 *  - 微信支付：交易时间 / 交易类型 / 交易对方 / 商品 / 收/支 / 金额(元) / 当前状态
 * 不计收支、退款、关闭、失败的记录一律跳过。
 */
object BillCsvImporter {

    private val TIME_FORMATS = listOf(
        "yyyy-MM-dd HH:mm:ss",
        "yyyy/MM/dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy/MM/dd HH:mm"
    )

    /** 导出文件 UTF-8 / GBK 都可能；先按 UTF-8 严格解码，失败再退 GB18030。 */
    fun decode(bytes: ByteArray): String {
        val utf8 = runCatching {
            Charset.forName("UTF-8").newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (utf8 != null) return utf8.removePrefix("\uFEFF")
        return runCatching {
            Charset.forName("GB18030").decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrElse { String(bytes) }.removePrefix("\uFEFF")
    }

    fun parse(text: String): BillImportResult {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return BillImportResult("通用账单", error = "文件是空的")
        return parseRows(lines.map { splitCsvLine(it) })
    }

    /** 解析已经拆好的表格行（CSV 或 XLSX 直接传入）。按表头名称取列，不依赖列顺序。 */
    fun parseRows(rows: List<List<String>>): BillImportResult {
        val cleaned = rows.map { row -> row.map { it.trim() } }.filter { row -> row.any { it.isNotEmpty() } }
        if (cleaned.isEmpty()) return BillImportResult("通用账单", error = "文件是空的")
        val headerIndex = cleaned.indexOfFirst { row -> row.any { it.contains("交易时间") } }
        if (headerIndex < 0) {
            return BillImportResult("通用账单", error = "没找到「交易时间」表头，请选择支付宝或微信导出的账单 CSV / XLSX")
        }
        val header = cleaned[headerIndex]
        val source = when {
            header.any { it.contains("商品说明") } || header.any { it.contains("交易分类") } -> "支付宝"
            header.any { it.contains("当前状态") } || header.any { it.contains("金额(元)") } -> "微信支付"
            else -> "通用账单"
        }
        val iTime = header.indexOfFirst { it.contains("交易时间") }
        val iType = header.indexOfFirst { it.contains("交易分类") || it.contains("交易类型") }
        val iPeer = header.indexOfFirst { it.contains("交易对方") }
        val iGoods = header.indexOfFirst { it.contains("商品说明") || it == "商品" || it.contains("商品") }
        val iFlow = header.indexOfFirst { it.replace(" ", "") == "收/支" || it.contains("收/支") }
        val iAmount = header.indexOfFirst { it.contains("金额") }
        val iStatus = header.indexOfFirst { it.contains("交易状态") || it.contains("当前状态") }

        if (iTime < 0 || iAmount < 0) {
            return BillImportResult(source, error = "账单缺少「交易时间」或「金额」列，无法导入")
        }

        val entries = ArrayList<ImportedBill>()
        var skipped = 0
        for (cells in cleaned.drop(headerIndex + 1)) {
            if (cells.size <= maxOf(iTime, iAmount)) {
                skipped++
                continue
            }
            val status = if (iStatus >= 0 && iStatus < cells.size) cells[iStatus] else ""
            if (status.contains("退款") || status.contains("关闭") || status.contains("失败") ||
                status.contains("已撤销") || status.contains("未支付") || status.contains("待付款")) {
                skipped++
                continue
            }
            val flow = if (iFlow >= 0 && iFlow < cells.size) cells[iFlow].trim() else ""
            if (flow.contains("不计收支")) {
                skipped++
                continue
            }
            val isExpense = when {
                flow.contains("支出") -> true
                flow.contains("收入") -> false
                else -> true
            }
            val cents = parseAmountToCents(cells[iAmount])
            val spentAt = parseTime(cells[iTime])
            if (cents == null || cents <= 0L || spentAt == null) {
                skipped++
                continue
            }
            val peer = if (iPeer >= 0 && iPeer < cells.size) cells[iPeer].trim() else ""
            val goods = if (iGoods >= 0 && iGoods < cells.size) cells[iGoods].trim() else ""
            val type = if (iType >= 0 && iType < cells.size) cells[iType].trim() else ""
            val note = listOf(peer, goods).filter { it.isNotBlank() }.joinToString(" · ").take(100)
            entries += ImportedBill(
                amountCents = cents,
                isExpense = isExpense,
                // 微信的「交易类型」只有「商户消费/转账」这类泛化值，类目要靠交易对方与商品名推断
                category = mapCategory(listOf(type, peer, goods).joinToString(" "), isExpense),
                note = note,
                spentAt = spentAt
            )
        }
        if (entries.isEmpty()) {
            return BillImportResult(source, skipped = skipped, error = "没有可导入的收支记录（已跳过 $skipped 条）")
        }
        return BillImportResult(source, entries = entries.sortedByDescending { it.spentAt }, skipped = skipped)
    }

    /** 自动识别 CSV / XLSX（按文件内容签名，不依赖扩展名或 MIME）。 */
    fun parseBytes(bytes: ByteArray): BillImportResult {
        if (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            return parseXlsx(bytes)
        }
        if (bytes.size >= 4 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() &&
            bytes[2] == 0x11.toByte() && bytes[3] == 0xE0.toByte()) {
            return BillImportResult("通用账单", error = "这是旧版 .xls 文件（Excel 97–2003）；请用 Excel 另存为 .xlsx 或 CSV 后再导入")
        }
        return parse(decode(bytes))
    }

    /** 微信 / 支付宝个人账单导出的 XLSX：逐个工作表找表头，找到可导入的收支就返回。 */
    fun parseXlsx(bytes: ByteArray): BillImportResult {
        val sheets = try {
            XlsxTableReader.read(bytes)
        } catch (e: Exception) {
            return BillImportResult("通用账单", error = "读取 XLSX 失败：${e.message ?: "文件损坏或不是表格"}")
        }
        if (sheets.isEmpty()) return BillImportResult("通用账单", error = "这个 XLSX 里没有可读取的工作表")
        var firstError: BillImportResult? = null
        for (sheet in sheets) {
            val result = parseRows(sheet.rows)
            if (result.error == null) return result
            if (firstError == null) firstError = result
        }
        return firstError ?: BillImportResult("通用账单", error = "没有找到微信 / 支付宝账单表头")
    }

    /** 金额单元格 → 分，容忍 ¥ / ￥ / 千分位 / 引号 / 负号 */
    fun parseAmountToCents(raw: String): Long? {
        val cleaned = raw.trim()
            .replace("\"", "")
            .replace("¥", "").replace("￥", "")
            .replace(",", "").replace("，", "")
            .replace("元", "")
            .trim()
        if (cleaned.isEmpty()) return null
        val value = cleaned.toDoubleOrNull() ?: return null
        if (!value.isFinite()) return null
        val cents = Math.round(kotlin.math.abs(value) * 100.0)
        return if (cents > 0) cents else null
    }

    private fun parseTime(raw: String): Long? {
        val text = raw.trim().replace("\"", "")
        if (text.isEmpty()) return null
        for (pattern in TIME_FORMATS) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.CHINA).apply { isLenient = false }.parse(text)
            }.getOrNull()
            if (parsed != null) return parsed.time
        }
        // 有些 Excel 导出的「交易时间」不是文本，而是日期序列号（例如 46376.52）
        val serial = text.toDoubleOrNull()
        if (serial != null && serial > 20000.0 && serial < 100000.0) {
            val millis = runCatching {
                val days = floor(serial).toLong()
                val millisOfDay = ((serial - days) * 86_400_000.0).roundToLong()
                LocalDateTime.of(1899, 12, 30, 0, 0)
                    .plusDays(days).plusNanos(millisOfDay * 1_000_000L)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
            if (millis != null) return millis
        }
        return null
    }

    /** 账单原始类目 → 应用预设类目（识别不了就落「其他」，备注里保留原始信息） */
    fun mapCategory(rawType: String, isExpense: Boolean): String {
        if (!isExpense) return "其他"
        val t = rawType
        return when {
            listOf("餐饮", "美食", "外卖", "咖啡", "食品").any { t.contains(it) } -> "餐饮"
            listOf("学习", "教育", "图书", "书籍", "文具").any { t.contains(it) } -> "学习资料"
            listOf("交通", "出行", "打车", "地铁", "公交", "火车", "机票", "加油").any { t.contains(it) } -> "交通"
            listOf("日用", "百货", "超市", "便利", "生活", "缴费", "话费", "房租", "水电").any { t.contains(it) } -> "日用"
            listOf("娱乐", "电影", "游戏", "数码", "运动", "旅行").any { t.contains(it) } -> "娱乐"
            else -> "其他"
        }
    }

    /** 简易 CSV 行切分：支持双引号包裹、"" 转义 */
    fun splitCsvLine(line: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    sb.append('"'); i++
                }
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> {
                    out += sb.toString(); sb.clear()
                }
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString()
        return out
    }
}
