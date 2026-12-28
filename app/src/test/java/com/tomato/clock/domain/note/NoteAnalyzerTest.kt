package com.tomato.clock.domain.note

import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.FakeAiClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 012 T7：NoteAnalyzer vision 请求 + §4.2 校验分支（spec §6 用例 ≥5） */
class NoteAnalyzerTest {

    private val fake = FakeAiClient().apply { imageInputSupported = true }
    private val analyzer = NoteAnalyzer(fake)

    private fun validJson(): JsonObject = buildJsonObject {
        put("summary", "笔记概括")
        put("topics", buildJsonArray {
            add(JsonPrimitive("要点1"))
            add(JsonPrimitive("要点2"))
        })
        put("quality", "工整")
        put("suggestion", "继续保持")
    }

    @Test
    fun sendsVisionMessage() = runTest {
        fake.nextJsonObject = AiResult.Success(validJson())
        analyzer.analyze("BASE64DATA", "数学")
        val request = requireNotNull(fake.lastRequest)
        val content = request.messages.single().content
        assertTrue("content 应为 WithImage", content is ChatContent.WithImage)
        content as ChatContent.WithImage
        assertTrue(content.text.contains("学科"))
        assertTrue(content.text.contains("数学"))
        assertEquals("BASE64DATA", content.imageBase64Jpeg)
    }

    @Test
    fun successPassesThrough() = runTest {
        fake.nextJsonObject = AiResult.Success(validJson())
        val r = analyzer.analyze("dGF0aQ==", "英语")
        assertTrue(r is AiResult.Success)
        assertEquals(validJson().toString(), (r as AiResult.Success).data)
    }

    @Test
    fun missingSummaryMapsToParse() = runTest {
        val obj = buildJsonObject { put("topics", buildJsonArray { }) }
        fake.nextJsonObject = AiResult.Success(obj)
        val r = analyzer.analyze("dGF0aQ==", "")
        assertTrue("缺 summary 应为 Parse，实际 $r", r is AiResult.Failure.Parse)
    }

    @Test
    fun topicsNotArrayMapsToParse() = runTest {
        val obj = buildJsonObject {
            put("summary", "有概括")
            put("topics", "不是数组")
        }
        fake.nextJsonObject = AiResult.Success(obj)
        val r = analyzer.analyze("dGF0aQ==", "")
        assertTrue("topics 非数组应为 Parse，实际 $r", r is AiResult.Failure.Parse)
    }

    @Test
    fun jsonModeEnabled() = runTest {
        fake.nextJsonObject = AiResult.Success(validJson())
        analyzer.analyze("dGF0aQ==", "数学")
        assertEquals(true, fake.lastRequest?.jsonMode)
    }

    @Test
    fun blankSubjectUsesPlaceholder() = runTest {
        fake.nextJsonObject = AiResult.Success(validJson())
        analyzer.analyze("dGF0aQ==", "")
        val content = requireNotNull(fake.lastRequest).messages.single().content
            as ChatContent.WithImage
        assertTrue(content.text.contains("未标注学科"))
    }
}
