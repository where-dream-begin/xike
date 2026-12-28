package com.tomato.clock.domain.budget

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** 0.4.6：只读取 XLSX 的单元格值（不依赖 Android / 第三方库），供账单导入与测试复用。 */
object XlsxTableReader {
    data class Sheet(val name: String, val rows: List<List<String>>)

    fun read(bytes: ByteArray): List<Sheet> {
        val entries = zipEntries(bytes)
        val shared = entries["xl/sharedStrings.xml"]?.let { data ->
            val d = parseXml(data)
            elements(d, "si").map { si ->
                val parts = ArrayList<String>()
                val stack = ArrayDeque<Node>()
                var c = si.firstChild
                while (c != null) { stack.addLast(c); c = c.nextSibling }
                while (stack.isNotEmpty()) {
                    val n = stack.removeLast()
                    if (n is Element && localName(n) == "t") parts += n.textContent ?: ""
                    var k = n.lastChild
                    while (k != null) { stack.addLast(k); k = k.previousSibling }
                }
                parts.joinToString("")
            }
        }.orEmpty()
        val workbook = entries["xl/workbook.xml"]?.let { parseXml(it) }
        val rels = entries["xl/_rels/workbook.xml.rels"]?.let { parseXml(it) }
        val relTargets = HashMap<String, String>()
        rels?.let { d -> elements(d, "Relationship").forEach { e -> relTargets[e.getAttribute("Id")] = e.getAttribute("Target") } }
        val sheetDefs = workbook?.let { d ->
            elements(d, "sheet").map { e ->
                val name = e.getAttribute("name").ifBlank { "Sheet" }
                val rid = e.getAttribute("r:id").ifBlank { e.getAttribute("id") }
                name to normalizeTarget(relTargets[rid].orEmpty())
            }
        }.orEmpty()
        val fallbackKeys = entries.keys.filter { Regex("xl/worksheets/sheet\\d+\\.xml").matches(it) }
            .sortedBy { Regex("sheet(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
        val out = ArrayList<Sheet>()
        val seen = HashSet<String>()
        sheetDefs.forEachIndexed { i, pair ->
            val (name, path) = pair
            val key = path.takeIf { entries.containsKey(it) } ?: fallbackKeys.getOrNull(i) ?: return@forEachIndexed
            if (!seen.add(key)) return@forEachIndexed
            out += Sheet(name.ifBlank { "Sheet${i + 1}" }, readSheet(entries[key]!!, shared))
        }
        fallbackKeys.forEachIndexed { i, key ->
            if (!seen.add(key)) return@forEachIndexed
            out += Sheet("Sheet${i + 1}", readSheet(entries[key]!!, shared))
        }
        return out
    }

    private fun normalizeTarget(target: String): String = when {
        target.startsWith("/") -> target.removePrefix("/")
        target.startsWith("xl/") -> target
        target.isNotBlank() -> "xl/" + target.removePrefix("./")
        else -> ""
    }

    private fun readSheet(data: ByteArray, shared: List<String>): List<List<String>> {
        val doc = parseXml(data)
        val out = ArrayList<List<String>>()
        elements(doc, "row").forEach { row ->
            val cells = sortedMapOf<Int, String>()
            var next = 0
            childElements(row).filter { localName(it) == "c" }.forEach { c ->
                val col = columnIndex(c.getAttribute("r")).let { if (c.getAttribute("r").isBlank()) next else it }
                next = maxOf(next, col + 1)
                val type = c.getAttribute("t").lowercase()
                val value = when (type) {
                    "s" -> elements(c, "v").firstOrNull()?.textContent?.trim()?.toIntOrNull()?.let { shared.getOrNull(it) }.orEmpty()
                    "inlinestr" -> elements(c, "t").joinToString("") { it.textContent ?: "" }
                    "b" -> if (elements(c, "v").firstOrNull()?.textContent?.trim() == "1") "TRUE" else "FALSE"
                    else -> elements(c, "v").firstOrNull()?.textContent?.trim().orEmpty()
                }.trim()
                if (value.isNotEmpty()) cells[col] = value
            }
            if (cells.isNotEmpty()) {
                val width = (cells.lastKey() + 1).coerceAtLeast(1)
                out += (0 until width).map { cells[it].orEmpty() }
            }
        }
        return out
    }

    private fun columnIndex(ref: String): Int {
        var n = 0
        for (c in ref) {
            if (c in 'A'..'Z') n = n * 26 + (c - 'A' + 1) else if (c in 'a'..'z') n = n * 26 + (c - 'a' + 1) else break
        }
        return (n - 1).coerceAtLeast(0)
    }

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

    private fun localName(n: Node): String = (n.localName ?: n.nodeName.orEmpty()).substringAfter(':')

    private fun childElements(parent: Element): List<Element> {
        val out = ArrayList<Element>()
        var c = parent.firstChild
        while (c != null) { if (c is Element) out += c; c = c.nextSibling }
        return out
    }

    private fun elements(doc: Document, name: String): List<Element> = elements(doc.documentElement, name)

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
