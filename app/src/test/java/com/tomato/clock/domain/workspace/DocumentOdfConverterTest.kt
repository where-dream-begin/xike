package com.tomato.clock.domain.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentOdfConverterTest {
    private fun zip(content: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("content.xml"))
            z.write(content.toByteArray(Charsets.UTF_8))
            z.closeEntry()
        }
        return out.toByteArray()
    }

    @Test fun odtHeadingsParagraphsListsAndTablesBecomeMarkdown() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?><office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"><office:body><office:text><text:h text:outline-level="1">课程笔记</text:h><text:p>这是正文段落。</text:p><text:list><text:list-item><text:p>第一项</text:p></text:list-item><text:list-item><text:p>第二项</text:p></text:list-item></text:list><table:table><table:table-row><table:table-cell><text:p>姓名</text:p></table:table-cell><table:table-cell><text:p>分数</text:p></table:table-cell></table:table-row><table:table-row><table:table-cell><text:p>小明</text:p></table:table-cell><table:table-cell><text:p>95</text:p></table:table-cell></table:table-row></table:table></office:text></office:body></office:document-content>"""
        val md = DocumentMarkdownConverter.convert(DocumentFormat.ODT, zip(xml), "笔记.odt")
        assertTrue(md.contains("# 课程笔记"))
        assertTrue(md.contains("这是正文段落。"))
        assertTrue(md.contains("- 第一项"))
        assertTrue(md.contains("| 姓名 | 分数 |"))
        assertTrue(md.contains("| 小明 | 95 |"))
    }

    @Test fun odsSheetsBecomeNamedMarkdownTables() {
        val xml = """<?xml version="1.0"?><office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"><office:body><office:spreadsheet><table:table table:name="成绩"><table:table-row><table:table-cell><text:p>姓名</text:p></table:table-cell><table:table-cell><text:p>分数</text:p></table:table-cell></table:table-row><table:table-row><table:table-cell><text:p>小红</text:p></table:table-cell><table:table-cell office:value="99"><text:p>99</text:p></table:table-cell></table:table-row></table:table></office:spreadsheet></office:body></office:document-content>"""
        val md = DocumentMarkdownConverter.odsToMarkdown(zip(xml))
        assertTrue(md.contains("## 成绩"))
        assertTrue(md.contains("| 姓名 | 分数 |"))
    }

    @Test fun odpPagesBecomeMarkdownSections() {
        val url = "urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
        val xml = """<?xml version="1.0"?><office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"><office:body><office:presentation><draw:page draw:name="第一页"><draw:frame><draw:text-box><text:p>标题一</text:p><text:p>要点说明</text:p></draw:text-box></draw:frame></draw:page></office:presentation></office:body></office:document-content>"""
        val md = DocumentMarkdownConverter.odpToMarkdown(zip(xml))
        assertTrue(md.contains("## 第一页"))
        assertTrue(md.contains("标题一"))
        assertTrue(md.contains("要点说明"))
    }

    @Test fun formatDetectorRecognizesOpenDocumentAndPhoneImages() {
        assertEquals(DocumentFormat.ODT, DocumentFormatDetector.detect("a.odt", ""))
        assertEquals(DocumentFormat.ODS, DocumentFormatDetector.detect("a.ods", ""))
        assertEquals(DocumentFormat.ODP, DocumentFormatDetector.detect("a.odp", ""))
        assertEquals(DocumentFormat.IMAGE, DocumentFormatDetector.detect("a.heic", ""))
        assertTrue(DocumentFormatDetector.supportedLabel().contains("ODT"))
    }

    @Test fun onlineResponseParserAcceptsJsonMarkdownAndRejectsGarbage() {
        assertEquals("# hi", OnlineMarkdownConverter.parseMarkdown("{\"markdown\":\"# hi\",\"title\":\"x\"}"))
        assertEquals(null, OnlineMarkdownConverter.parseMarkdown("not json"))
        assertEquals(null, OnlineMarkdownConverter.parseMarkdown("{\"markdown\":\"   \"}"))
    }
}
