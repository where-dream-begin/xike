package com.tomato.clock.domain.lecture

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiModelSelection
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.AiTaskProfile
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.ai.InputModality
import com.tomato.clock.ai.web.SearchHit
import com.tomato.clock.ai.web.SearchOutcome
import com.tomato.clock.ai.web.WebSearchClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * LecturePipeline 五阶段流程单测：全用 Fake 依赖，不碰 Android / 网络。
 * 覆盖文字题、OCR、检索降级、JSON 容错、教案解析与可视化防御。
 */
class LecturePipelineTest {

    // ------------------------------------------------------------------
    // 测试夹具：JSON 构造
    // ------------------------------------------------------------------

    private fun marker(x: Double, label: String = ""): JsonObject = buildJsonObject {
        put("x", x)
        put("label", label)
    }

    private fun graphJson(
        expression: String = "x^2-4x+3",
        xMin: Double = -1.0,
        xMax: Double = 4.0,
        yMin: Double? = -2.0,
        yMax: Double? = 5.0,
        markers: List<JsonObject> = listOf(marker(2.0, "顶点")),
        caption: String = "函数图像"
    ): JsonObject = buildJsonObject {
        put("type", "graph")
        put("expression", expression)
        put("xMin", xMin)
        put("xMax", xMax)
        if (yMin != null) put("yMin", yMin)
        if (yMax != null) put("yMax", yMax)
        put("markers", JsonArray(markers))
        put("caption", caption)
    }

    private fun numberLineJson(
        markers: List<JsonObject> = listOf(marker(0.0, "0"), marker(2.0, "2"), marker(3.0, "3")),
        ranges: List<JsonObject> = listOf(
            buildJsonObject { put("from", 0.0); put("to", 2.0); put("label", "递减") },
            buildJsonObject { put("from", 2.0); put("to", 3.0); put("label", "递增") }
        )
    ): JsonObject = buildJsonObject {
        put("type", "number_line")
        put("xMin", -1.0)
        put("xMax", 4.0)
        put("markers", JsonArray(markers))
        put("ranges", JsonArray(ranges))
        put("caption", "区间 [0,3] 上先减后增")
    }

    private fun stepJson(
        title: String,
        narration: String,
        board: String = "",
        formula: String = "",
        estimatedSeconds: Int? = null,
        keyPoint: String = "",
        visual: JsonObject? = null
    ): JsonObject = buildJsonObject {
        put("title", title)
        put("narration", narration)
        put("board", board)
        put("formula", formula)
        if (estimatedSeconds != null) put("estimatedSeconds", estimatedSeconds)
        put("keyPoint", keyPoint)
        if (visual != null) put("visual", visual)
    }

    private fun normalizeJson(
        title: String = "二次函数在闭区间上的最值",
        subject: String = "数学",
        normalizedText: String = NORMALIZED_TEXT,
        knowledgePoints: List<String> = listOf("二次函数的配方法", "闭区间上的最值", "对称轴与单调性"),
        answer: String = "最小值 -1（x=2），最大值 3（x=0）",
        keyMethod: String = "配方找顶点，再比较端点",
        difficulty: String = "中等"
    ): JsonObject = buildJsonObject {
        put("title", title)
        put("subject", subject)
        put("normalizedText", normalizedText)
        put("knowledgePoints", JsonArray(knowledgePoints.map { JsonPrimitive(it) }))
        put("answer", answer)
        put("keyMethod", keyMethod)
        put("difficulty", difficulty)
    }

    private fun defaultSteps(): List<JsonObject> = listOf(
        stepJson(
            title = "读题：圈出条件",
            narration = "先读懂题目。函数是 x 平方减四 x 加三，定义域是零到三这个闭区间，要求最大值和最小值。二次项系数是一，抛物线开口向上。",
            board = "已知 f(x)=x^2-4x+3，x∈[0,3]，求最大值与最小值。",
            formula = "f(x)=x^2-4x+3",
            estimatedSeconds = 20,
            keyPoint = "先定开口与区间",
            visual = graphJson()
        ),
        stepJson(
            title = "配方：找顶点",
            narration = "配方以后得到 x 减二的平方减一，所以顶点坐标是二，负一，对称轴是 x 等于二。",
            board = "f(x)=(x-2)^2-1，顶点 (2,-1)，对称轴 x=2。",
            formula = "f(x)=(x-2)^2-1",
            estimatedSeconds = 22,
            keyPoint = "顶点 (2,-1)",
            visual = buildJsonObject { put("type", "none") }
        ),
        stepJson(
            title = "对称轴与单调性",
            narration = "对称轴是 x 等于二，落在零到三之间。开口向上，所以区间上先减后增，最小值在顶点取到。",
            board = "对称轴 x=2∈[0,3]；[0,2] 递减，[2,3] 递增。",
            formula = "x=2∈[0,3]",
            estimatedSeconds = 24,
            keyPoint = "顶点在区间内",
            visual = numberLineJson()
        ),
        stepJson(
            title = "比较端点收束",
            narration = "最后比较端点的值：零处等于三，三处等于零。三是最大，负一最小，所以最大值是三，最小值是负一。",
            board = "f(0)=3，f(3)=0，所以最大值 3，最小值 -1。",
            formula = "f(0)=3",
            estimatedSeconds = 20,
            keyPoint = "最大值 3，最小值 -1",
            visual = buildJsonObject { put("type", "none") }
        )
    )

    private fun outlineOf(steps: List<JsonObject>): JsonArray = JsonArray(steps.map { s ->
        buildJsonObject {
            put("title", s.str("title"))
            put("seconds", s.str("estimatedSeconds").toIntOrNull() ?: 20)
        }
    })

    private fun prepareJson(
        steps: List<JsonObject> = defaultSteps(),
        outline: JsonArray = outlineOf(steps),
        title: String = "微课：二次函数的最值"
    ): JsonObject = buildJsonObject {
        put("title", title)
        put("outline", outline)
        put("steps", JsonArray(steps))
    }

    // 0.4.70：备课 prompt 必须携带动态讲题策略、板书同步与连线/箭头批注规则
    @Test
    fun preparePromptCarriesDynamicStrategyAndBoardSyncRules() {
        val p = LecturePipeline(FakeLectureAi(), null, null)
        val prompt = p.preparePrompt(
            problem = LectureProblem(normalizedText = "已知函数 f(x)=x^2-4x+3，求在 [0,3] 上的最值"),
            sources = emptyList(),
            conversationContext = "【学生学情与今日状态】今日专注：0 段，共 0 分钟",
            personalNotes = ""
        )
        assertTrue(prompt.contains("学生学情与今日状态"))
        assertTrue(prompt.contains("禁止一上来就展示完整解题过程"))
        assertTrue(prompt.contains("得分关键步骤一个都不能少"))
        assertTrue(prompt.contains("文字稿与板书逐行同步"))
        assertTrue(prompt.contains("列个小表格"))
        assertTrue(prompt.contains("Markdown 表格"))
        assertTrue(prompt.contains("line（连线）"))
        assertTrue(prompt.contains("arrow（箭头）"))
    }

    // ------------------------------------------------------------------
    // 测试夹具：Fake 依赖
    // ------------------------------------------------------------------

    private class FakeLectureAi(
        private val normalizeResult: AiResult<JsonObject> = AiResult.Success(DEFAULT_NORMALIZE),
        private val prepareResult: AiResult<JsonObject> = AiResult.Success(DEFAULT_PREPARE),
        private val completeHandler: ((ChatRequest) -> AiResult<ChatResponse>)? = null,
        /** 0.4.17：按请求自定义 JSON 返回（验证重试 / 续写等分支） */
        private val jsonHandler: ((ChatRequest) -> AiResult<JsonObject>)? = null,
        /** 0.4.2：模拟慢 AI，用于验证实时进度播报 */
        private val delayMs: Long = 0L,
        /** 0.4.8：默认纯文本模型（走 OCR）；true = 支持图片输入，可先用主模型读图 */
        private val visionCapable: Boolean = false,
        /** 0.4.16：继承的对话模型是否支持图片；false 时只能由 auto 借用其它多模态模型 */
        private val inheritedVision: Boolean = visionCapable,
        /** 0.4.56：模拟流式协议不被网关支持 */
        private val streamFailure: AiResult.Failure? = null,
        /** 0.4.56：模拟流式返回脏数据 */
        private val streamMalformed: String? = null
    ) : AiClient {
        val jsonRequests = mutableListOf<ChatRequest>()
        val completeRequests = mutableListOf<ChatRequest>()
        val allRequestCount: Int get() = jsonRequests.size + completeRequests.size

        override suspend fun isConfigured(): Boolean = true

        override suspend fun supportsInput(modality: InputModality): Boolean =
            modality == InputModality.TEXT || (modality == InputModality.IMAGE && visionCapable)

        override suspend fun supportsInput(modality: InputModality, selection: AiModelSelection?): Boolean =
            modality == InputModality.TEXT || (modality == InputModality.IMAGE && inheritedVision)

        override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> {
            completeRequests += request
            return completeHandler?.invoke(request) ?: AiResult.Failure.Disabled
        }

        override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> {
            jsonRequests += request
            if (delayMs > 0L) kotlinx.coroutines.delay(delayMs)
            val u = request.userText()
            if (u.contains("【第一级：只出整课大纲】")) {
                return when (val p = prepareResult) {
                    is AiResult.Success -> {
                        var outline = p.data["outline"] as? kotlinx.serialization.json.JsonArray
                        if (outline == null || outline.isEmpty()) {
                            // 兼容没给 outline 的测试夹具：从 steps 推导课程大纲
                            val stepsArr = p.data["steps"] as? kotlinx.serialization.json.JsonArray
                                ?: kotlinx.serialization.json.JsonArray(emptyList())
                            outline = kotlinx.serialization.json.JsonArray(stepsArr.mapNotNull { el ->
                                val o = el as? JsonObject ?: return@mapNotNull null
                                val t = o.str("title")
                                if (t.isBlank()) null else kotlinx.serialization.json.buildJsonObject {
                                    put("title", t)
                                    // 与 pipeline parseSteps 一致：显式 estimatedSeconds 优先，否则按旁白长度估算
                                    val sec = o.str("estimatedSeconds").toIntOrNull()
                                        ?: (o.str("narration").length / 5).coerceIn(12, 90)
                                    put("seconds", sec)
                                }
                            })
                        }
                        AiResult.Success(kotlinx.serialization.json.buildJsonObject {
                            put("title", p.data.str("title"))
                            put("outline", outline)
                        })
                    }
                    is AiResult.Failure -> p
                }
            }
            jsonHandler?.let { return it(request) }
            if (u.contains("【续写要求】") && u.contains("【本次只写这")) {
                // 0.4.59：默认续写从 prepareResult 里按请求标题挑出对应步骤
                val p = prepareResult
                if (p is AiResult.Success) {
                    val allSteps = p.data["steps"] as? kotlinx.serialization.json.JsonArray
                        ?: kotlinx.serialization.json.JsonArray(emptyList())
                    val section = u.substringAfter("【本次只写这").substringBefore("【续写要求】")
                    val wanted = Regex("""(?m)^\d+\.\s*(.+?)\s*$""").findAll(section)
                        .map { it.groupValues[1].trim() }.toList()
                    val matched = wanted.mapNotNull { title ->
                        allSteps.firstOrNull { it is JsonObject && it.str("title").trim() == title }
                    }
                    if (matched.isNotEmpty()) {
                        return AiResult.Success(kotlinx.serialization.json.buildJsonObject {
                            put("steps", kotlinx.serialization.json.JsonArray(matched))
                        })
                    }
                }
            }
            return if (u.contains("【题目重写要求】")) normalizeResult else prepareResult
        }

        override suspend fun completeStream(
            request: ChatRequest,
            onEvent: suspend (com.tomato.clock.ai.AiStreamEvent) -> Unit
        ): AiResult<com.tomato.clock.ai.ChatResponse> {
            streamFailure?.let { return it }
            streamMalformed?.let { text ->
                text.chunked(40).forEach { onEvent(com.tomato.clock.ai.AiStreamEvent.Content(it)) }
                onEvent(com.tomato.clock.ai.AiStreamEvent.Done(0, 0))
                return AiResult.Success(com.tomato.clock.ai.ChatResponse(content = text, promptTokens = 0, completionTokens = 0))
            }
            return when (val r = completeJsonObject(request)) {
                is AiResult.Success -> {
                    val text = r.data.toString()
                    text.chunked(42).forEach { onEvent(com.tomato.clock.ai.AiStreamEvent.Content(it)) }
                    onEvent(com.tomato.clock.ai.AiStreamEvent.Done(0, 0))
                    AiResult.Success(com.tomato.clock.ai.ChatResponse(content = text, promptTokens = 0, completionTokens = 0))
                }
                is AiResult.Failure -> r
            }
        }
    }

    private class FakeWebSearch(
        private val outcome: SearchOutcome = SearchOutcome.Disabled,
        private val error: Throwable? = null,
        private val delayMs: Long = 0L
    ) : WebSearchClient {
        val queries = mutableListOf<Pair<String, Int>>()
        override suspend fun isConfigured(): Boolean = true
        override suspend fun search(query: String, maxResults: Int): SearchOutcome {
            queries += query to maxResults
            if (delayMs > 0L) kotlinx.coroutines.delay(delayMs)
            error?.let { throw it }
            return outcome
        }
    }

    private class FakeOcr(
        private val configured: Boolean = true,
        private val result: OcrResult = OcrResult.Success(""),
        private val error: Throwable? = null
    ) : OcrClient {
        val calls = mutableListOf<Pair<String, String>>()
        override suspend fun isConfigured(): Boolean = configured
        override suspend fun recognize(imageBase64Jpeg: String, hint: String): OcrResult {
            calls += imageBase64Jpeg to hint
            error?.let { throw it }
            return result
        }
    }

    // ------------------------------------------------------------------
    // 0.4.56：流式边生成边渲染（规范题 / 备课首段）+ 不支持流式自动回退
    // ------------------------------------------------------------------

    @Test
    fun streamingEmitsPartialPreviewsBeforeStageEvents() = runBlocking {
        val ai = FakeLectureAi()
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(ai, null, null).run(LectureInput(text = "求二次函数最值"), events::add)
        assertTrue(result is LectureResult.Success)
        val partials = events.filterIsInstance<LectureEvent.Partial>()
        assertTrue("应推送规范题流式预览", partials.any { it.stage == LectureStage.NORMALIZE })
        assertTrue("应推送备课首段流式预览", partials.any { it.stage == LectureStage.PREPARE })
        val preview = partials.filter { it.stage == LectureStage.PREPARE }.last()
        assertTrue("预览应包含大纲/步骤", preview.lines.isNotEmpty() || preview.body.isNotBlank())
        assertTrue(preview.receivedChars > 0)
        // 预览必须出现在阶段结果事件之前（真正边生成边显示）
        val firstNormalizePreview = events.indexOfFirst { it is LectureEvent.Partial && it.stage == LectureStage.NORMALIZE }
        val normalizedAt = events.indexOfFirst { it is LectureEvent.Normalized }
        assertTrue(firstNormalizePreview in 0 until normalizedAt)
        val firstPreparePreview = events.indexOfFirst { it is LectureEvent.Partial && it.stage == LectureStage.PREPARE }
        val draftAt = events.indexOfFirst { it is LectureEvent.LessonDraft }
        assertTrue(firstPreparePreview in 0 until draftAt)
    }

    @Test
    fun streamUnsupportedFallsBackToNonStreamRequest() = runBlocking {
        // 网关不支持 SSE：HTTP 400 → 自动回退非流式，讲题仍成功
        val ai = FakeLectureAi(streamFailure = AiResult.Failure.Network(IOException("HTTP 400")))
        val result = LecturePipeline(ai, null, null).run(LectureInput(text = "求二次函数最值"))
        assertTrue(result is LectureResult.Success)
        // normalize + 大纲 + 第 1 步各回退一次非流式；第 4 步来自续写
        assertEquals(4, ai.jsonRequests.size)
    }

    // ------------------------------------------------------------------
    // 0.4.59：三级流式（大纲 → 第 1 步 → 后台预取 2、3 步）+ 检索/复算并行
    // ------------------------------------------------------------------

    @Test
    fun outlineThenSingleFirstStepThenPrefetchTwoThree() = runBlocking {
        var requestsAtFirstContinuation = -1
        var draftsAtFirstContinuation = 0
        val all = defaultSteps()
        val events = mutableListOf<LectureEvent>()
        val fake = FakeLectureAi(jsonHandler = { req ->
            val u = req.userText()
            when {
                u.contains("【题目重写要求】") -> AiResult.Success(DEFAULT_NORMALIZE)
                u.contains("【分段输出·第二级") -> AiResult.Success(prepareJson(steps = listOf(all[0])))
                u.contains("【续写要求】") -> {
                    if (requestsAtFirstContinuation < 0) {
                        requestsAtFirstContinuation = 0
                        draftsAtFirstContinuation = events.count { it is LectureEvent.LessonDraft }
                    }
                    val section = u.substringAfter("【本次只写这").substringBefore("【续写要求】")
                    val wanted = Regex("""(?m)^\d+\.\s*(.+?)\s*$""").findAll(section)
                        .map { it.groupValues[1].trim() }.toSet()
                    AiResult.Success(prepareJson(steps = all.filter { it.str("title").trim() in wanted }))
                }
                else -> AiResult.Failure.Parse("unexpected prompt")
            }
        })
        val result = LecturePipeline(fake, null, null).run(LectureInput(text = "求二次函数最值"), events::add)
        assertTrue(result is LectureResult.Success)
        val lesson = (result as LectureResult.Success).lesson
        assertEquals(4, lesson.steps.size)
        // 第一级：只请求大纲（1200 token），不要求分镜
        val outlineReq = fake.jsonRequests.first { it.userText().contains("【第一级：只出整课大纲】") }
        assertEquals("xike_outline", outlineReq.jsonSchemaName)
        assertEquals(1200, outlineReq.maxTokens)
        assertTrue(outlineReq.userText().contains("keyPoint"))
        // 第二级：只请求第 1 步分镜（1800 token）
        val step1Req = fake.jsonRequests.first { it.userText().contains("【分段输出·第二级") }
        assertEquals("xike_step", step1Req.jsonSchemaName)
        assertEquals(1800, step1Req.maxTokens)
        assertTrue(step1Req.userText().contains("只写第 1 步"))
        // 第 1 步就绪立刻发草稿，此时续写请求尚未返回（drafts 已有 1 条）
        assertEquals(1, draftsAtFirstContinuation)
        val drafts = events.filterIsInstance<LectureEvent.LessonDraft>()
        assertEquals(listOf(1, 3, 4), drafts.map { it.generatedSteps })
        assertFalse(drafts.first().complete)
        assertTrue(drafts.last().complete)
        // 后台预取第一批正好是第 2、3 步
        val firstContinue = fake.jsonRequests.first { it.userText().contains("【续写要求】") }
        assertTrue(firstContinue.userText().contains("本次只写这 2 步"))
        assertTrue(firstContinue.userText().contains("配方：找顶点"))
        assertTrue(firstContinue.userText().contains("对称轴与单调性"))
    }

    @Test
    fun retrievalRunsInParallelWithOutlineAndDoesNotDelayFirstDraft() = runBlocking {
        val hits = listOf(SearchHit("资料X", "https://example.com/x", "关键提示：先配方再看区间"))
        val web = FakeWebSearch(SearchOutcome.Ok(hits, "tavily"), delayMs = 90)
        val ai = FakeLectureAi()
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(ai, web, null).run(LectureInput(text = "求二次函数最值"), events::add)
        assertTrue(result is LectureResult.Success)
        // 大纲先流式完成并立刻推送骨架；此时检索还在后台跑（所以 Prepared 在 Retrieved 之前）
        val preparedAt = events.indexOfFirst { it is LectureEvent.Prepared }
        val retrievedAt = events.indexOfFirst { it is LectureEvent.Retrieved }
        assertTrue("大纲应先于检索结果就绪：prepared=$preparedAt retrieved=$retrievedAt", preparedAt in 0 until retrievedAt)
        // 检索结果汇合后喂入第 1 步分镜 prompt
        val step1Prompt = ai.jsonRequests.first { it.userText().contains("【分段输出·第二级") }.userText()
        assertTrue(step1Prompt.contains("资料X"))
        assertTrue(step1Prompt.contains("先配方再看区间"))
    }

    @Test
    fun verifyRunsInBackgroundWithoutBlockingFirstDraft() = runBlocking {
        val checker = LectureAnswerChecker { _, _ ->
            kotlinx.coroutines.delay(120)
            "最小值 -1（x=2），最大值 3（x=0）"
        }
        val events = mutableListOf<LectureEvent>()
        val ai = FakeLectureAi()
        val result = LecturePipeline(ai, null, null, answerChecker = checker)
            .run(LectureInput(text = "求二次函数最值"), events::add)
        assertTrue(result is LectureResult.Success)
        val firstDraftAt = events.indexOfFirst { it is LectureEvent.LessonDraft }
        val verifiedAt = events.indexOfFirst { it is LectureEvent.Verified }
        // 复算在后台进行，第 1 步草稿/开讲通知不必等它；复算结果随后才推给界面
        assertTrue("firstDraft=$firstDraftAt verified=$verifiedAt", firstDraftAt in 0 until verifiedAt)
        val verified = events.filterIsInstance<LectureEvent.Verified>().single()
        assertEquals(LectureVerifyStatus.MATCH, verified.status)
        // 且复算活动文案不再出现旧的「未得出结论，继续备课」阻塞说法
        assertTrue(events.filterIsInstance<LectureEvent.Activity>().any {
            it.stage == LectureStage.NORMALIZE && it.text.contains("后台并行")
        })
    }

    @Test
    fun malformedStreamFallsBackToResilientNonStreamRepair() = runBlocking {
        // 流式输出完全不是 JSON：回退纯文本修复仍失败 → 收成可读失败，不把垃圾当结果
        val ai = FakeLectureAi(streamMalformed = "这不是 JSON，也没有任何题目结构")
        val result = LecturePipeline(ai, null, null).run(LectureInput(text = "求二次函数最值"))
        assertTrue(result is LectureResult.Failure)
        assertEquals(LectureStage.NORMALIZE, (result as LectureResult.Failure).stage)
    }

    // ------------------------------------------------------------------
    // 1. 文字题 happy path：2 次 AI 调用、事件顺序、教案字段、无检索
    // ------------------------------------------------------------------

    @Test
    fun textProblemHappyPathRunsStagesWithTwoAiCalls() = runBlocking {
        val ai = FakeLectureAi()
        val events = mutableListOf<LectureEvent>()
        val at = 1_700_000_000_123L
        val text = "  已知函数 f(x)=x^2-4x+3，x∈[0,3]，求它的最大值和最小值。  "

        val result = LecturePipeline(ai, null, null) { at }
            .run(LectureInput(text = text, subjectHint = "高中数学"), events::add)

        assertTrue("result=$result", result is LectureResult.Success)
        val lesson = (result as LectureResult.Success).lesson

        // —— AI：0.4.59 三级流式 = NORMALIZE + 大纲 + 第 1 步（3 步）+ 续写第 4 步，且不走 complete 回退 ——
        assertEquals(4, ai.jsonRequests.size)
        assertEquals(0, ai.completeRequests.size)
        val normalizeReq = ai.jsonRequests[0]
        val outlineReq = ai.jsonRequests[1]
        val prepareReq = ai.jsonRequests[2]
        assertEquals("xike_outline", outlineReq.jsonSchemaName)
        assertEquals(1200, outlineReq.maxTokens)
        assertTrue(outlineReq.userText().contains("【第一级：只出整课大纲】"))
        assertEquals(1, normalizeReq.messages.size)
        assertEquals(ChatRole.USER, normalizeReq.messages[0].role)
        assertTrue(normalizeReq.messages[0].content is ChatContent.Text)
        assertTrue(normalizeReq.userText().contains(text.trim()))
        assertTrue(normalizeReq.jsonMode)
        assertEquals(AiTaskProfile.REASONING, normalizeReq.profile)
        assertEquals(0.2, normalizeReq.temperature, 1e-9)
        assertEquals(1400, normalizeReq.maxTokens)
        assertEquals(listOf(ChatRole.USER), prepareReq.messages.map { it.role })
        assertTrue(prepareReq.jsonMode)
        assertEquals(AiTaskProfile.REASONING, prepareReq.profile)
        assertEquals(0.35, prepareReq.temperature, 1e-9)
        // 0.4.59：第 1 步分镜单独请求（1800 token）
        assertEquals(1800, prepareReq.maxTokens)
        assertEquals("xike_step", prepareReq.jsonSchemaName)
        assertTrue(prepareReq.userText().contains("【分段输出·第二级：只写第 1 步分镜"))
        assertTrue(prepareReq.userText().contains(NORMALIZED_TEXT))
        assertTrue(prepareReq.userText().contains("最小值 -1（x=2），最大值 3（x=0）"))
        assertTrue(prepareReq.userText().contains("配方找顶点，再比较端点"))
        assertTrue(prepareReq.userText().contains("$...$"))
        assertTrue(prepareReq.userText().contains("$$...$$"))
        assertFalse(prepareReq.userText().contains("§"))

        // —— 阶段事件：RUNNING → DONE；中间事件顺序 Read → Normalized → Retrieved → Prepared ——
        assertEquals(
            listOf(
                LectureStage.READ to LectureStageStatus.RUNNING,
                LectureStage.READ to LectureStageStatus.DONE,
                LectureStage.NORMALIZE to LectureStageStatus.RUNNING,
                LectureStage.NORMALIZE to LectureStageStatus.DONE,
                // 未配置检索时 RETRIEVE 立即完成；配置检索后的并行顺序由 retrievalOkSeparatesSources... 覆盖
                LectureStage.RETRIEVE to LectureStageStatus.RUNNING,
                LectureStage.RETRIEVE to LectureStageStatus.DONE,
                LectureStage.PREPARE to LectureStageStatus.RUNNING,
                LectureStage.PREPARE to LectureStageStatus.DONE
            ),
            events.stages()
        )
        // 0.4.2：Progress 是实时进度的节拍播报，不计入「阶段结果事件」的顺序断言
        // 0.4.17：Activity 是真实流程时间线事件，同样不计入阶段结果事件
        val nonStage = events.filter {
            it !is LectureEvent.Stage && it !is LectureEvent.Progress && it !is LectureEvent.Activity &&
                it !is LectureEvent.Partial
        }
        // 未配置检索时：Read → Normalized → 检索无结果 → 大纲骨架（Prepared）→ 分镜草稿
        assertEquals(
            listOf("Read", "Normalized", "Retrieved", "Prepared"),
            nonStage.take(4).map { it::class.simpleName }
        )
        assertTrue((nonStage.last() as LectureEvent.LessonDraft).complete)
        assertTrue(events.indexOfFirst { it is LectureEvent.Read } < events.indexOfFirst { it is LectureEvent.Normalized })
        assertTrue(events.indexOfFirst { it is LectureEvent.Normalized } < events.indexOfFirst { it is LectureEvent.Retrieved })
        assertTrue(events.indexOfFirst { it is LectureEvent.Retrieved } < events.indexOfFirst { it is LectureEvent.Prepared })

        val read = nonStage[0] as LectureEvent.Read
        assertEquals(text.trim(), read.originalText)
        assertEquals("", read.ocrText)
        assertEquals(lesson.problem, (nonStage[1] as LectureEvent.Normalized).problem)
        val firstPrepared = events.filterIsInstance<LectureEvent.Prepared>().first()
        assertEquals(lesson.outline, firstPrepared.outline)
        assertEquals(lesson.title, firstPrepared.title)
        val retrieved = events.filterIsInstance<LectureEvent.Retrieved>().single()
        assertEquals(emptyList<LectureSource>(), retrieved.sources)
        assertTrue(retrieved.note.contains("未联网"))

        // —— 教案字段 ——
        assertEquals("微课：二次函数的最值", lesson.title)
        assertEquals("高中数学", lesson.subject) // subjectHint 优先于 AI 返回的「数学」
        assertEquals(text.trim(), lesson.originalText)
        assertEquals(at, lesson.createdAt)
        assertFalse(lesson.demo)
        assertEquals(emptyList<LectureSource>(), lesson.sources)
        assertTrue(lesson.retrievalNote.contains("未联网"))
        assertEquals(4, lesson.steps.size)
        assertEquals(
            listOf("读题：圈出条件", "配方：找顶点", "对称轴与单调性", "比较端点收束"),
            lesson.steps.map { it.title }
        )
        assertEquals(4, lesson.outline.size)
        assertEquals(lesson.steps.map { LectureOutlineItem(it.title, it.estimatedSeconds) }, lesson.outline)
        assertEquals(86, lesson.totalSeconds)

        assertEquals("二次函数在闭区间上的最值", lesson.problem.title)
        assertEquals("高中数学", lesson.problem.subject)
        assertEquals(NORMALIZED_TEXT, lesson.problem.normalizedText)
        assertEquals(listOf("二次函数的配方法", "闭区间上的最值", "对称轴与单调性"), lesson.problem.knowledgePoints)
        assertEquals("最小值 -1（x=2），最大值 3（x=0）", lesson.problem.answer)
        assertEquals("配方找顶点，再比较端点", lesson.problem.keyMethod)
        assertEquals("中等", lesson.problem.difficulty)

        val graph = lesson.steps[0].visual
        assertEquals("graph", graph.type)
        assertEquals("x^2-4x+3", graph.expression)
        assertEquals(-1.0, graph.xMin, 0.0)
        assertEquals(4.0, graph.xMax, 0.0)
        assertEquals(-2.0, graph.yMin!!, 0.0)
        assertEquals(5.0, graph.yMax!!, 0.0)
        assertEquals(1, graph.markers.size)
        assertEquals(2.0, graph.markers[0].x, 0.0)
        assertEquals("顶点", graph.markers[0].label)
        assertEquals("函数图像", graph.caption)
        assertEquals("none", lesson.steps[1].visual.type)

        val line = lesson.steps[2].visual
        assertEquals("number_line", line.type)
        assertEquals(3, line.markers.size)
        assertEquals(2, line.ranges.size)
        assertEquals(0.0, line.ranges[0].from, 0.0)
        assertEquals(2.0, line.ranges[0].to, 0.0)
        assertEquals("递减", line.ranges[0].label)
        assertEquals("none", lesson.steps[3].visual.type)
        assertEquals("f(x)=x^2-4x+3", lesson.steps[0].formula)
        assertEquals("读题：圈出条件", lesson.outline[0].title)

        // —— Stage note ——
        val stageEvents = events.filterIsInstance<LectureEvent.Stage>()
        assertEquals("已读取输入的题目文字", stageEvents.first { it.stage == LectureStage.READ && it.status == LectureStageStatus.DONE }.note)
        assertEquals(lesson.retrievalNote, stageEvents.first { it.stage == LectureStage.RETRIEVE && it.status == LectureStageStatus.DONE }.note)
        assertTrue(stageEvents.last().note.contains("4 步"))
    }

    // ------------------------------------------------------------------
    // 1b. 0.4.2 实时进度：AI 慢的时候必须持续播报「正在做什么」
    // ------------------------------------------------------------------

    @Test
    fun slowAiEmitsProgressHeartbeatWithHints() = runBlocking {
        val ai = FakeLectureAi(delayMs = 60L)
        val events = mutableListOf<LectureEvent>()
        // 节拍调到 20ms，模拟慢 AI（每次调用 60ms）即可收到多次播报
        val result = LecturePipeline(ai, null, null, progressIntervalMs = 20L)
            .run(LectureInput(text = "求二次函数最值", subjectHint = "高中数学"), events::add)

        assertTrue(result is LectureResult.Success)
        val progress = events.filterIsInstance<LectureEvent.Progress>()
        assertTrue("应至少收到两次实时播报，实际 " + progress.size, progress.size >= 2)
        // 播报必须带「在做什么」的缩略说明，且阶段是流程里真实存在的阶段
        assertTrue(progress.all { it.headline.isNotBlank() })
        assertTrue(progress.any { it.stage == LectureStage.PREPARE })
        // 节拍事件不打断既有阶段顺序：Stage(RUNNING) 一定先于该阶段的播报
        val prepareRunning = events.indexOfFirst {
            it is LectureEvent.Stage && it.stage == LectureStage.PREPARE && it.status == LectureStageStatus.RUNNING
        }
        assertTrue(prepareRunning >= 0)
        assertTrue(events.indexOfFirst { it is LectureEvent.Progress && it.stage == LectureStage.PREPARE } > prepareRunning)
        // 流程结束后不再有播报：最后一条事件必须是阶段结论
        assertTrue(events.last() is LectureEvent.Stage)
    }

    // ------------------------------------------------------------------
    // 2. 无 subjectHint 用 AI 学科；标题空时兜底题干前 18 字
    // ------------------------------------------------------------------

    @Test
    fun subjectHintAndBlankTitleFallbacks() = runBlocking {
        val stem = "已知函数 f(x)=x^2-4x+3，x∈[0,3]，求它的最大值和最小值。"
        val ai = FakeLectureAi(
            normalizeResult = AiResult.Success(normalizeJson(title = "", subject = "物理", normalizedText = stem)),
            prepareResult = AiResult.Success(prepareJson(title = "   "))
        )
        val result = LecturePipeline(ai, null, null) { 1L }.run(LectureInput(text = stem))
        assertTrue(result is LectureResult.Success)
        val lesson = (result as LectureResult.Success).lesson
        assertEquals("物理", lesson.subject)
        assertEquals(stem.take(18), lesson.problem.title)
        assertEquals(stem.take(18), lesson.title)
        assertEquals(stem, lesson.problem.normalizedText)
    }

    // ------------------------------------------------------------------
    // 3. 图片 OCR happy path
    // ------------------------------------------------------------------

    @Test
    fun ocrSuccessReplacesAndMergesText() = runBlocking {
        val ai = FakeLectureAi()
        val ocr = FakeOcr(result = OcrResult.Success("已知 f(x)=x^2-4x+3，x∈[0,3]"))
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(ai, null, ocr) { 0L }
            .run(LectureInput(text = "求最大值和最小值", imageBase64Jpeg = "BASE64_JPEG"), events::add)

        assertTrue(result is LectureResult.Success)
        assertEquals(listOf("BASE64_JPEG" to "求最大值和最小值"), ocr.calls)
        val read = events.filterIsInstance<LectureEvent.Read>().single()
        assertEquals("已知 f(x)=x^2-4x+3，x∈[0,3]\n\n求最大值和最小值", read.originalText)
        assertEquals("已知 f(x)=x^2-4x+3，x∈[0,3]", read.ocrText)
        val readDone = events.filterIsInstance<LectureEvent.Stage>()
            .first { it.stage == LectureStage.READ && it.status == LectureStageStatus.DONE }
        assertTrue(readDone.note.contains("OCR 模型（回退）"))
        val lesson = (result as LectureResult.Success).lesson
        assertEquals(read.originalText, lesson.originalText)
        // 0.4.59：normalize + 大纲 + 第 1 步 + 续写剩余 1 步
        assertEquals(4, ai.allRequestCount)
        assertEquals(4, lesson.steps.size)
    }

    @Test
    fun ocrSuccessWithoutInputTextUsesRecognizedTextOnly() = runBlocking {
        val ocr = FakeOcr(result = OcrResult.Success("  从图片识别出的题目  "))
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(FakeLectureAi(), null, ocr)
            .run(LectureInput(imageBase64Jpeg = "IMG"), events::add)

        assertTrue(result is LectureResult.Success)
        assertEquals(listOf("IMG" to ""), ocr.calls)
        val read = events.filterIsInstance<LectureEvent.Read>().single()
        assertEquals("从图片识别出的题目", read.originalText)
        assertEquals("从图片识别出的题目", read.ocrText)
        assertEquals("从图片识别出的题目", (result as LectureResult.Success).lesson.originalText)
    }

    @Test
    fun textOnlyInheritedModelBorrowsAutoVisionModelBeforeOcr() = runBlocking {
        // 0.4.16 回归：聊天里手选的是纯文本模型，但配置里另有可读图模型时，讲题必须借它读图，而不是直接失败/只走 OCR
        var capturedSelection: AiModelSelection? = AiModelSelection("placeholder", "should-be-null")
        val ai = FakeLectureAi(
            visionCapable = true,
            inheritedVision = false,
            completeHandler = { request ->
                val content = request.messages.first().content
                if (content is ChatContent.WithImage) {
                    capturedSelection = request.modelSelection
                    AiResult.Success(ChatResponse("图片里的题目：求 x^2-4x+3 的最值", 10, 10))
                } else {
                    AiResult.Failure.Disabled
                }
            }
        )
        val ocr = FakeOcr(result = OcrResult.Success("不应调用 OCR"))
        val events = mutableListOf<LectureEvent>()
        val inherited = AiModelSelection("y-api", "text-only-chat-model")
        val result = LecturePipeline(ai, null, ocr)
            .run(LectureInput(imageBase64Jpeg = "IMG", inheritedModel = inherited), events::add)

        assertTrue("result=$result", result is LectureResult.Success)
        assertEquals(null, capturedSelection)
        assertTrue(ocr.calls.isEmpty())
        val read = events.filterIsInstance<LectureEvent.Read>().single()
        assertEquals("图片里的题目：求 x^2-4x+3 的最值", read.originalText)
        val readDone = events.filterIsInstance<LectureEvent.Stage>()
            .first { it.stage == LectureStage.READ && it.status == LectureStageStatus.DONE }
        assertTrue(readDone.note.contains("自动选择"))
        assertEquals("图片里的题目：求 x^2-4x+3 的最值", (result as LectureResult.Success).lesson.originalText)
    }

    // ------------------------------------------------------------------
    // 4. OCR 未配置 / OCR 失败
    // ------------------------------------------------------------------

    @Test
    fun ocrNotConfiguredWithoutTextFailsReadWithSettingsHint() = runBlocking {
        val ai = FakeLectureAi()
        val ocr = FakeOcr(configured = false)
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(ai, null, ocr)
            .run(LectureInput(imageBase64Jpeg = "IMG"), events::add)

        assertTrue(result is LectureResult.Failure)
        val failure = result as LectureResult.Failure
        assertEquals(LectureStage.READ, failure.stage)
        assertTrue(failure.message.contains("设置"))
        assertTrue(failure.message.contains("OCR 模型"))
        assertTrue(failure.message.contains("直接输入"))
        assertEquals(0, ai.allRequestCount)
        assertEquals(0, ocr.calls.size)
        val stageEvents = events.filterIsInstance<LectureEvent.Stage>()
        assertEquals(LectureStage.READ to LectureStageStatus.RUNNING, stageEvents.first().let { it.stage to it.status })
        val last = stageEvents.last()
        assertEquals(LectureStage.READ, last.stage)
        assertEquals(LectureStageStatus.FAILED, last.status)
        assertEquals(failure.message, last.note)
        assertTrue(events.none { it is LectureEvent.Read || it is LectureEvent.Normalized })

        // ocrClient == null 也给出设置提示
        val events2 = mutableListOf<LectureEvent>()
        val r2 = LecturePipeline(FakeLectureAi(), null, null)
            .run(LectureInput(imageBase64Jpeg = "IMG"), events2::add)
        assertTrue(r2 is LectureResult.Failure)
        val f2 = r2 as LectureResult.Failure
        assertEquals(LectureStage.READ, f2.stage)
        assertTrue(f2.message.contains("设置"))
        assertTrue(f2.message.contains("OCR 模型"))
        val last2 = events2.last() as LectureEvent.Stage
        assertTrue(last2.stage == LectureStage.READ && last2.status == LectureStageStatus.FAILED)
    }

    @Test
    fun ocrNotConfiguredWithTextUsesInputTextAndNotesFallback() = runBlocking {
        val ai = FakeLectureAi()
        val ocr = FakeOcr(configured = false)
        val events = mutableListOf<LectureEvent>()
        val text = "已知函数 f(x)=x^2-4x+3，x∈[0,3]，求最值。"
        val result = LecturePipeline(ai, null, ocr)
            .run(LectureInput(text = text, imageBase64Jpeg = "IMG"), events::add)

        assertTrue(result is LectureResult.Success)
        assertEquals(0, ocr.calls.size)
        val read = events.filterIsInstance<LectureEvent.Read>().single()
        assertEquals(text, read.originalText)
        assertEquals("", read.ocrText)
        val readDone = events.filterIsInstance<LectureEvent.Stage>()
            .first { it.stage == LectureStage.READ && it.status == LectureStageStatus.DONE }
        assertEquals("当前模型不支持图片输入，且 OCR 未配置；已用输入的题目文字", readDone.note)
        assertEquals(4, ai.allRequestCount)
    }

    @Test
    fun ocrFailureWithTextFallsBackAndWithoutTextFails() = runBlocking {
        val text = "已知函数 f(x)=x^2-4x+3，x∈[0,3]，求最值。"

        // 有文字：OCR Failure → 继续用文字，note 记录原因
        val ocrFail = FakeOcr(result = OcrResult.Failure("识别超时，请重试"))
        val ai = FakeLectureAi()
        val events = mutableListOf<LectureEvent>()
        val ok = LecturePipeline(ai, null, ocrFail)
            .run(LectureInput(text = text, imageBase64Jpeg = "IMG"), events::add)
        assertTrue(ok is LectureResult.Success)
        val read = events.filterIsInstance<LectureEvent.Read>().single()
        assertEquals(text, read.originalText)
        assertEquals("", read.ocrText)
        val readDone = events.filterIsInstance<LectureEvent.Stage>()
            .first { it.stage == LectureStage.READ && it.status == LectureStageStatus.DONE }
        assertTrue(readDone.note.contains("图片识别失败"))
        assertTrue(readDone.note.contains("识别超时"))
        assertEquals(1, ocrFail.calls.size)
        assertEquals(4, ai.allRequestCount)

        // 无文字：OCR Failure → READ Failure（保留 OCR 的 message）
        val eventsFail = mutableListOf<LectureEvent>()
        val failResult = LecturePipeline(FakeLectureAi(), null, FakeOcr(result = OcrResult.Failure("识别超时，请重试")))
            .run(LectureInput(imageBase64Jpeg = "IMG"), eventsFail::add)
        assertTrue(failResult is LectureResult.Failure)
        val fail = failResult as LectureResult.Failure
        assertEquals(LectureStage.READ, fail.stage)
        assertEquals("识别超时，请重试", fail.message)
        assertEquals(LectureStageStatus.FAILED, (eventsFail.last() as LectureEvent.Stage).status)

        // OCR 抛异常：有文字时同样回退到输入文字
        val throwingOcr = FakeOcr(error = RuntimeException("ocr crashed"))
        val events2 = mutableListOf<LectureEvent>()
        val ok2 = LecturePipeline(FakeLectureAi(), null, throwingOcr)
            .run(LectureInput(text = text, imageBase64Jpeg = "IMG"), events2::add)
        assertTrue(ok2 is LectureResult.Success)
        val readDone2 = events2.filterIsInstance<LectureEvent.Stage>()
            .first { it.stage == LectureStage.READ && it.status == LectureStageStatus.DONE }
        assertTrue(readDone2.note.contains("图片识别失败"))
        assertTrue(readDone2.note.contains("ocr crashed"))
    }

    @Test
    fun emptyInputFailsReadWithClearMessage() = runBlocking {
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(FakeLectureAi(), null, null).run(LectureInput(), events::add)
        assertTrue(result is LectureResult.Failure)
        val failure = result as LectureResult.Failure
        assertEquals(LectureStage.READ, failure.stage)
        assertEquals("请先输入题目或选择题目图片", failure.message)
        assertEquals(LectureStageStatus.FAILED, (events.last() as LectureEvent.Stage).status)
        val stageEvents = events.filterIsInstance<LectureEvent.Stage>()
        assertEquals(listOf(LectureStageStatus.RUNNING, LectureStageStatus.FAILED), stageEvents.map { it.status })
    }

    // ------------------------------------------------------------------
    // 5. 检索：Ok → sources；Disabled / Failed / null / 抛异常 → 仍成功
    // ------------------------------------------------------------------

    @Test
    fun retrievalDisabledFailedOrMissingStillSucceeds() = runBlocking {
        val cases: List<Pair<String, WebSearchClient?>> = listOf(
            "null" to null,
            "disabled" to FakeWebSearch(SearchOutcome.Disabled),
            "failed" to FakeWebSearch(SearchOutcome.Failed("检索服务超时")),
            "throws" to FakeWebSearch(error = RuntimeException("search crashed"))
        )
        for ((name, web) in cases) {
            val ai = FakeLectureAi()
            val events = mutableListOf<LectureEvent>()
            val result = LecturePipeline(ai, web, null) { 5L }
                .run(LectureInput(text = "求二次函数最值"), events::add)
            assertTrue("$name: $result", result is LectureResult.Success)
            val lesson = (result as LectureResult.Success).lesson
            assertTrue("$name sources", lesson.sources.isEmpty())
            assertTrue("$name note=" + lesson.retrievalNote, lesson.retrievalNote.startsWith("未联网"))
            val retrieved = events.filterIsInstance<LectureEvent.Retrieved>().single()
            assertTrue(retrieved.sources.isEmpty())
            assertEquals(lesson.retrievalNote, retrieved.note)
            val retrieveDone = events.filterIsInstance<LectureEvent.Stage>()
                .first { it.stage == LectureStage.RETRIEVE && it.status == LectureStageStatus.DONE }
            assertEquals(lesson.retrievalNote, retrieveDone.note)
            assertTrue(events.any { it is LectureEvent.Stage && it.stage == LectureStage.PREPARE && it.status == LectureStageStatus.DONE })
            assertTrue(events.none { it is LectureEvent.Stage && it.status == LectureStageStatus.FAILED })
            assertEquals(4, ai.allRequestCount)
        }
        // 具体的失败原因会进入 note
        val failedResult = LecturePipeline(FakeLectureAi(), FakeWebSearch(SearchOutcome.Failed("检索服务超时")), null)
            .run(LectureInput(text = "题目"))
        assertEquals(
            "未联网：检索服务超时",
            (failedResult as LectureResult.Success).lesson.retrievalNote
        )
    }

    @Test
    fun retrievalOkAttachesSourcesAndPreparePromptUsesTruncatedSnippets() = runBlocking {
        val longSnippet = "二次函数在闭区间上的最值：先配方求顶点，再比较端点。".repeat(20)
        val hits = (1..5).map { i ->
            SearchHit("资料$i", "https://example.com/$i", if (i == 1) longSnippet else "摘要$i")
        }
        val web = FakeWebSearch(SearchOutcome.Ok(hits, "tavily"))
        val ai = FakeLectureAi()
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(ai, web, null) { 0L }
            .run(LectureInput(text = "求二次函数最值"), events::add)

        assertTrue(result is LectureResult.Success)
        val lesson = (result as LectureResult.Success).lesson
        assertEquals(1, web.queries.size)
        val (query, maxResults) = web.queries.single()
        assertEquals(4, maxResults)
        assertEquals(
            listOf("数学", "二次函数在闭区间上的最值", "二次函数的配方法", "闭区间上的最值", "对称轴与单调性").joinToString(" "),
            query
        )
        assertEquals(4, lesson.sources.size)
        assertEquals(listOf("资料1", "资料2", "资料3", "资料4"), lesson.sources.map { it.title })
        assertEquals("https://example.com/1", lesson.sources[0].url)
        assertEquals(longSnippet, lesson.sources[0].snippet)
        assertEquals("tavily", lesson.sources[0].provider)
        assertEquals("已联网检索 4 条（tavily）", lesson.retrievalNote)

        val retrieved = events.filterIsInstance<LectureEvent.Retrieved>().single()
        assertEquals(lesson.sources, retrieved.sources)
        assertEquals(lesson.retrievalNote, retrieved.note)
        assertEquals(
            lesson.retrievalNote,
            events.filterIsInstance<LectureEvent.Stage>()
                .first { it.stage == LectureStage.RETRIEVE && it.status == LectureStageStatus.DONE }.note
        )

        // 0.4.59：检索与大纲并行，结果在大纲完成后喂入第 1 步分镜 prompt
        val preparePrompt = ai.jsonRequests.first { it.userText().contains("【分段输出·第二级") }.userText()
        assertTrue(preparePrompt.contains("资料1"))
        assertTrue(preparePrompt.contains("https://example.com/1"))
        assertTrue(preparePrompt.contains(longSnippet.take(300)))
        assertFalse(preparePrompt.contains(longSnippet.take(301)))
        assertTrue(preparePrompt.contains("摘要2"))
        assertFalse(preparePrompt.contains("摘要5"))
    }

    // ------------------------------------------------------------------
    // 6. JSON 容错：围栏 + 前后说明；completeJsonObject 解析失败后的 complete 回退
    // ------------------------------------------------------------------

    @Test
    fun fencedAndNoisyRawJsonFromParseFailureIsStillParsed() = runBlocking {
        val normalizeWrapped = "好的，这是规范后的题目：\n```json\n" + normalizeJson().toString() + "\n```\n请查收。"
        val prepareWrapped = "备课结果如下：\n```json\n" + prepareJson().toString() + "\n```\n以上。"
        val ai = FakeLectureAi(
            normalizeResult = AiResult.Failure.Parse(normalizeWrapped),
            prepareResult = AiResult.Failure.Parse(prepareWrapped)
        )
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(ai, null, null) { 1L }
            .run(LectureInput(text = "求二次函数最值"), events::add)

        assertTrue("result=$result", result is LectureResult.Success)
        val lesson = (result as LectureResult.Success).lesson
        assertEquals(4, lesson.steps.size)
        assertEquals("微课：二次函数的最值", lesson.title)
        assertEquals(NORMALIZED_TEXT, lesson.problem.normalizedText)
        // 0.4.59：normalize + 大纲 + 第 1 步 + 续写第 4 步
        assertEquals(4, ai.jsonRequests.size)
        assertEquals(0, ai.completeRequests.size)
    }

    @Test
    fun completeFallbackExtractsJsonFromNoisyPlainText() = runBlocking {
        val ai = FakeLectureAi(
            normalizeResult = AiResult.Failure.Parse("这不是 JSON"),
            prepareResult = AiResult.Failure.Parse("也不是 JSON"),
            completeHandler = { req ->
                if (req.userText().contains("【题目重写要求】")) {
                    AiResult.Success(
                        ChatResponse("这是规范题：\n" + normalizeJson().toString() + "\n希望有帮助。", 10, 20)
                    )
                } else {
                    AiResult.Success(ChatResponse("```json\n" + prepareJson().toString() + "\n```", 10, 20))
                }
            }
        )
        val result = LecturePipeline(ai, null, null) { 3L }.run(LectureInput(text = "求二次函数最值"))

        assertTrue("result=$result", result is LectureResult.Success)
        val lesson = (result as LectureResult.Success).lesson
        assertEquals(4, lesson.steps.size)
        assertEquals(3L, lesson.createdAt)
        // 0.4.59：normalize / 大纲 / 第 1 步 / 续写 各一次 json + 一次纯文本回退
        assertEquals(4, ai.jsonRequests.size)
        assertEquals(4, ai.completeRequests.size)
        assertTrue(ai.completeRequests.all { !it.jsonMode })
        assertTrue(ai.completeRequests.all { it.profile == AiTaskProfile.REASONING })
        assertTrue(ai.completeRequests[0].userText().contains("【题目重写要求】"))
        assertTrue(ai.completeRequests[2].userText().contains("【教学要求（务必逐条落实）】"))
    }

    // ------------------------------------------------------------------
    // 7. 备课失败 / 规范化失败 / AI 异常
    // ------------------------------------------------------------------

    @Test
    fun firstSegmentRetriesOnceWhenTooFewStepsThenSucceeds() = runBlocking {
        var prepareCalls = 0
        val ai = FakeLectureAi(jsonHandler = { req ->
            val u = req.userText()
            when {
                u.contains("【题目重写要求】") -> AiResult.Success(DEFAULT_NORMALIZE)
                u.contains("【分段输出·第二级") -> {
                    prepareCalls++
                    if (prepareCalls == 1) AiResult.Success(prepareJson(steps = emptyList()))
                    else AiResult.Success(DEFAULT_PREPARE)
                }
                u.contains("【续写要求】") -> {
                    val all = defaultSteps()
                    val section = u.substringAfter("【本次只写这").substringBefore("【续写要求】")
                    val wanted = Regex("""(?m)^\d+\.\s*(.+?)\s*$""").findAll(section)
                        .map { it.groupValues[1].trim() }.toSet()
                    AiResult.Success(prepareJson(steps = all.filter { it.str("title").trim() in wanted }))
                }
                else -> AiResult.Failure.Parse("unexpected prompt")
            }
        })
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(ai, null, null).run(LectureInput(text = "求最值"), events::add)

        assertTrue(result is LectureResult.Success)
        assertEquals(2, prepareCalls)
        val acts = events.filterIsInstance<LectureEvent.Activity>()
        assertTrue(acts.any { it.text.contains("第 1 步分镜为空") })
        assertTrue(acts.any { it.text.contains("重试写第 1 步分镜") })
        assertTrue(events.last() is LectureEvent.Stage)
    }

    @Test
    fun activityEventsReportRealStepsInOrder() = runBlocking {
        val ai = FakeLectureAi()
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(ai, null, null).run(
            LectureInput(text = "已知函数 f(x)=x^2-4x+3，x∈[0,3]，求最值。", subjectHint = "高中数学"),
            events::add
        )
        assertTrue(result is LectureResult.Success)
        val acts = events.filterIsInstance<LectureEvent.Activity>()
        assertTrue(acts.any { it.stage == LectureStage.READ && it.text.contains("读取输入题目文字") && it.done })
        assertTrue(acts.any { it.stage == LectureStage.NORMALIZE && it.text.contains("提交题目重写与独立求解") && !it.done })
        assertTrue(acts.any { it.stage == LectureStage.NORMALIZE && it.text.contains("规范题完成") && it.done })
        assertTrue(acts.any { it.stage == LectureStage.PREPARE && it.text.contains("第一级：生成整课大纲") })
        assertTrue(acts.any { it.stage == LectureStage.PREPARE && it.text.contains("整课大纲完成") && it.done })
        assertTrue(acts.any { it.stage == LectureStage.PREPARE && it.text.contains("第二级：写第 1 步分镜") })
        assertTrue(acts.any { it.stage == LectureStage.PREPARE && it.text.contains("第 1 步分镜就绪") && it.done })
        assertTrue(acts.any { it.stage == LectureStage.PREPARE && it.text.contains("教案完成") && it.done })
        // 所有 Activity 都带真实阶段且最终仍是 Stage 事件收尾
        assertTrue(acts.all { it.stage in LectureStage.values() })
        assertTrue(events.last() is LectureEvent.Stage)
    }

    @Test
    fun insufficientStepsFailsPrepare() = runBlocking {
        val twoSteps = defaultSteps().take(2)
        val ai = FakeLectureAi(prepareResult = AiResult.Success(prepareJson(steps = twoSteps)))
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(ai, null, null) { 0L }
            .run(LectureInput(text = "求最值"), events::add)

        assertTrue(result is LectureResult.Failure)
        val failure = result as LectureResult.Failure
        assertEquals(LectureStage.PREPARE, failure.stage)
        assertEquals("备课失败：教案步骤不足", failure.message)
        val last = events.last() as LectureEvent.Stage
        assertEquals(LectureStage.PREPARE, last.stage)
        assertEquals(LectureStageStatus.FAILED, last.status)
        assertEquals(failure.message, last.note)
        assertTrue(events.none { it is LectureEvent.Prepared })
        assertTrue(events.any { it is LectureEvent.Stage && it.stage == LectureStage.PREPARE && it.status == LectureStageStatus.RUNNING })
        // 0.4.17：首段步骤不足会自动重试一次，因此是 normalize + 2 次 prepare
        assertEquals(3, ai.allRequestCount)

        // 空旁白步骤被过滤后不足 3 步，同样失败（不会把空步骤算进去）
        val mixed = listOf(
            defaultSteps()[0],
            stepJson(title = "空白旁白", narration = "   ", board = "x"),
            defaultSteps()[1]
        )
        val ai2 = FakeLectureAi(prepareResult = AiResult.Success(prepareJson(steps = mixed)))
        val r2 = LecturePipeline(ai2, null, null).run(LectureInput(text = "求最值"))
        assertTrue(r2 is LectureResult.Failure)
        val f2 = r2 as LectureResult.Failure
        assertEquals(LectureStage.PREPARE, f2.stage)
        assertEquals("备课失败：教案步骤不足", f2.message)
    }

    @Test
    fun missingNormalizedTextFailsNormalizeWithSpecificMessage() = runBlocking {
        val ai = FakeLectureAi(normalizeResult = AiResult.Success(normalizeJson(normalizedText = "  ")))
        val events = mutableListOf<LectureEvent>()
        val result = LecturePipeline(ai, null, null).run(LectureInput(text = "题目"), events::add)

        assertTrue(result is LectureResult.Failure)
        val failure = result as LectureResult.Failure
        assertEquals(LectureStage.NORMALIZE, failure.stage)
        assertEquals("题目重写失败：AI 未返回规范题目", failure.message)
        val last = events.last() as LectureEvent.Stage
        assertEquals(LectureStage.NORMALIZE, last.stage)
        assertEquals(LectureStageStatus.FAILED, last.status)
        assertEquals(failure.message, last.note)
        assertTrue(events.none { it is LectureEvent.Normalized || it is LectureEvent.Retrieved })
        // 0.4.47：schema 校验失败（缺 normalizedText）会带原始输出与错误反馈重试一次
        assertEquals(2, ai.allRequestCount)
        assertEquals(0, ai.completeRequests.size)
    }

    @Test
    fun aiFailuresBecomeFailureResultsWithoutThrowing() = runBlocking {
        // NORMALIZE：json 请求与 fallback complete 都网络失败
        val netAi = FakeLectureAi(
            normalizeResult = AiResult.Failure.Network(IOException("socket timeout")),
            completeHandler = { AiResult.Failure.Network(IOException("socket timeout")) }
        )
        val events = mutableListOf<LectureEvent>()
        val r1 = LecturePipeline(netAi, null, null).run(LectureInput(text = "题目"), events::add)
        assertTrue(r1 is LectureResult.Failure)
        val f1 = r1 as LectureResult.Failure
        assertEquals(LectureStage.NORMALIZE, f1.stage)
        assertTrue(f1.message.contains("题目重写失败"))
        assertTrue(f1.message.contains("socket timeout"))
        assertEquals(LectureStageStatus.FAILED, (events.last() as LectureEvent.Stage).status)
        // 0.4.56：流式请求直接返回网络失败，不再额外补打一次非流式请求
        assertEquals(1, netAi.allRequestCount)

        // PREPARE：JSON 非法，fallback 仍是自然语言
        val badAi = FakeLectureAi(
            prepareResult = AiResult.Failure.Parse("not json"),
            completeHandler = { AiResult.Success(ChatResponse("抱歉，我无法输出 JSON。", 1, 1)) }
        )
        val r2 = LecturePipeline(badAi, null, null).run(LectureInput(text = "题目"))
        assertTrue(r2 is LectureResult.Failure)
        val f2 = r2 as LectureResult.Failure
        assertEquals(LectureStage.PREPARE, f2.stage)
        assertTrue("message=" + f2.message, f2.message.startsWith("备课失败"))

        // 客户端直接抛异常也被收成 Failure
        val throwAi = object : AiClient {
            override suspend fun isConfigured(): Boolean = true
            override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> =
                throw IllegalStateException("boom")
            override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> =
                throw IllegalStateException("boom")
        }
        val r3 = LecturePipeline(throwAi, null, null).run(LectureInput(text = "题目"))
        assertTrue(r3 is LectureResult.Failure)
        val f3 = r3 as LectureResult.Failure
        assertEquals(LectureStage.NORMALIZE, f3.stage)
        assertTrue(f3.message.contains("boom"))
    }

    // ------------------------------------------------------------------
    // 8. 教案解析：outline / estimatedSeconds 兜底、visual 防御
    // ------------------------------------------------------------------

    @Test
    fun outlineAndSecondsFallBackWhenAiOmitsThem() = runBlocking {
        val steps = listOf(
            stepJson(title = "第一步", narration = "读".repeat(25), board = "a"),
            stepJson(title = "第二步", narration = "读".repeat(100), board = "b", estimatedSeconds = 18),
            stepJson(title = "第三步", narration = "读".repeat(500), board = "c")
        )
        val ai = FakeLectureAi(
            prepareResult = AiResult.Success(
                buildJsonObject {
                    put("title", "无大纲的课")
                    put("steps", JsonArray(steps))
                }
            )
        )
        val result = LecturePipeline(ai, null, null).run(LectureInput(text = "题目"))
        assertTrue(result is LectureResult.Success)
        val lesson = (result as LectureResult.Success).lesson
        // 25 字 → 5s 夹到 12；100 字 → 20s；500 字 → 100s 夹到 90；显式的 18 保留
        assertEquals(listOf(12, 18, 90), lesson.steps.map { it.estimatedSeconds })
        assertEquals(listOf("第一步", "第二步", "第三步"), lesson.outline.map { it.title })
        assertEquals(listOf(12, 18, 90), lesson.outline.map { it.seconds })
        assertEquals("无大纲的课", lesson.title)
    }

    @Test
    fun malformedVisualsAreDegradedWithoutDroppingTheLesson() = runBlocking {
        val steps = listOf(
            defaultSteps()[0], // valid graph
            stepJson(
                title = "未知类型",
                narration = "这一步的可视化类型不在允许的集合里，应当退化为只有板书。",
                board = "未知类型",
                visual = buildJsonObject { put("type", "pie"); put("caption", "饼图") }
            ),
            stepJson(
                title = "坏的函数式",
                narration = "函数表达式非法时应当退化为只有板书，不能影响整节课。",
                board = "非法表达式",
                visual = graphJson(expression = "sqrt(")
            ),
            stepJson(
                title = "空的数轴",
                narration = "数轴没有标记也没有区间时也应当安全退化，不能影响整节课。",
                board = "空数轴",
                visual = buildJsonObject {
                    put("type", "number_line")
                    put("xMin", 0.0)
                    put("xMax", 1.0)
                }
            ),
            stepJson(
                title = "空的几何",
                narration = "几何点集为空的时候同样只显示板书，不能影响整节课。",
                board = "空几何",
                visual = buildJsonObject {
                    put("type", "geometry")
                    put("points", JsonArray(emptyList<JsonPrimitive>()))
                    put("segments", JsonArray(emptyList<JsonPrimitive>()))
                }
            ),
            stepJson(
                title = "坏的柱状图",
                narration = "柱状图数值不是数字的时候也应当被安全过滤，不能影响整节课。",
                board = "坏柱状图",
                visual = buildJsonObject {
                    put("type", "bars")
                    put("bars", JsonArray(listOf(buildJsonObject { put("label", "甲"); put("value", "oops") })))
                }
            ),
            stepJson(
                title = "越界坐标",
                narration = "图像的自变量范围反过来的时候也应当退化为只有板书。",
                board = "xMin 大于 xMax",
                visual = graphJson(expression = "x^2", xMin = 3.0, xMax = 1.0)
            )
        )
        val ai = FakeLectureAi(prepareResult = AiResult.Success(prepareJson(steps = steps)))
        val result = LecturePipeline(ai, null, null).run(LectureInput(text = "题目"))
        assertTrue("result=$result", result is LectureResult.Success)
        val lesson = (result as LectureResult.Success).lesson

        // 单个 visual 异常不会丢整课/丢步骤
        assertEquals(7, lesson.steps.size)
        assertEquals(
            listOf("读题：圈出条件", "未知类型", "坏的函数式", "空的数轴", "空的几何", "坏的柱状图", "越界坐标"),
            lesson.steps.map { it.title }
        )
        val allowed = setOf("none", "graph", "number_line", "geometry", "bars")
        lesson.steps.forEach { assertTrue(it.visual.type in allowed) }
        assertEquals("graph", lesson.steps[0].visual.type)
        assertEquals("none", lesson.steps[1].visual.type)
        assertEquals("none", lesson.steps[2].visual.type)
        assertEquals("none", lesson.steps[3].visual.type)
        assertEquals("none", lesson.steps[4].visual.type)
        assertEquals("none", lesson.steps[5].visual.type)
        assertEquals("none", lesson.steps[6].visual.type)
        assertEquals(7, lesson.outline.size)
    }

    @Test
    fun conversationContextIsSharedIntoNormalizeAndPreparePrompts() = runBlocking {
        val ai = FakeLectureAi()
        val ctx = "学生：上一题我们刚讲过对称轴，老师：先配方法再比较端点。"
        val r = LecturePipeline(ai, null, null) { 1_700_000_000_000L }
            .run(LectureInput(text = "那这道题呢？", subjectHint = "数学", conversationContext = ctx))
        assertTrue(r is LectureResult.Success)
        assertEquals(4, ai.jsonRequests.size)
        // normalize、大纲、第 1 步分镜都携带同一对话上文
        for (i in 0..2) {
            assertTrue(ai.jsonRequests[i].userText().contains("同一 AI 对话的上文"))
            assertTrue(ai.jsonRequests[i].userText().contains("先配方法再比较端点"))
        }
    }
}

private const val NORMALIZED_TEXT = "已知函数 f(x)=x^2-4x+3，x∈[0,3]，求 f(x) 的最大值和最小值。"

private fun ChatRequest.userText(): String =
    messages.mapNotNull { (it.content as? ChatContent.Text)?.text }.joinToString("\n")

private fun JsonObject.str(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

private fun List<LectureEvent>.stages(): List<Pair<LectureStage, LectureStageStatus>> =
    filterIsInstance<LectureEvent.Stage>().map { it.stage to it.status }

private val DEFAULT_NORMALIZE: JsonObject by lazy { testNormalizeJson() }
private val DEFAULT_PREPARE: JsonObject by lazy { testPrepareJson() }

private fun testNormalizeJson(): JsonObject = buildJsonObject {
    put("title", "二次函数在闭区间上的最值")
    put("subject", "数学")
    put("normalizedText", NORMALIZED_TEXT)
    put("knowledgePoints", JsonArray(listOf("二次函数的配方法", "闭区间上的最值", "对称轴与单调性").map { JsonPrimitive(it) }))
    put("answer", "最小值 -1（x=2），最大值 3（x=0）")
    put("keyMethod", "配方找顶点，再比较端点")
    put("difficulty", "中等")
}

private fun testPrepareJson(): JsonObject {
    val steps = listOf(
        buildJsonObject {
            put("title", "读题：圈出条件")
            put("narration", "先读懂题目。函数是 x 平方减四 x 加三，定义域是零到三这个闭区间，要求最大值和最小值。二次项系数是一，抛物线开口向上。")
            put("board", "已知 f(x)=x^2-4x+3，x∈[0,3]，求最大值与最小值。")
            put("formula", "f(x)=x^2-4x+3")
            put("estimatedSeconds", 20)
            put("keyPoint", "先定开口与区间")
            put("visual", buildJsonObject {
                put("type", "graph")
                put("expression", "x^2-4x+3")
                put("xMin", -1.0)
                put("xMax", 4.0)
                put("yMin", -2.0)
                put("yMax", 5.0)
                put("markers", JsonArray(listOf(buildJsonObject { put("x", 2.0); put("label", "顶点") })))
                put("caption", "函数图像")
            })
        },
        buildJsonObject {
            put("title", "配方：找顶点")
            put("narration", "配方以后得到 x 减二的平方减一，所以顶点坐标是二，负一，对称轴是 x 等于二。")
            put("board", "f(x)=(x-2)^2-1，顶点 (2,-1)，对称轴 x=2。")
            put("formula", "f(x)=(x-2)^2-1")
            put("estimatedSeconds", 22)
            put("keyPoint", "顶点 (2,-1)")
            put("visual", buildJsonObject { put("type", "none") })
        },
        buildJsonObject {
            put("title", "对称轴与单调性")
            put("narration", "对称轴是 x 等于二，落在零到三之间。开口向上，所以区间上先减后增，最小值在顶点取到。")
            put("board", "对称轴 x=2∈[0,3]；[0,2] 递减，[2,3] 递增。")
            put("formula", "x=2∈[0,3]")
            put("estimatedSeconds", 24)
            put("keyPoint", "顶点在区间内")
            put("visual", buildJsonObject {
                put("type", "number_line")
                put("xMin", -1.0)
                put("xMax", 4.0)
                put("markers", JsonArray(listOf(0.0, 2.0, 3.0).map { x ->
                    buildJsonObject { put("x", x); put("label", x.toString()) }
                }))
                put("ranges", JsonArray(listOf(
                    buildJsonObject { put("from", 0.0); put("to", 2.0); put("label", "递减") },
                    buildJsonObject { put("from", 2.0); put("to", 3.0); put("label", "递增") }
                )))
                put("caption", "区间 [0,3] 上先减后增")
            })
        },
        buildJsonObject {
            put("title", "比较端点收束")
            put("narration", "最后比较端点的值：零处等于三，三处等于零。三是最大，负一最小，所以最大值是三，最小值是负一。")
            put("board", "f(0)=3，f(3)=0，所以最大值 3，最小值 -1。")
            put("formula", "f(0)=3")
            put("estimatedSeconds", 20)
            put("keyPoint", "最大值 3，最小值 -1")
            put("visual", buildJsonObject { put("type", "none") })
        }
    )
    return buildJsonObject {
        put("title", "微课：二次函数的最值")
        put("outline", JsonArray(steps.map { s ->
            buildJsonObject {
                put("title", s.str("title"))
                put("seconds", s.str("estimatedSeconds").toIntOrNull() ?: 20)
            }
        }))
        put("steps", JsonArray(steps))
    }
}
