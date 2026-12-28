package com.tomato.clock.domain.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentMarkdownConverterTest {

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            entries.forEach { (name, text) ->
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun detectsFormatByExtensionAndMime() {
        assertEquals(DocumentFormat.DOCX, DocumentFormatDetector.detect("复习.docx", ""))
        assertEquals(DocumentFormat.PPTX, DocumentFormatDetector.detect("x", "application/vnd.openxmlformats-officedocument.presentationml.presentation"))
        assertEquals(DocumentFormat.PDF, DocumentFormatDetector.detect("paper.pdf", "worse/mime"))
        assertEquals(DocumentFormat.IMAGE, DocumentFormatDetector.detect("scan.jpg", "application/octet-stream"))
        assertEquals(DocumentFormat.UNKNOWN, DocumentFormatDetector.detect("archive.zip", "application/zip"))
    }

    @Test
    fun docxKeepsHeadingParagraphsAndTables() {
        val bytes = zip(
            "word/document.xml" to """
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>第一章 导数</w:t></w:r></w:p>
                <w:p><w:r><w:t>函数在某点的切线斜率。</w:t></w:r></w:p>
                <w:tbl><w:tr><w:tc><w:p><w:r><w:t>概念</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>说明</w:t></w:r></w:p></w:tc></w:tr>
                <w:tr><w:tc><w:p><w:r><w:t>导数</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>瞬时变化率</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                </w:body></w:document>
            """.trimIndent()
        )
        val md = DocumentMarkdownConverter.docxToMarkdown(bytes)
        assertTrue(md.contains("# 第一章 导数"))
        assertTrue(md.contains("函数在某点的切线斜率"))
        assertTrue(md.contains("| 概念 | 说明 |"))
        assertTrue(md.contains("| 导数 | 瞬时变化率 |"))
    }

    @Test
    fun pptxExtractsSlidesInOrderAndNotes() {
        val slide = { title: String, body: String ->
            "<p:sld xmlns:p=\"uri:p\" xmlns:a=\"uri:a\"><p:cSld><p:spTree><p:sp><p:txBody>" +
                "<a:p><a:r><a:t>$title</a:t></a:r></a:p><a:p><a:r><a:t>$body</a:t></a:r></a:p>" +
                "</p:txBody></p:sp></p:spTree></p:cSld></p:sld>"
        }
        val bytes = zip(
            "ppt/slides/slide2.xml" to slide("第二页", "要点二"),
            "ppt/slides/slide1.xml" to slide("第一页", "要点一"),
            "ppt/notesSlides/notesSlide1.xml" to "<p:notes xmlns:a=\"uri:a\"><a:p><a:r><a:t>老师备注</a:t></a:r></a:p></p:notes>"
        )
        val md = DocumentMarkdownConverter.pptxToMarkdown(bytes)
        assertTrue(md.indexOf("第一页") < md.indexOf("第二页"))
        assertTrue(md.contains("## 第 1 页"))
        assertTrue(md.contains("要点二"))
        assertTrue(md.contains("老师备注"))
    }

    @Test
    fun xlsxTurnsSharedStringsIntoMarkdownTable() {
        val bytes = zip(
            "xl/sharedStrings.xml" to "<sst><si><t>姓名</t></si><si><t>分数</t></si><si><t>小明</t></si></sst>",
            "xl/workbook.xml" to "<workbook xmlns:r=\"uri:r\"><sheets><sheet name=\"成绩\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships><Relationship Id=\"rId1\" Type=\"x\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
            "xl/worksheets/sheet1.xml" to "<worksheet><sheetData>" +
                "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c></row>" +
                "<row r=\"2\"><c r=\"A2\" t=\"s\"><v>2</v></c><c r=\"B2\"><v>90</v></c></row>" +
                "</sheetData></worksheet>"
        )
        val md = DocumentMarkdownConverter.xlsxToMarkdown(bytes)
        assertTrue(md.contains("## 成绩"))
        assertTrue("md=$md", md.contains("| 姓名 | 分数 |"))
        assertTrue(md.contains("| 小明 | 90 |"))
    }

    @Test
    fun htmlCsvAndEpubBecomeMarkdown() {
        val html = DocumentMarkdownConverter.htmlToMarkdown("<h2>标题</h2><p>正文 &amp; 说明</p><ul><li>第一点</li></ul>")
        assertTrue(html.contains("## 标题"))
        assertTrue(html.contains("正文 & 说明"))
        assertTrue(html.contains("- 第一点"))

        val csv = DocumentMarkdownConverter.csvToMarkdown("name,note\n小明,\"a,b\"\n")
        assertTrue(csv.contains("| name | note |"))
        assertTrue(csv.contains("| 小明 | a,b |"))

        val epub = zip(
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path=\"OEBPS/content.opf\"/></rootfiles></container>",
            "OEBPS/content.opf" to "<package><manifest><item id=\"c1\" href=\"c1.xhtml\"/></manifest><spine><itemref idref=\"c1\"/></spine></package>",
            "OEBPS/c1.xhtml" to "<html><body><h1>第一章</h1><p>电子书内容</p></body></html>"
        )
        val em = DocumentMarkdownConverter.epubToMarkdown(epub)
        assertTrue(em.contains("# 第一章"))
        assertTrue(em.contains("电子书内容"))
    }

    @Test
    fun textDecodingHandlesUtf16AndGbk() {
        assertEquals("你好", DocumentMarkdownConverter.decodeText("你好".toByteArray(Charsets.UTF_16LE).let { byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + it }))
        assertEquals("学习资料", DocumentMarkdownConverter.decodeText("学习资料".toByteArray(java.nio.charset.Charset.forName("GB18030"))))
    }
}
