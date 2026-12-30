package com.tomato.clock.domain.lecture

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiModelSelection
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.AiStreamEvent
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.ai.InputModality
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** 0.4.9：首段先播、后台续写、模型继承、检查点续跑。 */
class LecturePipelineResumeTest {
    private val model = AiModelSelection("custom-provider", "chat-vision-model")
    private val titles = listOf("读题", "搭桥", "第一步推理", "第二步推理", "易错点", "总结")

    private fun step(i: Int): JsonObject = buildJsonObject {
        put("title", titles[i])
        put("narration", "这是第 ${i + 1} 步的完整口语讲解，用来说明这道题的推理过程。")
        put("board", "第 ${i + 1} 步")
        put("estimatedSeconds", 16)
        put("keyPoint", "关键点")
        put("visual", buildJsonObject { put("type", "none") })
    }

    private fun normalize(): JsonObject = buildJsonObject {
        put("title", "测试题")
        put("subject", "数学")
        put("normalizedText", "已知一加一，求结果。")
        put("knowledgePoints", JsonArray(listOf(JsonPrimitive("加法"))))
        put("answer", "二")
        put("keyMethod", "直接计算")
        put("difficulty", "基础")
    }

    private fun firstBatch(): JsonObject = buildJsonObject {
        put("title", "分段讲题")
        put("outline", JsonArray(titles.map { buildJsonObject { put("title", it); put("seconds", 16) } }))
        put("steps", JsonArray((0..2).map(::step)))
    }

    private fun continuationBatch(from: Int, count: Int): JsonObject = buildJsonObject {
        put("steps", JsonArray((from until from + count).map(::step)))
    }

    private class Fake(val normalize: JsonObject, val first: JsonObject, val continueBlock: (ChatRequest, Int) -> AiResult<JsonObject>) : AiClient {
        val requests = mutableListOf<ChatRequest>()
        var continueCalls = 0
        var imageSupportedAsked: Boolean = false
        override suspend fun isConfigured() = true
        override fun currentModelSelection(): AiModelSelection? = null
        override suspend fun supportsInput(modality: InputModality): Boolean = modality == InputModality.TEXT
        override suspend fun supportsInput(modality: InputModality, selection: AiModelSelection?): Boolean {
            if (modality == InputModality.IMAGE) imageSupportedAsked = selection == AiModelSelection("custom-provider", "chat-vision-model")
            return modality == InputModality.TEXT
        }
        override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> = AiResult.Failure.Disabled
        override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> {
            requests += request
            val text = request.messages.joinToString("\n") { msg ->
                when (val c = msg.content) { is ChatContent.Text -> c.text; is ChatContent.WithImage -> c.text; else -> "" }
            }
            return when {
                text.contains("【题目重写要求】") -> AiResult.Success(normalize)
                text.contains("【第一级：只出整课大纲】") -> AiResult.Success(buildJsonObject {
                    put("title", first["title"] ?: JsonPrimitive(""))
                    put("outline", first["outline"] ?: JsonArray(emptyList()))
                })
                text.contains("【分段输出·第二级") -> AiResult.Success(first)
                text.contains("继续写同一节") -> { continueCalls++; continueBlock(request, continueCalls) }
                else -> AiResult.Failure.Parse("unexpected prompt")
            }
        }

        override suspend fun completeStream(
            request: ChatRequest,
            onEvent: suspend (AiStreamEvent) -> Unit
        ): AiResult<ChatResponse> {
            return when (val r = completeJsonObject(request)) {
                is AiResult.Success -> {
                    val text = r.data.toString()
                    text.chunked(40).forEach { onEvent(AiStreamEvent.Content(it)) }
                    onEvent(AiStreamEvent.Done(0, 0))
                    AiResult.Success(ChatResponse(content = text, promptTokens = 0, completionTokens = 0))
                }
                is AiResult.Failure -> r
            }
        }
    }

    @Test
    fun firstSegmentIsReadyBeforeTheSecondIsWritten() = runBlocking {
        val fake = Fake(normalize(), firstBatch()) { _, call ->
            assertEquals(1, call)
            AiResult.Success(continuationBatch(3, 3))
        }
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(fake, null, null, progressIntervalMs = 1_000_000L)
            .run(LectureInput(text = "一加一等于几", inheritedModel = model), onEvent = { events += it })
        val success = result as LectureResult.Success
        assertEquals(6, success.lesson.steps.size)
        assertEquals(titles, success.lesson.steps.map { it.title })
        val drafts = events.filterIsInstance<LectureEvent.LessonDraft>()
        assertTrue(drafts.isNotEmpty())
        assertFalse(drafts.first().complete)
        assertEquals(3, drafts.first().generatedSteps)
        assertEquals(6, drafts.first().plannedSteps)
        assertTrue(drafts.last().complete)
        // 首次 3 步的草稿必须先于续写请求发出：不能等整份教案。
        val firstDraftIndex = events.indexOfFirst { it is LectureEvent.LessonDraft }
        val finalDraftIndex = events.indexOfLast { it is LectureEvent.LessonDraft }
        assertTrue(firstDraftIndex < finalDraftIndex)
        // 所有主模型请求（含读图能力检查）都绑定原对话的同一模型。
        assertTrue(fake.requests.isNotEmpty())
        assertTrue(fake.requests.all { it.modelSelection == model })
    }

    @Test
    fun visionOcrDirectlyInheritsChatModelInsteadOfAutoStrongModel() = runBlocking {
        val fake = Fake(normalize(), firstBatch()) { _, _ -> AiResult.Success(continuationBatch(3, 3)) }
        val pipeline = LecturePipeline(fake, null, null, progressIntervalMs = 1_000_000L)
        // 用带图片的输入验证检查的是继承模型本身；fake 声明 TEXT-only，所以应走 OCR 回退（无 OCR→失败）。
        val result = pipeline.run(LectureInput(text = "", imageBase64Jpeg = "AA==", inheritedModel = model))
        assertTrue(fake.imageSupportedAsked)
        assertTrue(result is LectureResult.Failure)
    }

    @Test
    fun retryContinuesFromFinishedStepWithoutRedoingReadNormalizeOrFirstSegment() = runBlocking {
        var failContinuation = true
        val fake = Fake(normalize(), firstBatch()) { _, _ ->
            if (failContinuation) AiResult.Failure.Network(IOException("离线")) else AiResult.Success(continuationBatch(3, 3))
        }
        val cp = LectureCheckpoint()
        val pipeline = LecturePipeline(fake, null, null, progressIntervalMs = 1_000_000L)
        val first = pipeline.run(LectureInput(text = "一加一等于几", inheritedModel = model, checkpoint = cp))
        assertTrue(first is LectureResult.Failure)
        assertEquals("写分镜（已完成 3 步）", cp.resumeLabel)
        assertEquals(3, cp.lesson?.steps?.size)
        val afterFirst = fake.requests.size
        // 0.4.59：normalize + 大纲 + 第 1 步（fake 一次返回 3 步）+ 2 次失败的续写请求
        assertEquals(5, afterFirst)

        failContinuation = false
        val events = mutableListOf<LectureEvent>()
        val resumed = pipeline.run(LectureInput(text = "一加一等于几", inheritedModel = model, checkpoint = cp), onEvent = { events += it })
        assertTrue(resumed is LectureResult.Success)
        assertEquals(6, (resumed as LectureResult.Success).lesson.steps.size)
        assertEquals("已完成", cp.resumeLabel)
        // 只新增一次续写请求：读题、规范、检索、首段都不重做。
        assertEquals(afterFirst + 1, fake.requests.size)
        val last = fake.requests.last()
        assertTrue(last.messages.first().let { (it.content as ChatContent.Text).text.contains("第 4 到第 6 步") })
        assertTrue(events.filterIsInstance<LectureEvent.LessonDraft>().first().complete.not())
    }

    @Test
    fun checkpointCopiesDoNotLeakIntoAnotherLecture() {
        val a = LectureCheckpoint()
        val b = LectureCheckpoint()
        assertNotNull(a)
        assertFalse(a === b)
        assertEquals("读题", a.resumeLabel)
        assertEquals("读题", b.resumeLabel)
    }
}
