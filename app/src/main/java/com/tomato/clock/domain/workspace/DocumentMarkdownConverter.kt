package com.tomato.clock.domain.workspace

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

enum class DocumentFormat(val label: String) {
    MARKDOWN("Markdown"), TEXT("文本"), HTML("HTML"), RTF("RTF"),
    DOCX("Word"), PPTX("幻灯片"), XLSX("表格"), EPUB("EPUB"), PDF("PDF"),
    IMAGE("图片"), AUDIO("音频"), VIDEO("视频"), CSV("CSV"), JSON("JSON"), XML("XML"), ODT("OpenDocument 文本"), ODS("OpenDocument 表格"), ODP("OpenDocument 演示"), UNKNOWN("未知")
}

object DocumentFormatDetector {
    fun detect(name: String, mime: String): DocumentFormat {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val m = mime.lowercase(Locale.ROOT)
        return when {
            m.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif", "avif") -> DocumentFormat.IMAGE
            m.startsWith("audio/") || ext in setOf("mp3", "wav", "m4a", "aac", "ogg", "oga", "opus", "flac", "amr", "aiff") -> DocumentFormat.AUDIO
            m.startsWith("video/") || ext in setOf("mp4", "mov", "m4v", "mkv", "webm", "avi", "3gp", "ts", "flv") -> DocumentFormat.VIDEO
            ext == "pdf" || m == "application/pdf" -> DocumentFormat.PDF
            ext in setOf("docx", "docm") || m.contains("wordprocessingml") -> DocumentFormat.DOCX
            ext in setOf("pptx", "pptm", "ppsx") || m.contains("presentationml") -> DocumentFormat.PPTX
            ext in setOf("xlsx", "xlsm") || m.contains("spreadsheetml") -> DocumentFormat.XLSX
            ext == "epub" || m == "application/epub+zip" -> DocumentFormat.EPUB
            ext == "odt" || m == "application/vnd.oasis.opendocument.text" -> DocumentFormat.ODT
            ext == "ods" || m == "application/vnd.oasis.opendocument.spreadsheet" -> DocumentFormat.ODS
            ext == "odp" || m == "application/vnd.oasis.opendocument.presentation" -> DocumentFormat.ODP
            ext == "rtf" || m == "application/rtf" || m == "text/rtf" -> DocumentFormat.RTF
            ext in setOf("html", "htm", "xhtml") || m == "text/html" -> DocumentFormat.HTML
            ext == "csv" || m == "text/csv" -> DocumentFormat.CSV
            ext == "json" || m == "application/json" -> DocumentFormat.JSON
            ext == "xml" || m == "text/xml" || m == "application/xml" -> DocumentFormat.XML
            ext in setOf("md", "markdown") || m == "text/markdown" -> DocumentFormat.MARKDOWN
            ext in setOf("txt", "log", "srt", "vtt") || m.startsWith("text/") -> DocumentFormat.TEXT
            else -> DocumentFormat.UNKNOWN
        }
    }

    fun supportedLabel(): String =
        "TXT / MD / CSV / JSON / XML / HTML / RTF / EPUB / DOCX / PPTX / XLSX / ODT / ODS / ODP / PDF / 图片 / 音频 / 视频（音频视频需支持该模态的模型）"
}

/**
 * 0.4.4 文档中间层：各类源文档先按格式提取并统一转为 Markdown，再交给 AI / 检索。
 * 纯 JVM 代码（不依赖 Android），可直接做单测。
 */
object DocumentMarkdownConverter {

    fun convert(format: DocumentFormat, bytes: ByteArray, fileName: String): String {
        val body = when (format) {
            DocumentFormat.MARKDOWN -> decodeText(bytes)
            DocumentFormat.TEXT -> decodeText(bytes)
            DocumentFormat.HTML -> htmlToMarkdown(decodeText(bytes))
            DocumentFormat.RTF -> rtfToMarkdown(decodeText(bytes))
            DocumentFormat.DOCX -> docxToMarkdown(bytes)
            DocumentFormat.PPTX -> pptxToMarkdown(bytes)
            DocumentFormat.XLSX -> xlsxToMarkdown(bytes)
            DocumentFormat.EPUB -> epubToMarkdown(bytes)
            DocumentFormat.ODT -> odtToMarkdown(bytes)
            DocumentFormat.ODS -> odsToMarkdown(bytes)
            DocumentFormat.ODP -> odpToMarkdown(bytes)
            DocumentFormat.CSV -> csvToMarkdown(decodeText(bytes))
            DocumentFormat.JSON -> fenced(decodeText(bytes), "json")
            DocumentFormat.XML -> fenced(decodeText(bytes), "xml")
            DocumentFormat.IMAGE, DocumentFormat.PDF, DocumentFormat.AUDIO, DocumentFormat.VIDEO -> ""
            DocumentFormat.UNKNOWN -> error("暂不支持该类型，请上传 " + DocumentFormatDetector.supportedLabel())
        }.trim()
        require(body.isNotEmpty()) { "文档里没有可提取的文字" }
        // 明确标注中间格式，用户能在 todospace 看出这是转换后的 Markdown 正文
        return "> 已转换为 Markdown · 源格式：${format.label} · 来源：$fileName\n\n$body"
    }

    fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        val bad = utf8.count { it == '\uFFFD' }
        if (bad > 0 && bad * 200 > utf8.length) {
            runCatching { return String(bytes, Charset.forName("GB18030")) }
        }
        return utf8
    }

    private fun fenced(text: String, lang: String): String {
        val fence = if (text.contains("```")) "~~~~" else "```"
        return fence + lang + "\n" + text.trim() + "\n" + fence
    }

    // ------------------------------------------------------------------
    // CSV → Markdown 表格
    // ------------------------------------------------------------------

    fun csvToMarkdown(text: String): String {
        val rows = parseCsv(text)
        if (rows.isEmpty()) error("CSV 内容为空")
        val width = rows.maxOf { it.size }.coerceAtLeast(1)
        val norm = rows.map { r -> (0 until width).map { r.getOrElse(it) { "" } } }
        val header = norm.first()
        val sb = StringBuilder()
        sb.append("| ").append(header.joinToString(" | ") { mdCell(it) }).append(" |\n")
        sb.append("| ").append(List(width) { "---" }.joinToString(" | ")).append(" |\n")
        norm.drop(1).forEach { r -> sb.append("| ").append(r.joinToString(" | ") { mdCell(it) }).append(" |\n") }
        return sb.toString().trim()
    }

    private fun mdCell(s: String): String = s.replace("\\", "\\\\").replace("|", "\\|").replace("\r", "").replace("\n", "<br>").trim()

    private fun parseCsv(text: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                } else cell.append(c)
            } else when (c) {
                '"' -> quoted = true
                ',' -> { row.add(cell.toString()); cell.setLength(0) }
                '\r' -> Unit
                '\n' -> { row.add(cell.toString()); cell.setLength(0); out.add(row); row = ArrayList() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); out.add(row) }
        return out.filter { r -> r.any { it.isNotBlank() } }
    }

    // ------------------------------------------------------------------
    // HTML / EPUB → Markdown
    // ------------------------------------------------------------------

    fun htmlToMarkdown(html: String): String {
        var s = html.replace(Regex("(?is)<!--.*?-->"), "")
            .replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), "")
        s = s.replace(Regex("(?is)<h([1-6])[^>]*>(.*?)</h\\1>"), { m ->
            "\n\n" + "#".repeat(m.groupValues[1].toInt()) + " " + stripHtml(m.groupValues[2]) + "\n\n"
        })
        s = s.replace(Regex("(?is)<a\\s+[^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>"), { m ->
            "[" + stripHtml(m.groupValues[2]) + "](" + m.groupValues[1] + ")"
        })
        s = s.replace(Regex("(?is)<li[^>]*>"), "\n- ").replace(Regex("(?is)</li>"), "")
        s = s.replace(Regex("(?is)<br\\s*/?>"), "\n")
            .replace(Regex("(?is)</?(p|div|section|article|table|thead|tbody|tr|blockquote|pre|ul|ol)[^>]*>"), "\n")
            .replace(Regex("(?is)</?(td|th)[^>]*>"), " | ")
        s = stripHtml(s)
        val lines = s.lines().map { it.replace(Regex("[ \\t]+"), " ").trim() }
        return lines.joinToString("\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private fun stripHtml(s: String): String =
        decodeEntities(s.replace(Regex("(?is)<[^>]+>"), ""))

    private fun decodeEntities(s: String): String {
        var out = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        out = Regex("&#x([0-9a-fA-F]+);").replace(out) { m ->
            runCatching { String(Character.toChars(m.groupValues[1].toInt(16))) }.getOrDefault(m.value)
        }
        return Regex("&#(\\d+);").replace(out) { m ->
            runCatching { String(Character.toChars(m.groupValues[1].toInt())) }.getOrDefault(m.value)
        }
    }

    fun rtfToMarkdown(rtf: String): String {
        var s = rtf.replace(Regex("(?s)\\{\\\\*\\\\[^{}]*\\}"), "")
            .replace(Regex("\\\\'([0-9a-fA-F]{2})"), "")
            .replace(Regex("\\\\u(-?\\d+)\\??"), { m ->
                val cp = m.groupValues[1].toIntOrNull() ?: 63
                runCatching { String(Character.toChars(if (cp < 0) cp + 65536 else cp)) }.getOrDefault("")
            })
            .replace(Regex("\\\\par[d]?\\b"), "\n")
            .replace(Regex("\\\\line\\b"), "\n")
            .replace(Regex("\\\\tab\\b"), "\t")
            .replace(Regex("\\\\[a-zA-Z]+-?\\d* ?"), "")
            .replace("{", "").replace("}", "")
        s = s.lines().joinToString("\n") { it.trim() }
        return s.replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    fun epubToMarkdown(bytes: ByteArray): String {
        val entries = zipEntries(bytes)
        val container = entries.entries.firstOrNull { it.key == "META-INF/container.xml" }?.value
        val opfPath = container?.let { String(it, Charsets.UTF_8) }?.let { xml ->
            Regex("full-path\\s*=\\s*[\"']([^\"']+)[\"']").find(xml)?.groupValues?.get(1)
        }
        val chunks = ArrayList<String>()
        if (opfPath != null && entries.containsKey(opfPath)) {
            val opf = parseXml(entries[opfPath]!!)
            val base = opfPath.substringBeforeLast('/', "")
            val manifest = LinkedHashMap<String, String>()
            elements(opf, "item").forEach { e ->
                val id = e.getAttribute("id"); val href = e.getAttribute("href")
                if (id.isNotBlank() && href.isNotBlank()) manifest[id] = href
            }
            val order = elements(opf, "itemref").mapNotNull { it.getAttribute("idref") }
            order.forEach { id ->
                val href = manifest[id] ?: return@forEach
                val path = normalizePath(if (base.isBlank()) href else "$base/$href")
                val data = entries[path] ?: return@forEach
                val md = htmlToMarkdown(String(data, Charsets.UTF_8))
                if (md.isNotBlank()) chunks += md
            }
        }
        if (chunks.isEmpty()) {
            entries.filter { (k, _) -> k.endsWith(".xhtml", true) || k.endsWith(".html", true) || k.endsWith(".htm", true) }
                .toSortedMap().forEach { (_, v) ->
                    val md = htmlToMarkdown(String(v, Charsets.UTF_8))
                    if (md.isNotBlank()) chunks += md
                }
        }
        if (chunks.isEmpty()) error("EPUB 中没有可读取的章节文本")
        return chunks.joinToString("\n\n---\n\n")
    }

    // ------------------------------------------------------------------
    // ODT / ODS / ODP → Markdown（0.4.7：免费本地兜底，不需要上传第三方）
    // ------------------------------------------------------------------

    private fun attrLocal(el: Element, name: String): String {
        val attrs = el.attributes
        for (i in 0 until attrs.length) {
            val a = attrs.item(i)
            if (localName(a) == name) return a.nodeValue.orEmpty()
        }
        return ""
    }

    fun odtToMarkdown(bytes: ByteArray): String {
        val doc = parseXml(zipEntries(bytes)["content.xml"] ?: error("ODT 缺少 content.xml"))
        val blocks = ArrayList<String>()
        appendOdfBlocks(doc.documentElement, blocks)
        if (blocks.isEmpty()) error("ODT 中没有可读取的正文")
        return blocks.joinToString("\n\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private fun appendOdfBlocks(parent: Element, blocks: MutableList<String>) {
        childElements(parent).forEach { el ->
            when (localName(el)) {
                "h" -> {
                    val text = el.textContent.orEmpty().trim()
                    if (text.isNotBlank()) {
                        val lvl = attrLocal(el, "outline-level").toIntOrNull()?.coerceIn(1, 6) ?: 1
                        blocks += "#".repeat(lvl) + " " + text
                    }
                }
                "p" -> {
                    val text = el.textContent.orEmpty().trim()
                    if (text.isNotBlank()) blocks += text
                }
                "list" -> {
                    val text = odfList(el, 0)
                    if (text.isNotBlank()) blocks += text
                }
                "table" -> odfTable(el)?.let { blocks += it }
                "tracked-changes", "sequence-decls", "user-field-decls", "variable-decls", "forms", "event-listeners" -> Unit
                else -> appendOdfBlocks(el, blocks)
            }
        }
    }

    private fun odfList(list: Element, depth: Int): String {
        val lines = ArrayList<String>()
        childElements(list).filter { localName(it) == "list-item" }.forEach { item ->
            childElements(item).forEach { child ->
                when (localName(child)) {
                    "p", "h" -> {
                        val text = child.textContent.orEmpty().trim()
                        if (text.isNotBlank()) lines += "  ".repeat(depth.coerceAtMost(3)) + "- " + text
                    }
                    "list" -> {
                        val nested = odfList(child, depth + 1)
                        if (nested.isNotBlank()) lines += nested
                    }
                }
            }
        }
        return lines.joinToString("\n")
    }

    private fun odfTable(tbl: Element): String? {
        val rows = elements(tbl, "table-row")
        val data = rows.map { tr ->
            childElements(tr).filter { localName(it) == "table-cell" || localName(it) == "covered-table-cell" }.map { cell ->
                val text = elements(cell, "p").joinToString(" ") { it.textContent.orEmpty().trim() }.trim()
                text.ifBlank { attrLocal(cell, "value").ifBlank { attrLocal(cell, "string-value") } }.replace("\n", " ")
            }
        }.filter { row -> row.any { it.isNotBlank() } }.take(2000)
        if (data.isEmpty()) return null
        val width = data.maxOf { it.size }.coerceAtLeast(1).coerceAtMost(80)
        val sb = StringBuilder()
        data.forEachIndexed { idx, cells ->
            val padded = (0 until width).map { cells.getOrElse(it) { "" }.take(300) }
            sb.append("| ").append(padded.joinToString(" | ") { mdCell(it) }).append(" |\n")
            if (idx == 0) sb.append("| ").append(List(width) { "---" }.joinToString(" | ")).append(" |\n")
        }
        return sb.toString().trim()
    }

    fun odsToMarkdown(bytes: ByteArray): String {
        val doc = parseXml(zipEntries(bytes)["content.xml"] ?: error("ODS 缺少 content.xml"))
        val sheets = elements(doc, "table")
        val out = StringBuilder()
        sheets.forEachIndexed { i, table ->
            val md = odfTable(table) ?: return@forEachIndexed
            val name = attrLocal(table, "name").ifBlank { "工作表 ${i + 1}" }
            out.append("## ").append(name).append("\n\n").append(md).append("\n\n")
        }
        if (out.isBlank()) error("ODS 中没有可读取的单元格")
        return out.toString().trim()
    }

    fun odpToMarkdown(bytes: ByteArray): String {
        val doc = parseXml(zipEntries(bytes)["content.xml"] ?: error("ODP 缺少 content.xml"))
        val pages = elements(doc, "page")
        if (pages.isEmpty()) error("ODP 中没有可读取的幻灯片")
        val out = StringBuilder()
        pages.forEachIndexed { i, page ->
            val name = attrLocal(page, "name").ifBlank { "第 ${i + 1} 页" }
            val paras = elements(page, "p").map { it.textContent.orEmpty().trim() }.filter { it.isNotBlank() }
            out.append("## ").append(name).append("\n\n")
            if (paras.isEmpty()) out.append("（空白页）") else out.append(paras.joinToString("\n\n"))
            out.append("\n\n")
        }
        return out.toString().trim()
    }

    private fun normalizePath(path: String): String {
        val stack = ArrayList<String>()
        path.split('/').forEach { part ->
            when (part) { "", "." -> Unit; ".." -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex); else -> stack.add(part) }
        }
        return stack.joinToString("/")
    }

    // ------------------------------------------------------------------
    // DOCX → Markdown
    // ------------------------------------------------------------------

    fun docxToMarkdown(bytes: ByteArray): String {
        val entries = zipEntries(bytes)
        val docBytes = entries["word/document.xml"] ?: error("DOCX 缺少 word/document.xml")
        val doc = parseXml(docBytes)
        val body = elements(doc, "body").firstOrNull() ?: doc.documentElement ?: error("DOCX 正文缺失")
        val blocks = ArrayList<String>()
        appendDocxBlockChildren(body, blocks)
        if (blocks.isEmpty()) error("DOCX 中没有可读取的正文")
        return blocks.joinToString("\n\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private fun appendDocxBlockChildren(parent: Element, blocks: MutableList<String>) {
        childElements(parent).forEach { el ->
            when (localName(el)) {
                "p" -> {
                    val text = docxParagraph(el).trim()
                    if (text.isNotBlank()) {
                        val style = elements(el, "pStyle").firstOrNull()?.getAttribute("w:val")
                            ?.ifBlank { elements(el, "pStyle").firstOrNull()?.getAttribute("val") }.orEmpty()
                        val level = headingLevel(style)
                        val hasNumber = elements(el, "numPr").isNotEmpty()
                        val out = when {
                            level > 0 -> "#".repeat(level.coerceIn(1, 6)) + " " + text
                            hasNumber -> "- " + text
                            else -> text
                        }
                        blocks += out
                    }
                }
                "tbl" -> docxTable(el)?.let { blocks += it }
                "sdt", "sdtContent", "tc" -> appendDocxBlockChildren(el, blocks)
            }
        }
    }

    private fun headingLevel(style: String): Int {
        if (style.isBlank()) return 0
        val m = Regex("(?:heading|标题)[ _-]?(\\d)", RegexOption.IGNORE_CASE).find(style) ?: return 0
        return m.groupValues[1].toIntOrNull() ?: 0
    }

    private fun docxParagraph(el: Element): String {
        val sb = StringBuilder()
        fun walk(n: Node) {
            if (n is Element) {
                when (localName(n)) {
                    "t" -> sb.append(n.textContent ?: "")
                    "tab" -> sb.append('\t')
                    "br", "cr" -> sb.append('\n')
                    "delText", "instrText" -> return
                }
            }
            var c = n.firstChild
            while (c != null) { walk(c); c = c.nextSibling }
        }
        walk(el)
        return sb.toString()
    }

    private fun docxTable(tbl: Element): String? {
        val rows = childElements(tbl).filter { localName(it) == "tr" }
        if (rows.isEmpty()) return null
        val data = rows.map { tr ->
            childElements(tr).filter { localName(it) == "tc" }.map { tc ->
                elements(tc, "p").joinToString(" ") { docxParagraph(it).trim() }.trim().ifBlank { " " }
            }
        }.filter { it.isNotEmpty() }
        if (data.isEmpty()) return null
        val width = data.maxOf { it.size }.coerceAtLeast(1)
        val sb = StringBuilder()
        data.forEachIndexed { idx, cells ->
            val padded = (0 until width).map { cells.getOrElse(it) { "" } }
            sb.append("| ").append(padded.joinToString(" | ") { mdCell(it) }).append(" |\n")
            if (idx == 0) sb.append("| ").append(List(width) { "---" }.joinToString(" | ")).append(" |\n")
        }
        return sb.toString().trim()
    }

    // ------------------------------------------------------------------
    // PPTX → Markdown
    // ------------------------------------------------------------------

    fun pptxToMarkdown(bytes: ByteArray): String {
        val entries = zipEntries(bytes)
        val slideKeys = entries.keys.filter { Regex("ppt/slides/slide\\d+\\.xml").matches(it) }
            .sortedBy { Regex("slide(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
        if (slideKeys.isEmpty()) error("PPTX 中没有找到幻灯片")
        val out = ArrayList<String>()
        slideKeys.forEachIndexed { idx, key ->
            val doc = parseXml(entries[key]!!)
            val paras = elements(doc, "p").map { p -> elements(p, "t").joinToString("") { it.textContent ?: "" }.trim() }
                .filter { it.isNotBlank() }.distinct()
            val sb = StringBuilder("## 第 ${idx + 1} 页")
            if (paras.isNotEmpty()) {
                sb.append("\n\n### ").append(paras.first()).append("\n")
                if (paras.size > 1) sb.append("\n").append(paras.drop(1).joinToString("\n") { "- $it" }).append("\n")
            }
            val n = Regex("slide(\\d+)").find(key)?.groupValues?.get(1)
            val noteKey = "ppt/notesSlides/notesSlide$n.xml"
            val notesBytes = entries[noteKey]
            if (notesBytes != null) {
                val nd = parseXml(notesBytes)
                val note = elements(nd, "t").mapNotNull { it.textContent?.trim() }.filter { it.isNotBlank() && it.toIntOrNull() == null }
                    .distinct().joinToString(" ")
                if (note.isNotBlank()) sb.append("\n> 备注：").append(note).append("\n")
            }
            out += sb.toString().trim()
        }
        return out.joinToString("\n\n---\n\n")
    }

    // ------------------------------------------------------------------
    // XLSX → Markdown 表格
    // ------------------------------------------------------------------

    fun xlsxToMarkdown(bytes: ByteArray): String {
        val entries = zipEntries(bytes)
        val shared = entries["xl/sharedStrings.xml"]?.let { data ->
            parseXml(data).let { d -> elements(d, "si").map { e -> elements(e, "t").joinToString("") { it.textContent ?: "" } } }
        }.orEmpty()
        val workbook = entries["xl/workbook.xml"]?.let { parseXml(it) }
        val rels = entries["xl/_rels/workbook.xml.rels"]?.let { parseXml(it) }
        val relTargets = HashMap<String, String>()
        rels?.let { d -> elements(d, "Relationship").forEach { e -> relTargets[e.getAttribute("Id")] = e.getAttribute("Target") } }
        val sheets = workbook?.let { d ->
            elements(d, "sheet").map { e ->
                val name = e.getAttribute("name").ifBlank { "Sheet" }
                val rid = e.getAttribute("r:id").ifBlank { e.getAttribute("id") }
                val target = relTargets[rid].orEmpty()
                val normalized = when {
                    target.startsWith("/") -> target.removePrefix("/")
                    target.startsWith("xl/") -> target
                    target.isNotBlank() -> "xl/" + target.removePrefix("./")
                    else -> ""
                }
                name to normalized
            }
        }.orEmpty()
        val sheetKeys = entries.keys.filter { Regex("xl/worksheets/sheet\\d+\\.xml").matches(it) }
            .sortedBy { Regex("sheet(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
        val out = ArrayList<String>()
        val count = maxOf(sheets.size, sheetKeys.size)
        for (i in 0 until count) {
            val (name, path) = sheets.getOrNull(i) ?: ("工作表 ${i + 1}" to "")
            val key = path.takeIf { entries.containsKey(it) } ?: sheetKeys.getOrNull(i) ?: continue
            val md = xlsxSheet(entries[key]!!, shared)
            if (md.isNotBlank()) out += "## $name\n\n$md"
            else out += "## $name\n\n（空工作表）"
        }
        if (out.isEmpty()) error("XLSX 中没有可读取的工作表")
        return out.joinToString("\n\n")
    }

    private fun xlsxSheet(data: ByteArray, shared: List<String>): String {
        val doc = parseXml(data)
        val rows = elements(doc, "row").map { row ->
            val cells = HashMap<Int, String>()
            childElements(row).filter { localName(it) == "c" }.forEach { c ->
                val ref = c.getAttribute("r")
                val col = columnIndex(ref)
                val t = c.getAttribute("t")
                val value = when (t) {
                    "s" -> elements(c, "v").firstOrNull()?.textContent?.trim()?.toIntOrNull()?.let { shared.getOrNull(it) }.orEmpty()
                    "inlineStr" -> elements(c, "t").joinToString("") { it.textContent ?: "" }
                    "b" -> if (elements(c, "v").firstOrNull()?.textContent?.trim() == "1") "TRUE" else "FALSE"
                    else -> elements(c, "v").firstOrNull()?.textContent?.trim().orEmpty()
                }
                if (value.isNotBlank()) cells[col] = value
            }
            cells
        }.filter { it.isNotEmpty() }
        if (rows.isEmpty()) return ""
        val width = rows.maxOf { (it.keys.maxOrNull() ?: 0) + 1 }.coerceAtLeast(1)
        val sb = StringBuilder()
        rows.forEachIndexed { rowIdx, cells ->
            sb.append("| ").append((0 until width).joinToString(" | ") { mdCell(cells[it].orEmpty()) }).append(" |\n")
            if (rowIdx == 0) sb.append("| ").append(List(width) { "---" }.joinToString(" | ")).append(" |\n")
        }
        return sb.toString().trim()
    }

    private fun columnIndex(ref: String): Int {
        var n = 0
        for (c in ref) {
            if (c in 'A'..'Z') n = n * 26 + (c - 'A' + 1)
            else if (c in 'a'..'z') n = n * 26 + (c - 'a' + 1)
            else break
        }
        return (n - 1).coerceAtLeast(0)
    }

    // ------------------------------------------------------------------
    // common XML helpers
    // ------------------------------------------------------------------

    private fun parseXml(bytes: ByteArray): Document {
        val f = DocumentBuilderFactory.newInstance()
        runCatching { f.isNamespaceAware = false }
        runCatching { f.isExpandEntityReferences = false }
        runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { f.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { f.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        val b = f.newDocumentBuilder()
        runCatching { b.setEntityResolver { _, _ -> InputSource(StringReader("")) } }
        return b.parse(ByteArrayInputStream(bytes))
    }

    private fun localName(n: Node): String =
        (n.localName ?: n.nodeName.orEmpty()).substringAfter(':')

    private fun childElements(parent: Element): List<Element> {
        val out = ArrayList<Element>()
        var c = parent.firstChild
        while (c != null) { if (c is Element) out += c; c = c.nextSibling }
        return out
    }

    private fun elements(doc: Document, name: String): List<Element> =
        elements(doc.documentElement, name)

    private fun elements(root: Element, name: String): List<Element> {
        val out = ArrayList<Element>()
        val stack = ArrayDeque<Element>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val e = stack.removeLast()
            if (localName(e) == name) out += e
            var c = e.lastChild
            while (c != null) { if (c is Element) stack.addLast(c); c = c.previousSibling }
        }
        return out
    }

    private fun zipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory) out[e.name] = z.readBytes()
            }
        }
        return out
    }
}
