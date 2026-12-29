package com.tomato.clock.domain.lecture

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiModelSelection
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.ai.InputModality
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.4.25：读题结构化输出与确认页数据源。
 * 覆盖 JSON 解析（含 unsure）、截断拒绝半截题面、纯文字直通、非 JSON 回复降级。
 */
class LectureReadConfirmTest {

    private class VisionFake(
        private val probeSupported: Boolean = false,
        private val reply: (ChatRequest) -> AiResult<ChatResponse>
    ) : AiClient {
        val requests = mutableListOf<ChatRequest>()
        var probeCalls = 0
            private set

        override suspend fun isConfigured(): Boolean = true

        override suspend fun supportsInput(modality: InputModality): Boolean =
            modality == InputModality.TEXT || modality == InputModality.IMAGE

        override suspend fun supportsInput(modality: InputModality, selection: AiModelSelection?): Boolean =
            modality == InputModality.TEXT || modality == InputModality.IMAGE

        override suspend fun probeImageCapability(selection: AiModelSelection): Boolean {
            probeCalls++
            return probeSupported
        }

        override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> {
            requests += request
            return reply(request)
        }

        override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> =
            AiResult.Failure.Disabled
    }

    private fun visionSelection() = AiModelSelection(providerId = "p", model = "vision-model")

    @Test
    fun readQuestionOnlyParsesStructuredJsonAndKeepsUnsure() = runBlocking {
        val fake = VisionFake {
            AiResult.Success(
                ChatResponse(
                    content = "```json\n" +
                        "{\"text\":\"已知 f(x)=x^2-4x+3，求最小值。第二问[?]\",\"latex\":\"f(x)=x^2-4x+3\"," +
                        "\"options\":\"\",\"figure\":\"\",\"unsure\":[\"第二问的条件\"]}\n```",
                    promptTokens = 10,
                    completionTokens = 20,
                    finishReason = "stop"
                )
            )
        }
        val outcome = LecturePipeline(fake, null, null).readQuestionOnly(
            LectureInput(text = "手输补充：求最值", imageBase64Jpeg = "AAA", inheritedModel = visionSelection())
        )
        val ok = outcome as LectureReadOutcome.Success
        assertTrue(ok.raw.contains("f(x)=x^2-4x+3"))
        assertTrue(ok.raw.contains("手输补充"))
        assertEquals(listOf("第二问的条件"), ok.unsure)
        assertEquals("当前多模态模型", ok.engine)
        assertEquals(1, fake.requests.size)
        assertTrue("读题输出上限应足够容纳 JSON 包装", fake.requests.first().maxTokens >= 2400)
    }

    @Test
    fun truncatedOutputIsRejectedInsteadOfReturningHalfQuestion() = runBlocking {
        var calls = 0
        val fake = VisionFake {
            calls++
            AiResult.Success(
                ChatResponse(
                    content = "{\"text\":\"半截题干",
                    promptTokens = 1,
                    completionTokens = 2,
                    finishReason = "length"
                )
            )
        }
        val outcome = LecturePipeline(fake, null, null).readQuestionOnly(
            LectureInput(text = "", imageBase64Jpeg = "AAA", inheritedModel = visionSelection())
        )
        assertTrue(outcome is LectureReadOutcome.Failure)
        assertTrue((outcome as LectureReadOutcome.Failure).message.contains("截断"))
        // 截断会自动加大上限重试一次；继承模型与自动挑选模型各试一轮，仍截断才失败
        assertEquals(4, calls)
    }

    @Test
    fun probeRemedyRetriesOnceAfterVisionRejection() = runBlocking {
        var calls = 0
        val fake = VisionFake(
            reply = {
                calls++
                if (calls == 1) {
                    AiResult.Failure.Network(java.io.IOException("HTTP 400：模型不支持图片输入"))
                } else {
                    AiResult.Success(
                        ChatResponse(
                            content = "{\"text\":\"求 x^2 的最小值\",\"unsure\":[]}",
                            promptTokens = 1,
                            completionTokens = 2,
                            finishReason = "stop"
                        )
                    )
                }
            },
            probeSupported = true
        )
        val outcome = LecturePipeline(fake, null, null).readQuestionOnly(
            LectureInput(text = "", imageBase64Jpeg = "AAA", inheritedModel = visionSelection())
        )
        val ok = outcome as LectureReadOutcome.Success
        assertEquals("求 x^2 的最小值", ok.ocrText)
        assertEquals(1, fake.probeCalls)
        assertEquals(2, calls)
        assertTrue(ok.engine.contains("探针补救"))
    }

    @Test
    fun plainTextInputSkipsImagePipeline() = runBlocking {
        val fake = VisionFake { AiResult.Failure.Disabled }
        val outcome = LecturePipeline(fake, null, null).readQuestionOnly(LectureInput(text = "  求 1+1  "))
        val ok = outcome as LectureReadOutcome.Success
        assertEquals("求 1+1", ok.raw)
        assertEquals("手输文字", ok.engine)
        assertEquals(0, fake.requests.size)
    }

    @Test
    fun nonJsonReplyFallsBackToCleanText() = runBlocking {
        val fake = VisionFake {
            AiResult.Success(
                ChatResponse(
                    content = "识别结果：题目：求 x+1=2 的解",
                    promptTokens = 1,
                    completionTokens = 2,
                    finishReason = "stop"
                )
            )
        }
        val outcome = LecturePipeline(fake, null, null).readQuestionOnly(
            LectureInput(text = "", imageBase64Jpeg = "AAA", inheritedModel = visionSelection())
        )
        val ok = outcome as LectureReadOutcome.Success
        assertTrue(ok.raw.contains("求 x+1=2"))
        assertTrue(ok.unsure.isEmpty())
    }
}
