package com.tomato.clock.domain.lecture

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiErrorLibrary
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.AiStreamEvent
import com.tomato.clock.ai.AiTaskProfile
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.ai.InputModality
import com.tomato.clock.ai.describe
import com.tomato.clock.ai.web.SearchOutcome
import com.tomato.clock.ai.web.WebSearchClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.abs

/**
 * AI 讲题核心流水线：读题（文本/OCR）→ 题目重写规范化 → 联网检索 → 备课（分镜教案）。
 *
 * 设计约定：
 *  - 阶段顺序固定为 READ → NORMALIZE → RETRIEVE → PREPARE；动画授课（TEACH）由播放器负责。
 *  - 每个阶段：Stage(RUNNING) → 中间事件（Read/Normalized/Retrieved/Prepared）→ Stage(DONE, note)；
 *    失败时发 Stage(FAILED, msg) 并返回 LectureResult.Failure(stage, msg)。
 *  - 任何异常（AI / 检索 / OCR / 解析）都收成 Failure，不向调用方抛出。
 *  - 只做文本 JSON 调用，不触碰 ChatTools 协议；联网检索是可选增强，失败不影响备课。
 */
class LecturePipeline(
    private val aiClient: AiClient,
    private val webSearchClient: WebSearchClient?,
    private val ocrClient: OcrClient?,
    /** 实时进度播报节拍：每 1.1 秒轮换一句「正在做什么」，让运行页一直有东西在动 */
    private val progressIntervalMs: Long = 1_100L,
    /** 0.4.26：设置里单独指定的「读题模型」；返回 null 时回退到会话继承模型 */
    private val readModel: suspend () -> com.tomato.clock.ai.AiModelSelection? = { null },
    /** 0.4.35：学生个人错题本/复习卡片检索（本地，可为空） */
    private val personalKnowledge: PersonalKnowledgeBase? = null,
    /** 0.4.34：独立复算校验器；为空时跳过校验（保持旧单测/轻量场景行为） */
    private val answerChecker: LectureAnswerChecker? = null,
    /** 0.4.61：AI 错误库——智能归类失败原因、同类去重；下次同任务先注入避坑提示 */
    private val errorLibrary: AiErrorLibrary? = null,
    private val now: () -> Long = { System.currentTimeMillis() }
) {

    /** 单次 AI 调用硬超时：超时收成可读失败，避免无限等待看起来像卡死 */
    private val normalizeTimeoutMs = 120_000L
    private val prepareTimeoutMs = 240_000L
    /** 0.4.17：联网检索总超时——搜索服务挂住时不能拖住整个讲题流程 */
    private val retrievalTimeoutMs = 15_000L
    /** 0.4.65：单次讲题的模型调用预算——流式回退 × 纯文本回退 × 反馈重试 × 外层尝试是相乘关系，
     *  模型系统性输出坏 JSON 时最坏 20+ 次全量重生成；超预算直接熔断，不再继续烧 token。 */
    private val modelCallBudget = 20
    private var runCallCount = 0

    /** 模型调用前检查预算；超限返回熔断提示。每次讲题（run/readQuestionOnly）开始时清零。 */
    private fun budgetGuard(prefix: String): String? =
        if (runCallCount >= modelCallBudget) {
            prefix + "：本次讲题模型调用已达上限（防重试风暴熔断），请稍后重试，或换一个输出更稳定的模型"
        } else null

    private fun countCall() {
        runCallCount++
    }

    /**
     * 0.4.17：等待慢操作（AI / 检索 / OCR）期间按节拍发 [LectureEvent.Progress]。
     * 只播报真实的等待状态（[pending] 动作 + 真实已等待秒数），不再轮播猜出来的假动作。
     */
    private suspend fun <T> withProgress(
        stage: LectureStage,
        pending: String,
        detail: String = "",
        onEvent: (LectureEvent) -> Unit,
        block: suspend () -> T
    ): T = coroutineScope {
        val startedAt = now()
        val ticker = launch {
            while (isActive) {
                delay(progressIntervalMs)
                val waited = now() - startedAt
                val text = listOf(detail, "已等待 ${waited / 1000} 秒").filter { it.isNotBlank() }.joinToString(" · ")
                onEvent(LectureEvent.Progress(stage, pending, text, waited))
            }
        }
        try {
            block()
        } finally {
            ticker.cancel()
        }
    }

    /** 0.4.61/0.4.62：把 schema 校验问题智能归类后写入错误库（同任务同类只累加次数，并记录模型与样本）。 */
    private fun rememberValidationIssues(task: String, issues: List<String>, raw: String = "", model: String = "") {
        errorLibrary?.recordIssues(task, issues, raw, model)
    }

    /** 0.4.61/0.4.62：输出需自动修复 / 解析失败 / 超时，同样归类写入错误库。 */
    private fun rememberOutcomeError(task: String, outcome: JsonOutcome, message: String = "", model: String = "") {
        val lib = errorLibrary ?: return
        when (outcome) {
            is JsonOutcome.Ok -> if (outcome.repaired) lib.recordRepairs(task, outcome.repairs, outcome.raw, model)
            is JsonOutcome.Err -> {
                if (outcome.errorKind.isNotBlank()) {
                    lib.recordParseFailure(task, outcome.errorKind, outcome.raw, model)
                } else if (message.contains("超时")) {
                    lib.recordTimeout(task, outcome.raw, model)
                }
            }
        }
    }

    /** 0.4.61/0.4.62：读取某任务的历史易错提醒（含模型升级已修复判定），注入该任务提示词。 */
    private fun errorHints(task: String, model: String = ""): String =
        errorLibrary?.promptHints(task, model).orEmpty()

    suspend fun run(input: LectureInput, onEvent: (LectureEvent) -> Unit = {}): LectureResult {
        var stage = LectureStage.READ
        val cp = input.checkpoint ?: LectureCheckpoint()
        // 0.4.65：每次讲题重置模型调用预算（防重试风暴熔断）
        runCallCount = 0
        // 每次 run 使用独立的局部快照，不同讲题页并发时也不会互相串模型。
        val inherited = runCatching { readModel() }.getOrNull()
            ?: input.inheritedModel
            ?: runCatching { aiClient.currentModelSelection() }.getOrNull()
        val startedAt = now()
        val modelLabel = inherited?.model?.takeIf { it.isNotBlank() } ?: "自动选择模型"
        // 0.4.17：真实活动事件（带相对耗时），运行页按时间线逐条展示真实流程
        fun activity(
            stage: LectureStage,
            text: String,
            detail: String = "",
            done: Boolean = false,
            failed: Boolean = false
        ) {
            onEvent(LectureEvent.Activity(stage, text, detail, now() - startedAt, done, failed))
        }
        try {
            // ---------- A. READ：文本 / 图片 OCR ----------
            if (cp.readDone) {
                activity(LectureStage.READ, "复用断点：读题已完成", cp.readNote, done = true)
                onEvent(LectureEvent.Read(cp.raw, cp.ocrText))
                onEvent(LectureEvent.Stage(stage, LectureStageStatus.DONE, cp.readNote))
            } else {
                onEvent(LectureEvent.Stage(LectureStage.READ, LectureStageStatus.RUNNING))
            }
            val text = input.text.trim()
            val image = input.imageBase64Jpeg?.trim()?.takeIf { it.isNotEmpty() }
            var ocrText = ""
            var raw = text
            var readNote = if (text.isNotEmpty()) "已读取输入的题目文字" else ""

            if (!cp.readDone && image != null) {
                val ocr = ocrClient
                val ocrConfigured = if (ocr == null) false else runCatching { ocr.isConfigured() }.getOrDefault(false)
                // 0.4.16：读图引擎按「继承模型（若是多模态）→ 任意已配置多模态模型 → OCR 模型」依次尝试。
                // 旧逻辑只认聊天里继承的模型，一旦聊天选的是纯文本模型，图片就永远读不出来。
                val inheritedVision = inherited != null && runCatching {
                    aiClient.supportsInput(InputModality.IMAGE, inherited)
                }.getOrDefault(false)
                val anyVision = runCatching { aiClient.supportsInput(InputModality.IMAGE) }.getOrDefault(false)
                if (!inheritedVision && !anyVision && !ocrConfigured) {
                    if (text.isEmpty()) {
                        return fail(
                            stage,
                            "当前配置的模型不支持图片输入，也未配置 OCR 模型。请在设置里给一个可读图的模型点「图片探针」，或配置 OCR 模型，或直接输入题目文字。",
                            onEvent
                        )
                    }
                    raw = text
                    readNote = "当前模型不支持图片输入，且 OCR 未配置；已用输入的题目文字"
                    activity(LectureStage.READ, "未检测到可读图模型且 OCR 未配置", "已改用输入的题目文字", done = true)
                } else {
                    val imageKb = (image.length * 3L / 4L / 1024L).coerceAtLeast(1)
                    activity(LectureStage.READ, "收到题目图片（约 ${imageKb} KB），开始读题", if (text.isNotEmpty()) "附带手输补充 ${text.length} 字" else "")
                    var outcome: OcrResult? = null
                    var engine = ""
                    var lastError = ""
                    // 读图候选：继承模型优先；null = 交给 AiClient 自动挑选声明支持图片的模型
                    val visionAttempts = LinkedHashSet<com.tomato.clock.ai.AiModelSelection?>()
                    if (inheritedVision) visionAttempts += inherited
                    if (anyVision) visionAttempts += null
                    for (selection in visionAttempts) {
                        if (outcome != null) break
                        val label = if (selection != null) "当前多模态模型" else "多模态模型（自动选择）"
                        val modelName = selection?.model ?: "自动选择"
                        activity(LectureStage.READ, "调用${label}读题", "模型：$modelName")
                        val read = try {
                            withProgress(
                                LectureStage.READ,
                                "正在用${label}识别题图",
                                "模型：$modelName",
                                onEvent
                            ) { mainModelReadQuestion(image, text, selection, input.subjectHint) }
                        } catch (t: Throwable) {
                            OcrResult.Failure(t.message?.takeIf { it.isNotBlank() } ?: "多模态模型识别异常")
                        }
                        when (read) {
                            is OcrResult.Success -> {
                                val recognized = read.text.trim()
                                if (recognized.isNotEmpty()) {
                                    outcome = OcrResult.Success(recognized)
                                    engine = label
                                    activity(LectureStage.READ, "读题完成：识别 ${recognized.length} 字", "引擎：$label", done = true)
                                } else {
                                    lastError = listOfNotEmpty(lastError, "多模态模型未识别出文字")
                                    activity(LectureStage.READ, "该模型未识别出文字", "引擎：$label", failed = true)
                                }
                            }
                            is OcrResult.Failure -> {
                                lastError = listOfNotEmpty(lastError, read.message)
                                activity(LectureStage.READ, "该模型读图失败", read.message.take(160), failed = true)
                            }
                        }
                    }
                    if (outcome == null && ocrConfigured && ocr != null) {
                        activity(LectureStage.READ, "回退 OCR 模型识别题图", "主模型读图不可用，改用已配置 OCR 模型")
                        val ocrOutcome: OcrResult = try {
                            val hint = listOf(text, input.subjectHint.trim().takeIf { it.isNotEmpty() }?.let { "学科：$it" }.orEmpty())
                                .filter { it.isNotEmpty() }.joinToString("；")
                            withProgress(
                                LectureStage.READ,
                                "正在用 OCR 模型识别题图",
                                "OCR 回退",
                                onEvent
                            ) { ocr.recognize(image, hint = hint) }
                        } catch (t: Throwable) {
                            OcrResult.Failure(t.message?.takeIf { it.isNotBlank() } ?: "OCR 调用异常")
                        }
                        when (ocrOutcome) {
                            is OcrResult.Success -> {
                                val cleaned = cleanRecognizedText(ocrOutcome.text)
                                outcome = OcrResult.Success(cleaned, ocrOutcome.model)
                                engine = "OCR 模型（回退）"
                                activity(LectureStage.READ, "OCR 识别完成：${cleaned.length} 字", "引擎：OCR 模型", done = true)
                            }
                            is OcrResult.Failure -> {
                                lastError = listOfNotEmpty(lastError, ocrOutcome.message)
                                activity(LectureStage.READ, "OCR 识别失败", ocrOutcome.message.take(160), failed = true)
                            }
                        }
                    }
                    when (val result = outcome) {
                        is OcrResult.Success -> {
                            ocrText = result.text.trim()
                            raw = listOf(ocrText, text).filter { it.isNotEmpty() }.joinToString("\n\n")
                            readNote = when {
                                ocrText.isEmpty() && text.isNotEmpty() -> "图片未识别出文字，已用输入的题目文字"
                                ocrText.isEmpty() -> "图片未识别出文字"
                                text.isNotEmpty() -> "已用${engine}识别图片，并合并输入的题目文字"
                                else -> "已用${engine}识别图片"
                            }
                        }
                        else -> {
                            if (text.isEmpty()) {
                                activity(LectureStage.READ, "图片读题失败", lastError.take(160), failed = true)
                                return fail(stage, lastError.trim().ifBlank { "图片识别失败，请重试或直接输入题目文字" }, onEvent)
                            }
                            ocrText = ""
                            raw = text
                            readNote = "图片识别失败，已用输入的题目文字" +
                                if (lastError.isNotBlank()) "（" + lastError.trim() + "）" else ""
                        }
                    }
                }
            }

            if (cp.readDone) {
                raw = cp.raw
                ocrText = cp.ocrText
                readNote = cp.readNote
            } else {
                if (raw.isBlank()) {
                    return fail(stage, "请先输入题目或选择题目图片", onEvent)
                }
                if (image == null && text.isNotEmpty()) {
                    activity(LectureStage.READ, "读取输入题目文字", "${text.length} 字", done = true)
                }
                cp.raw = raw
                cp.ocrText = ocrText
                cp.readNote = readNote
                cp.readDone = true
                onEvent(LectureEvent.Read(raw, ocrText))
                onEvent(LectureEvent.Stage(LectureStage.READ, LectureStageStatus.DONE, readNote))
            }

            // ---------- B. NORMALIZE：题目重写规范化 + 解题要点 ----------
            stage = LectureStage.NORMALIZE
            if (!cp.normalizeDone) onEvent(LectureEvent.Stage(stage, LectureStageStatus.RUNNING))
            val problem: LectureProblem = if (cp.normalizeDone && cp.problem != null) {
                activity(LectureStage.NORMALIZE, "复用断点：规范题已完成", cp.normalizeNote, done = true)
                onEvent(LectureEvent.Normalized(cp.problem!!))
                onEvent(LectureEvent.Stage(stage, LectureStageStatus.DONE, cp.normalizeNote))
                cp.problem!!
            } else {
                activity(LectureStage.NORMALIZE, "提交题目重写与独立求解", "模型：$modelLabel · 输出结构化题目与答案")
                val normalizeRequest = ChatRequest(
                    messages = listOf(
                        ChatMessage(ChatRole.USER, ChatContent.Text(normalizePrompt(raw, input.subjectHint, input.conversationContext) + errorHints("normalize", modelLabel)))
                    ),
                    jsonMode = true,
                    jsonSchema = LectureJsonSchemas.normalize,
                    jsonSchemaName = "xike_normalize",
                    temperature = 0.2,
                    maxTokens = 1400,
                    profile = AiTaskProfile.REASONING
                )
                var normalizeOutcome = withProgress(
                    stage,
                    "正在请 AI 重写题目并独立求解",
                    "模型：$modelLabel",
                    onEvent
                ) {
                    requestJsonStreaming(
                        normalizeRequest, "题目重写失败", normalizeTimeoutMs, inherited,
                        task = "normalize", stage = stage, onEvent = onEvent
                    )
                }
                val normalizeIssues = when (val o = normalizeOutcome) {
                    is JsonOutcome.Ok -> LectureJsonSchemas.validateNormalize(o.obj)
                    is JsonOutcome.Err -> emptyList()
                }
                rememberOutcomeError(
                    "normalize", normalizeOutcome,
                    (normalizeOutcome as? JsonOutcome.Err)?.message.orEmpty(),
                    modelLabel
                )
                if (normalizeOutcome is JsonOutcome.Ok && normalizeIssues.isNotEmpty()) {
                    // 0.4.47/0.4.55：抽取修复后必须过 schema 校验；失败时把原始输出与具体缺字段错误带回去重试一次
                    val rawOut = normalizeOutcome.raw.ifBlank { normalizeOutcome.obj.toString() }
                    rememberValidationIssues("normalize", normalizeIssues, rawOut, modelLabel)
                    activity(
                        LectureStage.NORMALIZE,
                        "规范题未通过校验，带错误反馈重试",
                        normalizeIssues.first().take(60) + " · 第 2 次尝试"
                    )
                    normalizeOutcome = withProgress(
                        stage,
                        "正在按反馈修正规范题",
                        normalizeIssues.first().take(60) + "，重试第 2 次",
                        onEvent
                    ) {
                        requestJson(
                            normalizeRequest, "题目重写失败", normalizeTimeoutMs, inherited,
                            task = "normalize_retry",
                            extraMessages = feedbackMessages(rawOut, normalizeIssues)
                        )
                    }
                    rememberOutcomeError(
                        "normalize", normalizeOutcome,
                        (normalizeOutcome as? JsonOutcome.Err)?.message.orEmpty(),
                        modelLabel
                    )
                }
                val normalizedObj = when (normalizeOutcome) {
                    is JsonOutcome.Ok -> normalizeOutcome.obj
                    is JsonOutcome.Err -> {
                        activity(LectureStage.NORMALIZE, "规范题失败", normalizeOutcome.message.take(160), failed = true)
                        return fail(stage, normalizeOutcome.message, onEvent)
                    }
                }
                val normalizedText = normalizedObj.str("normalizedText")
                if (normalizedText.isBlank()) {
                    rememberValidationIssues("normalize", listOf("缺少非空字段 normalizedText（完整规范的题干）"), normalizedObj.toString(), modelLabel)
                    activity(LectureStage.NORMALIZE, "规范题失败：AI 未返回规范题目", failed = true)
                    return fail(stage, "题目重写失败：AI 未返回规范题目", onEvent)
                }
                val finalNormalizeIssues = LectureJsonSchemas.validateNormalize(normalizedObj)
                if (finalNormalizeIssues.isNotEmpty()) {
                    rememberValidationIssues("normalize", finalNormalizeIssues, normalizedObj.toString(), modelLabel)
                    val msg = "题目重写失败：" + finalNormalizeIssues.joinToString("；")
                    activity(LectureStage.NORMALIZE, "规范题未通过 schema 校验", msg.take(160), failed = true)
                    return fail(stage, msg, onEvent)
                }
                val built = LectureProblem(
                    title = normalizedObj.str("title").ifBlank { fallbackTitle(normalizedText) },
                    subject = input.subjectHint.trim().ifBlank { normalizedObj.str("subject") },
                    normalizedText = normalizedText,
                    knowledgePoints = normalizedObj.strList("knowledgePoints"),
                    answer = normalizedObj.str("answer"),
                    keyMethod = normalizedObj.str("keyMethod"),
                    difficulty = normalizeDifficulty(normalizedObj.str("difficulty")),
                    approaches = parseApproaches(normalizedObj.array("approaches"))
                )
                val note = "已规范题目「" + built.title + "」"
                cp.problem = built
                cp.normalizeNote = note
                cp.normalizeDone = true
                activity(
                    LectureStage.NORMALIZE,
                    "规范题完成：「${built.title}」",
                    "难度 ${built.difficulty.ifBlank { "未标注" }} · 知识点 ${built.knowledgePoints.size} 个 · " +
                        (if (built.answer.isNotBlank()) "答案已核对" else "未给出明确答案"),
                    done = true
                )
                onEvent(LectureEvent.Normalized(built))
                onEvent(LectureEvent.Stage(stage, LectureStageStatus.DONE, note))
                built
            }

            // ---------- B2. 0.4.34：独立复算校验（0.4.59 起后台并行，不再阻塞备课） ----------
            var verifyJob: Deferred<LectureVerifyResult>? = null
            suspend fun flushVerify(force: Boolean) {
                val job = verifyJob ?: return
                if (!force && !job.isCompleted) return
                verifyJob = null
                val result = try {
                    job.await()
                } catch (t: Throwable) {
                    LectureVerifyResult(LectureVerifyStatus.UNKNOWN, "独立复算异常，已跳过", "")
                }
                cp.verifyDone = true
                cp.verifyStatus = result.status
                cp.verifyNote = result.note
                cp.verifySecond = result.secondAnswer
                when (result.status) {
                    LectureVerifyStatus.MATCH ->
                        activity(LectureStage.NORMALIZE, "独立复算校验通过", result.note, done = true)
                    LectureVerifyStatus.MISMATCH ->
                        activity(LectureStage.NORMALIZE, "独立复算与参考答案不一致", result.note.take(160), done = true)
                    LectureVerifyStatus.UNKNOWN ->
                        activity(LectureStage.NORMALIZE, "独立复算未得出结论，已跳过（不影响备课）", result.note, done = true)
                }
                onEvent(LectureEvent.Verified(result.status, result.note, result.secondAnswer))
            }
            if (cp.verifyDone) {
                val cached = LectureVerifyResult(cp.verifyStatus, cp.verifyNote, cp.verifySecond)
                activity(LectureStage.NORMALIZE, "复用断点：独立复算已完成", cached.note, done = true)
                onEvent(LectureEvent.Verified(cached.status, cached.note, cached.secondAnswer))
            } else if (problem.answer.isBlank() || answerChecker == null) {
                val skipped = LectureVerifyResult(
                    LectureVerifyStatus.UNKNOWN,
                    if (problem.answer.isBlank()) "未给出参考答案，跳过独立复算" else "未启用独立复算校验",
                    ""
                )
                cp.verifyDone = true; cp.verifyStatus = skipped.status; cp.verifyNote = skipped.note; cp.verifySecond = ""
            } else {
                val checker = answerChecker
                val verifyTask = problem
                activity(LectureStage.NORMALIZE, "独立复算校验：后台并行进行", "不阻塞备课 · 模型：$modelLabel")
                verifyJob = CoroutineScope(coroutineContext).async {
                    try {
                        val second = withTimeoutOrNull(45_000L) { checker.solveAgain(verifyTask, inherited) }
                        if (second == null) {
                            LectureVerifyResult(LectureVerifyStatus.UNKNOWN, "独立复算超时（45 秒），已跳过", "")
                        } else {
                            LectureVerifier.verify(verifyTask.answer, second)
                        }
                    } catch (t: Throwable) {
                        LectureVerifyResult(LectureVerifyStatus.UNKNOWN, "独立复算异常，已跳过", "")
                    }
                }
            }

            // ---------- C. RETRIEVE：联网检索与大纲生成并行（可选增强，失败不阻塞） ----------
            stage = LectureStage.RETRIEVE
            if (!cp.retrieveDone) onEvent(LectureEvent.Stage(stage, LectureStageStatus.RUNNING))
            val query = retrieveQuery(problem)
            var sources: List<LectureSource> = cp.sources
            var retrievalNote: String = cp.retrievalNote
            var retrievalJob: Deferred<Pair<List<LectureSource>, String>>? = null
            if (cp.retrieveDone) {
                activity(LectureStage.RETRIEVE, "复用断点：知识检索已完成", retrievalNote, done = true)
                onEvent(LectureEvent.Retrieved(sources, retrievalNote))
                onEvent(LectureEvent.Stage(stage, LectureStageStatus.DONE, retrievalNote))
            } else {
                val search = webSearchClient
                if (search == null) {
                    retrievalNote = "未联网：未配置联网检索服务"
                    activity(LectureStage.RETRIEVE, "未配置联网检索，跳过", done = true)
                    cp.sources = sources; cp.retrievalNote = retrievalNote; cp.retrieveDone = true
                    onEvent(LectureEvent.Retrieved(sources, retrievalNote))
                    onEvent(LectureEvent.Stage(stage, LectureStageStatus.DONE, retrievalNote))
                } else {
                    activity(LectureStage.RETRIEVE, "联网检索后台启动：${query.take(60)}", "与整课大纲并行 · 最多 4 条 · 失败不影响备课")
                    // 0.4.59：不再等检索完才出大纲——检索在后台跑，大纲先流式生成；结果回来直接喂进分镜 prompt
                    retrievalJob = CoroutineScope(coroutineContext).async {
                        try {
                            val outcome = withTimeoutOrNull(retrievalTimeoutMs) { search.search(query, 4) }
                                ?: SearchOutcome.Failed("检索超时（${retrievalTimeoutMs / 1000} 秒）")
                            when (outcome) {
                                is SearchOutcome.Ok -> {
                                    val hits = outcome.hits.map { hit ->
                                        LectureSource(
                                            title = hit.title.trim(),
                                            url = hit.url.trim(),
                                            snippet = hit.snippet.trim(),
                                            provider = outcome.provider
                                        )
                                    }.filter { it.title.isNotBlank() || it.snippet.isNotBlank() || it.url.isNotBlank() }
                                        .distinctBy { it.url.ifBlank { it.title } }
                                        .take(4)
                                    hits to ("已联网检索 " + hits.size + " 条（" + outcome.provider + "）")
                                }
                                SearchOutcome.Disabled -> emptyList<LectureSource>() to "未联网：未配置联网检索服务"
                                is SearchOutcome.Failed -> emptyList<LectureSource>() to
                                    ("未联网：" + outcome.reason.trim().ifBlank { "检索失败" })
                            }
                        } catch (t: Throwable) {
                            emptyList<LectureSource>() to
                                ("未联网：" + (t.message?.takeIf { it.isNotBlank() } ?: "检索异常"))
                        }
                    }
                }
            }
            suspend fun finalizeRetrieval(block: Boolean) {
                val job = retrievalJob ?: return
                if (!block && !job.isCompleted) return
                retrievalJob = null
                val pair = try {
                    job.await()
                } catch (t: Throwable) {
                    emptyList<LectureSource>() to ("未联网：" + (t.message?.takeIf { it.isNotBlank() } ?: "检索异常"))
                }
                sources = pair.first
                retrievalNote = pair.second
                cp.sources = sources
                cp.retrievalNote = retrievalNote
                cp.retrieveDone = true
                if (sources.isNotEmpty()) {
                    activity(LectureStage.RETRIEVE, "检索完成：命中 ${sources.size} 条资料（已喂入分镜 prompt）", retrievalNote, done = true)
                } else {
                    activity(LectureStage.RETRIEVE, "检索未命中，按模型知识备课", retrievalNote, done = true)
                }
                onEvent(LectureEvent.Retrieved(sources, retrievalNote))
                onEvent(LectureEvent.Stage(LectureStage.RETRIEVE, LectureStageStatus.DONE, retrievalNote))
            }

            // ---------- D. PREPARE：分段写分镜，先播第一段、后台续写下一段 ----------
            stage = LectureStage.PREPARE
            onEvent(LectureEvent.Stage(stage, LectureStageStatus.RUNNING))

            // 0.4.35：个人错题本/复习卡片检索（本地、失败不阻塞）
            val personalNotes: String = if (personalKnowledge == null) "" else {
                try {
                    val hits = personalKnowledge.retrieve(problem)
                    if (hits.isNotEmpty()) {
                        activity(LectureStage.PREPARE, "个人知识库命中 ${hits.size} 条相关错题/笔记", "来自错题本与复习卡片", done = true)
                    } else {
                        activity(LectureStage.PREPARE, "个人知识库未命中相关记录", "按当前题目继续备课", done = true)
                    }
                    PersonalRagRules.format(hits)
                } catch (t: Throwable) {
                    activity(LectureStage.PREPARE, "个人知识库检索失败，已跳过", t.message?.take(80).orEmpty(), done = true)
                    ""
                }
            }

            fun emitDraft(draft: LectureLesson, complete: Boolean) {
                onEvent(LectureEvent.Prepared(draft.outline, draft.title))
                val planned = maxOf(draft.outline.size, draft.steps.size)
                if (complete) {
                    activity(
                        LectureStage.PREPARE,
                        "教案完成：${draft.steps.size} 步，预计 ${draft.totalSeconds} 秒",
                        "全部讲题步骤已生成",
                        done = true
                    )
                    onEvent(LectureEvent.LessonDraft(draft, true, draft.steps.size, planned))
                    onEvent(
                        LectureEvent.Stage(
                            stage,
                            LectureStageStatus.DONE,
                            "已生成 " + draft.steps.size + " 步教案，预计 " + draft.totalSeconds + " 秒"
                        )
                    )
                } else {
                    // 0.4.59：不重复发 PREPARE RUNNING（进入备课时已发），仅推送增量就绪
                    onEvent(LectureEvent.LessonDraft(draft, false, draft.steps.size, maxOf(planned, 1)))
                    onEvent(
                        LectureEvent.Progress(
                            stage,
                            "已写完 " + draft.steps.size + "/" + maxOf(planned, 1) + " 步分镜",
                            "现在可以开始听，后台正在写下一段分镜"
                        )
                    )
                }
            }

            if (cp.prepareDone && cp.lesson != null) {
                val complete = cp.lesson!!
                emitDraft(complete, true)
                return LectureResult.Success(complete)
            }

            // 0.4.59：三级流式——先只出整课大纲 → 再只写第 1 步分镜（立刻可听）→ 后台预取第 2、3 步及后续
            var lesson: LectureLesson? = cp.lesson
            if (lesson == null) {
                // ---------- 第一级：整课大纲（步骤标题 + 一句话要点） ----------
                var outline: List<LectureOutlineItem> = cp.outline
                var outlineTitle = cp.outlineTitle
                if (!cp.outlineDone || outline.size < 3) {
                    var parsedOutline: List<LectureOutlineItem> = emptyList()
                    var parsedTitle = ""
                    var outlineError = ""
                    var outlineAttempt = 0
                    var outlineFeedbackRaw = ""
                    var outlineFeedbackIssues: List<String> = emptyList()
                    // 0.4.61：开写前先看错误库——把历史同类错误注入本轮提示词
                    val outlineHistoryHints = errorHints("outline", modelLabel)
                    while (outlineAttempt < 2 && parsedOutline.size < 3) {
                        val retryAsk = if (outlineAttempt > 0) {
                            "\n\n【重试】上一次大纲不合格。请严格只返回 JSON：title 非空、outline 至少 3 条且每项有非空 title（标题不能重复），并补上 seconds 与 keyPoint。"
                        } else ""
                        val outlineMessages = buildList {
                            add(ChatMessage(ChatRole.USER, ChatContent.Text(outlinePrompt(problem, input.conversationContext, personalNotes) + retryAsk + outlineHistoryHints)))
                            if (outlineAttempt > 0 && outlineFeedbackRaw.isNotBlank() && outlineFeedbackIssues.isNotEmpty()) {
                                addAll(feedbackMessages(outlineFeedbackRaw, outlineFeedbackIssues))
                            }
                        }
                        val outlineRequest = ChatRequest(
                            messages = outlineMessages,
                            jsonMode = true,
                            jsonSchema = LectureJsonSchemas.outlineOnly,
                            jsonSchemaName = "xike_outline",
                            temperature = 0.3,
                            maxTokens = 1200,
                            profile = AiTaskProfile.REASONING
                        )
                        activity(
                            LectureStage.PREPARE,
                            if (outlineAttempt == 0) "第一级：生成整课大纲（步骤标题 + 一句话要点）" else "重试生成整课大纲",
                            "模型：$modelLabel" + if (outlineAttempt > 0) " · 第 2 次尝试" else ""
                        )
                        when (val r = withProgress(
                            stage,
                            "正在列整课大纲（步骤标题 + 每步要点）",
                            "模型：$modelLabel" + if (outlineAttempt > 0) " · 重试第 2 次" else "",
                            onEvent
                        ) {
                            if (outlineAttempt == 0) {
                                requestJsonStreaming(
                                    outlineRequest, "备课失败", prepareTimeoutMs, inherited,
                                    task = "outline", stage = stage, onEvent = onEvent
                                )
                            } else {
                                requestJson(outlineRequest, "备课失败", prepareTimeoutMs, inherited, task = "outline")
                            }
                        }) {
                            is JsonOutcome.Ok -> {
                                rememberOutcomeError("outline", r, model = modelLabel)
                                val issues = LectureJsonSchemas.validateOutline(r.obj)
                                val parsed = parseOutline(r.obj.array("outline"))
                                if (issues.isNotEmpty() || parsed.size < 3) {
                                    outlineFeedbackRaw = r.raw.ifBlank { r.obj.toString() }
                                    outlineFeedbackIssues = issues.ifEmpty {
                                        listOf("outline 有效步骤不足 3 条（当前 ${parsed.size} 条），每项必须有非空 title")
                                    }
                                    rememberValidationIssues("outline", outlineFeedbackIssues, outlineFeedbackRaw, modelLabel)
                                    activity(
                                        LectureStage.PREPARE,
                                        if (parsed.size < 3) "大纲步骤不足（${parsed.size} 步）" else "大纲未通过校验（${outlineFeedbackIssues.first().take(40)}）",
                                        if (outlineAttempt == 0) "自动重试一次" else "重试后仍不合格",
                                        failed = outlineAttempt > 0
                                    )
                                } else {
                                    parsedOutline = parsed
                                    parsedTitle = r.obj.str("title").ifBlank { problem.title }
                                }
                            }
                            is JsonOutcome.Err -> {
                                outlineError = r.message
                                outlineFeedbackRaw = r.raw
                                outlineFeedbackIssues = listOf(
                                    "上一次输出无法解析为合法 JSON（${r.errorKind.ifBlank { "unknown" }}）"
                                )
                                rememberOutcomeError("outline", r, r.message, modelLabel)
                                activity(LectureStage.PREPARE, "大纲请求失败", r.message.take(160), failed = true)
                            }
                        }
                        outlineAttempt++
                    }
                    if (parsedOutline.size < 3) {
                        val msg = if (outlineError.isNotBlank()) outlineError else "备课失败：教案步骤不足"
                        activity(LectureStage.PREPARE, "备课失败", msg.take(160), failed = true)
                        // 0.4.65：提前失败时取消后台复算，避免「从断点继续」重试时重复调用校验模型
                        runCatching { verifyJob?.cancel() }
                        verifyJob = null
                        return fail(stage, msg, onEvent)
                    }
                    outline = parsedOutline
                    outlineTitle = parsedTitle
                    cp.outline = outline
                    cp.outlineTitle = outlineTitle
                    cp.outlineDone = true
                    activity(
                        LectureStage.PREPARE,
                        "整课大纲完成：${outline.size} 步",
                        outline.joinToString(" → ") { it.title }.take(180),
                        done = true
                    )
                } else {
                    activity(LectureStage.PREPARE, "复用断点：整课大纲已完成", "${outline.size} 步", done = true)
                }
                // 课程骨架立刻显示给用户（不等任何分镜）
                onEvent(LectureEvent.Prepared(outline, outlineTitle))
                // 检索在后台与大纲并行，此时大概率已完成；完成结果喂进第 1 步及后续所有分镜 prompt
                finalizeRetrieval(block = true)
                // 复算若已完成就顺便亮结果，没完成继续后台跑，绝不阻塞
                flushVerify(force = false)

                // ---------- 第二级：只写第 1 步分镜（SSE 边生成边渲染，写完立刻可听） ----------
                var firstSteps: List<LectureStep> = emptyList()
                var stepPlan: JsonObject? = null
                var stepError = ""
                var stepAttempt = 0
                var stepFeedbackRaw = ""
                var stepFeedbackIssues: List<String> = emptyList()
                val firstTitle = outline.first().title
                val stepAsk = "\n\n【分段输出·第二级：只写第 1 步分镜（优先于上方第 7、18 条）】整课大纲已确定（共 ${outline.size} 步）：" +
                    outline.mapIndexed { i, it -> "${i + 1}.${it.title}" }.joinToString("；") +
                    "。本次只写第 1 步「$firstTitle」的完整分镜（steps 只放这 1 步，title 必须等于「$firstTitle」）；同时给出全课共用 scene 以及 quickChecks、variant、warmups、teachBack（如适用）。不要输出 outline，不要写第 2 步及以后，它们由后续请求按大纲续写。"
                // 0.4.61：第 1 步分镜开写前先看错误库
                val stepOneHistoryHints = errorHints("stepOne", modelLabel)
                while (stepAttempt < 2 && firstSteps.isEmpty()) {
                    val promptMessages = buildList {
                        add(ChatMessage(ChatRole.USER, ChatContent.Text(preparePrompt(problem, sources, input.conversationContext, personalNotes) + stepAsk + stepOneHistoryHints)))
                        if (stepAttempt > 0) {
                            add(ChatMessage(ChatRole.USER, ChatContent.Text("【重试】上一次没有返回有效的第 1 步分镜。请严格只返回 JSON：steps 至少 1 步且 title、narration 非空，其余字段按上方要求。")))
                        }
                        if (stepAttempt > 0 && stepFeedbackRaw.isNotBlank() && stepFeedbackIssues.isNotEmpty()) {
                            addAll(feedbackMessages(stepFeedbackRaw, stepFeedbackIssues))
                        }
                    }
                    val stepRequest = ChatRequest(
                        messages = promptMessages,
                        jsonMode = true,
                        jsonSchema = LectureJsonSchemas.stepOne,
                        jsonSchemaName = "xike_step",
                        temperature = 0.35,
                        maxTokens = 1800,
                        profile = AiTaskProfile.REASONING
                    )
                    activity(
                        LectureStage.PREPARE,
                        if (stepAttempt == 0) "第二级：写第 1 步分镜（写完立刻可开讲）" else "重试写第 1 步分镜",
                        "模型：$modelLabel" + if (stepAttempt > 0) " · 第 2 次尝试" else ""
                    )
                    when (val r = withProgress(
                        stage,
                        "正在写第 1 步分镜",
                        "模型：$modelLabel" + if (stepAttempt > 0) " · 重试第 2 次" else "",
                        onEvent
                    ) {
                        if (stepAttempt == 0) {
                            requestJsonStreaming(
                                stepRequest, "备课失败", prepareTimeoutMs, inherited,
                                task = "prepare_step1", stage = stage, onEvent = onEvent
                            )
                        } else {
                            requestJson(stepRequest, "备课失败", prepareTimeoutMs, inherited, task = "prepare_step1")
                        }
                    }) {
                        is JsonOutcome.Ok -> {
                            rememberOutcomeError("stepOne", r, model = modelLabel)
                            // 0.4.65：模型越权多写步骤时，只保留标题与大纲对应项一致的额外步骤，
                            // 避免后续续写严格按大纲 remainingTitles 出题造成相邻步骤重复/跳步
                            val parsed = parseSteps(r.obj.array("steps")).take(3)
                                .filterIndexed { i, s -> i == 0 || s.title.trim() == outline.getOrNull(i)?.title?.trim() }
                            val issues = LectureJsonSchemas.validateSingleStep(r.obj)
                            if (parsed.isEmpty() || issues.isNotEmpty()) {
                                stepFeedbackRaw = r.raw.ifBlank { r.obj.toString() }
                                stepFeedbackIssues = issues.ifEmpty {
                                    listOf("steps 为空或每步缺少非空的 title / narration")
                                }
                                rememberValidationIssues("stepOne", stepFeedbackIssues, stepFeedbackRaw, modelLabel)
                                activity(
                                    LectureStage.PREPARE,
                                    if (parsed.isEmpty()) "第 1 步分镜为空" else "第 1 步分镜未通过校验",
                                    if (stepAttempt == 0) "自动重试一次" else "重试后仍不合格",
                                    failed = stepAttempt > 0
                                )
                            } else {
                                firstSteps = parsed
                                stepPlan = r.obj
                            }
                        }
                        is JsonOutcome.Err -> {
                            stepError = r.message
                            stepFeedbackRaw = r.raw
                            stepFeedbackIssues = listOf(
                                "上一次输出无法解析为合法 JSON（${r.errorKind.ifBlank { "unknown" }}）"
                            )
                            rememberOutcomeError("stepOne", r, r.message, modelLabel)
                            activity(LectureStage.PREPARE, "第 1 步分镜请求失败", r.message.take(160), failed = true)
                        }
                    }
                    stepAttempt++
                }
                val plan = stepPlan
                if (plan == null || firstSteps.isEmpty()) {
                    val msg = if (stepError.isNotBlank()) stepError else "备课失败：教案步骤不足"
                    activity(LectureStage.PREPARE, "备课失败", msg.take(160), failed = true)
                    // 0.4.65：提前失败时取消后台复算，避免重试时重复调用校验模型
                    runCatching { verifyJob?.cancel() }
                    verifyJob = null
                    return fail(stage, msg, onEvent)
                }
                val partial = LectureLesson(
                    title = outlineTitle.ifBlank { problem.title },
                    subject = problem.subject,
                    originalText = raw,
                    problem = problem,
                    sources = sources,
                    outline = outline,
                    steps = firstSteps.take(outline.size),
                    retrievalNote = retrievalNote,
                    createdAt = now(),
                    demo = false,
                    scene = LectureSceneJson.parseScene(plan["scene"] as? JsonObject),
                    quickChecks = parseQuickChecks(plan.array("quickChecks")),
                    variant = parseVariant(plan["variant"] as? JsonObject),
                    warmups = parseWarmups(plan.array("warmups")),
                    teachBack = parseTeachBack(plan["teachBack"] as? JsonObject)
                )
                cp.outline = outline
                cp.outlineTitle = outlineTitle
                cp.outlineDone = true
                cp.remainingTitles = outline.drop(partial.steps.size).map { it.title }
                cp.lesson = partial
                activity(
                    LectureStage.PREPARE,
                    "第 1 步分镜就绪：可立即开讲",
                    "整课大纲 ${outline.size} 步，剩余 ${cp.remainingTitles.size} 步后台预取中",
                    done = true
                )
                lesson = partial
            } else {
                // 断点续跑：已有部分分镜，直接复用大纲并继续续写
                if (cp.outline.isNotEmpty()) onEvent(LectureEvent.Prepared(cp.outline, cp.outlineTitle.ifBlank { lesson!!.title }))
                finalizeRetrieval(block = false)
            }
            var activeLesson: LectureLesson = lesson!!

            if (cp.remainingTitles.isEmpty()) {
                cp.prepareDone = true
                emitDraft(activeLesson, true)
                flushVerify(force = true)
                return LectureResult.Success(activeLesson)
            }
            // 第一段就绪立即通知可开讲；此时第 2、3 步还在后台预取
            emitDraft(activeLesson, false)
            flushVerify(force = false)

            while (cp.remainingTitles.isNotEmpty()) {
                val fromStep = activeLesson.steps.size + 1
                // 0.4.59：首段只有 1 步时先预取第 2、3 步补齐到 3 步，之后每批续写 3 步
                val batchSize = if (activeLesson.steps.size < 3) {
                    minOf(3 - activeLesson.steps.size, cp.remainingTitles.size)
                } else {
                    minOf(3, cp.remainingTitles.size)
                }
                val batch = cp.remainingTitles.take(batchSize)
                val toStep = fromStep + batch.size - 1
                // 0.4.61：续写前先看错误库，避免重复踩同类坑
                val continueHistoryHints = errorHints("continue", modelLabel)
                val continueRequest = ChatRequest(
                    messages = listOf(
                        ChatMessage(
                            ChatRole.USER,
                            ChatContent.Text(
                                continuationPrompt(problem, activeLesson, input.conversationContext, batch) + continueHistoryHints
                            )
                        )
                    ),
                    jsonMode = true,
                    jsonSchema = LectureJsonSchemas.continuation,
                    jsonSchemaName = "xike_continue",
                    temperature = 0.35,
                    maxTokens = 3200,
                    profile = AiTaskProfile.REASONING
                )
                var accepted: List<LectureStep> = emptyList()
                var continueError = ""
                var continueAttempt = 0
                var continueFeedbackRaw = ""
                var continueFeedbackIssues: List<String> = emptyList()
                // 0.4.17：续写偶发失败 / 空步骤时自动重试一次，不让已可播放的课停在半截
                while (continueAttempt < 2 && accepted.isEmpty()) {
                    activity(
                        LectureStage.PREPARE,
                        "预取/续写第 $fromStep–$toStep 步分镜",
                        "已写 ${activeLesson.steps.size}/${cp.outline.size} 步" + if (continueAttempt > 0) " · 第 2 次尝试" else ""
                    )
                    val request = if (continueAttempt > 0 && continueFeedbackRaw.isNotBlank() && continueFeedbackIssues.isNotEmpty()) {
                        continueRequest.copy(messages = continueRequest.messages + feedbackMessages(continueFeedbackRaw, continueFeedbackIssues))
                    } else continueRequest
                    when (val r = withProgress(
                        stage,
                        "正在续写第 $fromStep–$toStep 步分镜",
                        "已写 ${activeLesson.steps.size} 步，可边听边等",
                        onEvent
                    ) { requestJson(request, "续写分镜失败", prepareTimeoutMs, inherited, task = "continue") }) {
                        is JsonOutcome.Ok -> {
                            rememberOutcomeError("continue", r, model = modelLabel)
                            accepted = parseSteps(r.obj.array("steps")).take(batch.size)
                            val issues = LectureJsonSchemas.validateSteps(r.obj, minSteps = 1)
                            if (accepted.isEmpty() || (issues.isNotEmpty() && issues.any { it.contains("缺少") })) {
                                continueFeedbackRaw = r.raw.ifBlank { r.obj.toString() }
                                val effectiveIssues = issues.ifEmpty {
                                    listOf("steps 为空或每步缺少非空的 title / narration")
                                }
                                rememberValidationIssues("continue", effectiveIssues, continueFeedbackRaw, modelLabel)
                                continueFeedbackIssues = effectiveIssues +
                                    "本段必须返回 ${batch.size} 步，标题依次为：" + batch.joinToString("、")
                                activity(
                                    LectureStage.PREPARE,
                                    "续写未通过校验",
                                    if (continueAttempt == 0) "自动重试一次" else "重试后仍未通过",
                                    failed = continueAttempt > 0
                                )
                            }
                        }
                        is JsonOutcome.Err -> {
                            continueError = r.message
                            continueFeedbackRaw = r.raw
                            continueFeedbackIssues = listOf(
                                "上一次输出无法解析为合法 JSON（${r.errorKind.ifBlank { "unknown" }}）"
                            )
                            rememberOutcomeError("continue", r, r.message, modelLabel)
                            activity(LectureStage.PREPARE, "续写请求失败", r.message.take(160), failed = true)
                        }
                    }
                    continueAttempt++
                }
                if (accepted.isEmpty()) {
                    val msg = if (continueError.isNotBlank()) {
                        "已写完 ${activeLesson.steps.size} 步，可继续播放；续写中断：$continueError"
                    } else {
                        "已写完 ${activeLesson.steps.size} 步；下一段分镜没有返回有效步骤，可重试从断点继续"
                    }
                    activity(LectureStage.PREPARE, "续写未完成，可从断点继续", msg.take(160), failed = true)
                    // 0.4.65：提前失败时取消后台复算，避免重试时重复调用校验模型
                    runCatching { verifyJob?.cancel() }
                    verifyJob = null
                    return fail(stage, msg, onEvent)
                }
                activity(
                    LectureStage.PREPARE,
                    "续写完成：第 $fromStep–${fromStep + accepted.size - 1} 步",
                    "共 ${activeLesson.steps.size + accepted.size}/${cp.outline.size} 步",
                    done = true
                )
                activeLesson = activeLesson.copy(steps = activeLesson.steps + accepted)
                cp.lesson = activeLesson
                cp.remainingTitles = cp.remainingTitles.drop(accepted.size)
                if (cp.remainingTitles.isNotEmpty()) {
                    emitDraft(activeLesson, false)
                }
                flushVerify(force = false)
            }
            cp.prepareDone = true
            emitDraft(activeLesson, true)
            flushVerify(force = true)
            return LectureResult.Success(activeLesson)
        } catch (t: Throwable) {
            // 兜底：任何未预料的异常都收成 Failure，不向调用方抛出
            val msg = "流程异常：" + (t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName)
            return try {
                onEvent(LectureEvent.Stage(stage, LectureStageStatus.FAILED, msg))
                LectureResult.Failure(stage, msg)
            } catch (_: Throwable) {
                LectureResult.Failure(stage, msg)
            }
        }
    }

    // ------------------------------------------------------------------
    // AI JSON 调用：先 completeJsonObject；失败则回退 complete + 自行抽取
    // ------------------------------------------------------------------

    private sealed interface JsonOutcome {
        data class Ok(
            val obj: JsonObject,
            val raw: String = "",
            val repaired: Boolean = false,
            val repairs: List<String> = emptyList()
        ) : JsonOutcome

        data class Err(
            val message: String,
            val raw: String = "",
            val errorKind: String = ""
        ) : JsonOutcome
    }

    /** timeoutMs <= 0 时按不限时执行，便于既有调用与测试保持原语义 */
    private suspend fun <T> withDeadline(timeoutMs: Long, block: suspend () -> T): T =
        if (timeoutMs > 0L) withTimeout(timeoutMs) { block() } else block()

    /**
     * @param timeoutMs 单次调用硬超时（0 = 不限）。超时收成可读失败，避免无限等待。
     */
    /** 0.4.8：直接用当前多模态主模型读题图（声明支持 Image 输入时优先走这里）。 */
    private suspend fun mainModelReadQuestion(
        imageBase64Jpeg: String,
        hint: String,
        model: com.tomato.clock.ai.AiModelSelection?,
        subjectHint: String = ""
    ): OcrResult = when (val attempt = readWithVisionModel(imageBase64Jpeg, hint, model, subjectHint)) {
        is ReadAttempt.Ok -> OcrResult.Success(attempt.text)
        is ReadAttempt.Failed -> OcrResult.Failure(attempt.message)
    }

    /** 0.4.25：一次读图尝试的结果（保留模型自标的「看不清」位置）。 */
    private sealed interface ReadAttempt {
        data class Ok(val text: String, val unsure: List<String> = emptyList()) : ReadAttempt
        data class Failed(val message: String) : ReadAttempt
    }

    /**
     * 0.4.25：让读图模型输出固定 JSON（题干 / 公式 / 选项 / 图形 / 不确定处），减少自由发挥式的文本清洗；
     * 输出被 max_tokens 截断（finish_reason=length）时自动加大上限重试一次，
     * 仍截断则明确失败——绝不把半截题面当完整题目送去规范化和求解。
     */
    private suspend fun readWithVisionModel(
        imageBase64Jpeg: String,
        hint: String,
        model: com.tomato.clock.ai.AiModelSelection?,
        subjectHint: String = ""
    ): ReadAttempt = when (val first = callReadModel(imageBase64Jpeg, hint, model, subjectHint, jsonMode = true, maxTokens = 2400)) {
        is AiResult.Failure -> ReadAttempt.Failed(first.describe())
        is AiResult.Success -> {
            // 0.4.47：finish_reason=length 说明输出被截断，即使修复器能把括号补全，也不能把半截题面当完整题
            if (first.data.finishReason.equals("length", ignoreCase = true)) {
                when (val retry = callReadModel(imageBase64Jpeg, hint, model, subjectHint, jsonMode = false, maxTokens = 3600)) {
                    is AiResult.Failure -> ReadAttempt.Failed(retry.describe())
                    is AiResult.Success -> {
                        if (retry.data.finishReason.equals("length", ignoreCase = true)) {
                            ReadAttempt.Failed("识别输出被截断：题面较长，请调大该模型的输出上限，或改用 OCR 模型重试")
                        } else {
                            val t = cleanRecognizedText(retry.data.content)
                            if (t.isEmpty()) ReadAttempt.Failed("多模态模型未识别出文字") else ReadAttempt.Ok(t)
                        }
                    }
                }
            } else {
                val parsed = parseReadJson(first.data.content)
                if (parsed != null) {
                    ReadAttempt.Ok(parsed.text, parsed.unsure)
                } else {
                    // JSON 解析失败但输出完整：退回纯文本清洗，保证老模型也能用
                    val plain = cleanRecognizedText(first.data.content)
                    if (plain.isEmpty()) ReadAttempt.Failed("多模态模型未识别出文字") else ReadAttempt.Ok(plain)
                }
            }
        }
    }

    private suspend fun callReadModel(
        imageBase64Jpeg: String,
        hint: String,
        model: com.tomato.clock.ai.AiModelSelection?,
        subjectHint: String,
        jsonMode: Boolean,
        maxTokens: Int
    ): AiResult<com.tomato.clock.ai.ChatResponse> {
        val prompt = buildString {
            if (jsonMode) {
                append(READ_JSON_PROMPT)
            } else {
                append("你是严谨的学科题目 OCR 助手。请完整、准确地识别图片中的题目文字，保留公式（可用纯文本）与选项、题号、单位；不要解答、不要编造。只输出识别到的题目文本。")
            }
            if (subjectHint.isNotBlank()) append("\n学科：").append(subjectHint.take(40))
            if (hint.isNotBlank()) append("\n用户手输补充：").append(hint.take(1000))
        }
        return aiClient.complete(
            ChatRequest(
                messages = listOf(ChatMessage(ChatRole.USER, ChatContent.WithImage(prompt, imageBase64Jpeg))),
                temperature = 0.0,
                maxTokens = maxTokens,
                profile = AiTaskProfile.FAST,
                modelSelection = model
            )
        )
    }

    private data class ParsedRead(val text: String, val unsure: List<String>)

    /** 解析读题 JSON；0.4.47 起走统一抽取 + 轻量修复防线。 */
    private fun parseReadJson(raw: String): ParsedRead? {
        val obj = when (val parsed = com.tomato.clock.ai.JsonResilience.parseObject(raw)) {
            is com.tomato.clock.ai.JsonResilience.Result.Ok -> parsed.obj
            is com.tomato.clock.ai.JsonResilience.Result.Failed -> return null
        }
        fun str(key: String): String = (obj[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val text = str("text")
        if (text.isBlank()) return null
        val extra = buildList {
            val latex = str("latex")
            if (latex.isNotBlank()) add("公式：$latex")
            val options = str("options")
            if (options.isNotBlank()) add(options)
            val figure = str("figure")
            if (figure.isNotBlank()) add("图示：$figure")
        }
        val unsure = (obj["unsure"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        return ParsedRead((listOf(text) + extra).joinToString("\n"), unsure)
    }

    /**
     * 0.4.25：只做读题（文本 / 图片 → 题面），供讲题页在规范题之前弹出「确认题干」。
     * 引擎顺序与 [run] 的 READ 阶段一致：继承多模态模型 → 自动挑选多模态模型 → OCR 回退。
     */
    suspend fun readQuestionOnly(
        input: LectureInput,
        onEvent: (LectureEvent) -> Unit = {}
    ): LectureReadOutcome {
        runCallCount = 0
        val startedAt = now()
        val inherited = runCatching { readModel() }.getOrNull()
            ?: input.inheritedModel
            ?: runCatching { aiClient.currentModelSelection() }.getOrNull()
        fun activity(text: String, detail: String = "", done: Boolean = false, failed: Boolean = false) {
            onEvent(LectureEvent.Activity(LectureStage.READ, text, detail, now() - startedAt, done, failed))
        }
        onEvent(LectureEvent.Stage(LectureStage.READ, LectureStageStatus.RUNNING))
        val text = input.text.trim()
        val image = input.imageBase64Jpeg?.trim()?.takeIf { it.isNotEmpty() }
        if (image == null) {
            if (text.isEmpty()) {
                onEvent(LectureEvent.Stage(LectureStage.READ, LectureStageStatus.FAILED, "请先输入题目或选择题目图片"))
                return LectureReadOutcome.Failure("请先输入题目或选择题目图片")
            }
            activity("读取输入题目文字", "${text.length} 字", done = true)
            onEvent(LectureEvent.Stage(LectureStage.READ, LectureStageStatus.DONE, "已读取输入的题目文字"))
            return LectureReadOutcome.Success(text, "", "已读取输入的题目文字", "手输文字")
        }
        val outcome = readImageQuestion(image, text, input.subjectHint, inherited, ::activity, onEvent)
        when (outcome) {
            is LectureReadOutcome.Success ->
                onEvent(LectureEvent.Stage(LectureStage.READ, LectureStageStatus.DONE, outcome.note))
            is LectureReadOutcome.Failure ->
                onEvent(LectureEvent.Stage(LectureStage.READ, LectureStageStatus.FAILED, outcome.message))
        }
        return outcome
    }

    private suspend fun readImageQuestion(
        image: String,
        text: String,
        subjectHint: String,
        inherited: com.tomato.clock.ai.AiModelSelection?,
        activity: (String, String, Boolean, Boolean) -> Unit,
        onEvent: (LectureEvent) -> Unit
    ): LectureReadOutcome {
        val ocr = ocrClient
        val ocrConfigured = if (ocr == null) false else runCatching { ocr.isConfigured() }.getOrDefault(false)
        val inheritedVision = inherited != null && runCatching {
            aiClient.supportsInput(InputModality.IMAGE, inherited)
        }.getOrDefault(false)
        val anyVision = runCatching { aiClient.supportsInput(InputModality.IMAGE) }.getOrDefault(false)
        if (!inheritedVision && !anyVision && !ocrConfigured) {
            return if (text.isEmpty()) {
                LectureReadOutcome.Failure(
                    "当前配置的模型不支持图片输入，也未配置 OCR 模型。请在设置里给一个可读图的模型点「图片探针」，或配置 OCR 模型，或直接输入题目文字。"
                )
            } else {
                activity("未检测到可读图模型且 OCR 未配置", "已改用输入的题目文字", true, false)
                LectureReadOutcome.Success(
                    text, "", "当前模型不支持图片输入，且 OCR 未配置；已用输入的题目文字", "手输文字"
                )
            }
        }
        val imageKb = (image.length * 3L / 4L / 1024L).coerceAtLeast(1)
        activity("收到题目图片（约 ${imageKb} KB），开始读题", if (text.isNotEmpty()) "附带手输补充 ${text.length} 字" else "", false, false)
        var success: LectureReadOutcome.Success? = null
        var lastError = ""
        var probed = false
        val attempts = LinkedHashSet<com.tomato.clock.ai.AiModelSelection?>()
        if (inheritedVision) attempts += inherited
        if (anyVision) attempts += null
        for (selection in attempts) {
            if (success != null) break
            val label = if (selection != null) "当前多模态模型" else "多模态模型（自动选择）"
            val modelName = selection?.model ?: "自动选择"
            activity("调用${label}读题", "模型：$modelName", false, false)
            val attempt = try {
                withProgress(LectureStage.READ, "正在用${label}识别题图", "模型：$modelName", onEvent) {
                    readWithVisionModel(image, text, selection, subjectHint)
                }
            } catch (t: Throwable) {
                ReadAttempt.Failed(t.message?.takeIf { it.isNotBlank() } ?: "多模态模型识别异常")
            }
            when (attempt) {
                is ReadAttempt.Ok -> {
                    val recognized = attempt.text.trim()
                    if (recognized.isNotEmpty()) {
                        activity("读题完成：识别 ${recognized.length} 字", "引擎：$label", true, false)
                        success = LectureReadOutcome.Success(
                            raw = listOf(recognized, text).filter { it.isNotEmpty() }.joinToString("\n\n"),
                            ocrText = recognized,
                            note = if (text.isNotEmpty()) "已用${label}识别图片，并合并手输补充" else "已用${label}识别图片",
                            engine = label,
                            unsure = attempt.unsure
                        )
                    } else {
                        lastError = listOfNotEmpty(lastError, "多模态模型未识别出文字")
                        activity("该模型未识别出文字", "引擎：$label", false, true)
                    }
                }
                is ReadAttempt.Failed -> {
                    lastError = listOfNotEmpty(lastError, attempt.message)
                    activity("该模型读图失败", attempt.message.take(160), false, true)
                    // 0.4.26：失败像是“不支持图片/无效图片”时，自动跑一次图片探针再重试，
                    // 避免模型目录没写 IMAGE、用户又没点过探针，导致一路退到 OCR 甚至失败。
                    if (!probed && selection != null && looksLikeVisionRejection(attempt.message)) {
                        probed = true
                        activity("自动检测该模型的图片能力", "对 ${selection.model} 跑一次图片探针（最多 30 秒）", false, false)
                        val supported = runCatching {
                            withProgress(LectureStage.READ, "正在检测图片输入能力", "模型：${selection.model}", onEvent) {
                                aiClient.probeImageCapability(selection)
                            }
                        }.getOrDefault(false)
                        if (supported) {
                            activity("探针确认支持图片，重试读图", "模型：${selection.model}", false, false)
                            val retry = runCatching {
                                withProgress(LectureStage.READ, "正在重试识别题图", "模型：${selection.model}", onEvent) {
                                    readWithVisionModel(image, text, selection, subjectHint)
                                }
                            }.getOrNull()
                            if (retry is ReadAttempt.Ok && retry.text.isNotBlank()) {
                                activity("读题完成：识别 ${retry.text.length} 字", "引擎：当前多模态模型（探针补救）", true, false)
                                success = LectureReadOutcome.Success(
                                    raw = listOf(retry.text.trim(), text).filter { it.isNotEmpty() }.joinToString("\n\n"),
                                    ocrText = retry.text.trim(),
                                    note = if (text.isNotEmpty()) "已用当前多模态模型识别图片，并合并手输补充" else "已用当前多模态模型识别图片",
                                    engine = "当前多模态模型（探针补救）",
                                    unsure = retry.unsure
                                )
                            }
                        } else {
                            activity("探针未确认图片能力", "继续回退 OCR", false, true)
                        }
                    }
                }
            }
        }
        if (success == null && ocrConfigured && ocr != null) {
            activity("回退 OCR 模型识别题图", "主模型读图不可用，改用已配置 OCR 模型", false, false)
            val hint = listOf(text, subjectHint.trim().takeIf { it.isNotEmpty() }?.let { "学科：$it" }.orEmpty())
                .filter { it.isNotEmpty() }.joinToString("；")
            val ocrOutcome = try {
                withProgress(LectureStage.READ, "正在用 OCR 模型识别题图", "OCR 回退", onEvent) {
                    ocr.recognize(image, hint = hint)
                }
            } catch (t: Throwable) {
                OcrResult.Failure(t.message?.takeIf { it.isNotBlank() } ?: "OCR 调用异常")
            }
            when (ocrOutcome) {
                is OcrResult.Success -> {
                    val cleaned = cleanRecognizedText(ocrOutcome.text)
                    if (cleaned.isNotEmpty()) {
                        activity("OCR 识别完成：${cleaned.length} 字", "引擎：OCR 模型", true, false)
                        success = LectureReadOutcome.Success(
                            raw = listOf(cleaned, text).filter { it.isNotEmpty() }.joinToString("\n\n"),
                            ocrText = cleaned,
                            note = if (text.isNotEmpty()) "已用 OCR 模型识别图片，并合并手输补充" else "已用 OCR 模型识别图片",
                            engine = "OCR 模型"
                        )
                    } else {
                        lastError = listOfNotEmpty(lastError, "OCR 未识别出文字")
                        activity("OCR 未识别出文字", "引擎：OCR 模型", false, true)
                    }
                }
                is OcrResult.Failure -> {
                    lastError = listOfNotEmpty(lastError, ocrOutcome.message)
                    activity("OCR 识别失败", ocrOutcome.message.take(160), false, true)
                }
            }
        }
        success?.let { return it }
        activity("图片读题失败", lastError.take(160), false, true)
        return if (text.isNotEmpty()) {
            LectureReadOutcome.Success(
                text, "",
                "图片识别失败，已用输入的题目文字" + if (lastError.isNotBlank()) "（" + lastError.trim() + "）" else "",
                "手输文字"
            )
        } else {
            LectureReadOutcome.Failure(lastError.trim().ifBlank { "图片识别失败，请重试或直接输入题目文字" })
        }
    }

    /** 0.4.17：读题结果清洗——去代码围栏、去引号、去「识别结果：」这类多余前缀。 */
    private fun cleanRecognizedText(raw: String): String {
        var t = stripOcrCodeFence(raw).trim()
        t = t.removeSurrounding("\"").removeSurrounding("“", "”").trim()
        val prefixes = listOf("识别结果：", "识别结果:", "题目如下：", "题目如下:", "题目：", "题目:")
        prefixes.firstOrNull { t.startsWith(it) }?.let { t = t.removePrefix(it).trim() }
        return t
    }

    /** 0.4.17：难度枚举归一（各家模型写法不一，统一到 基础 / 中等 / 较难 三档）。 */
    private fun normalizeDifficulty(raw: String): String {
        val s = raw.trim().lowercase()
        return when {
            s.isEmpty() -> ""
            s.contains("难") || s.contains("hard") || s.contains("高") -> "较难"
            s.contains("中") || s.contains("medium") -> "中等"
            s.contains("基") || s.contains("易") || s.contains("easy") || s.contains("低") -> "基础"
            else -> raw.trim().take(6)
        }
    }

    private fun listOfNotEmpty(a: String, b: String): String =
        listOf(a.trim(), b.trim()).filter { it.isNotEmpty() }.distinct().joinToString("；")

    /** 0.4.26：判断失败信息是否属于“模型不接受图片/图片无效”，值得自动探针复核。 */
    private fun looksLikeVisionRejection(message: String): Boolean {
        val m = message.lowercase()
        if (m.contains("400") || m.contains("415") || m.contains("422")) return true
        return listOf("不支持图片", "图片输入", "无效图片", "image", "vision", "multimodal", "modality").any { m.contains(it) }
    }

    /**
     * 0.4.47：结构化 JSON 请求的完整防线。
     *  1) JSON Mode（response_format=json_object）为主路径；
     *  2) 解析失败 → [JsonResilience] 抽取 + 轻量修复；
     *  3) 仍失败 → 关闭 json_object 的纯文本回退 + 抽取修复；
     *  4) 仍失败 → 带「原始输出 + 错误类型」的反馈重试（最多 2 次，降低温度）；
     *  5) 仍失败 → 完整记录失败样本（任务/模型/错误类型/原始输出），返回 Err 由调用方降级。
     *
     * @param task 日志里的任务标识（normalize / prepare / continue / followUp ...）
     * @param extraMessages 调用方做 schema 校验失败时追加的反馈消息（会同时降低温度）
     */
    private suspend fun requestJson(
        request: ChatRequest,
        prefix: String,
        timeoutMs: Long = 0L,
        model: com.tomato.clock.ai.AiModelSelection? = null,
        task: String = prefix,
        extraMessages: List<ChatMessage> = emptyList(),
        /** 流式路径已经拿到过模型输出时，回退不再重打一次 json_object，直接走纯文本修复 */
        skipJsonMode: Boolean = false
    ): JsonOutcome {
        val timeoutMessage = prefix + "：AI 响应超时（" + (timeoutMs / 1000) + " 秒），请重试或换一个更快的模型"
        // 0.4.65：调用预算熔断——模型系统性输出坏 JSON 时不再无限叠加重试
        budgetGuard(prefix)?.let { return JsonOutcome.Err(it, "", "") }
        // 讲题固定继承原对话模型：每个阶段都带同一个局部快照，和之后全局模型选择无关。
        val base = if (model != null) request.copy(modelSelection = model) else request
        val bound = if (extraMessages.isEmpty()) base else base.copy(
            messages = base.messages + extraMessages,
            temperature = (base.temperature - 0.15).coerceAtLeast(0.0)
        )
        val modelLabel = model?.model?.takeIf { it.isNotBlank() }
            ?: runCatching { aiClient.currentModelName() }.getOrDefault("").ifBlank { "自动" }

        var lastRaw = ""
        var lastKind = ""
        var lastDetail = ""

        fun accept(raw: String, source: String): JsonOutcome? {
            when (val parsed = com.tomato.clock.ai.JsonResilience.parseObject(raw)) {
                is com.tomato.clock.ai.JsonResilience.Result.Ok -> {
                    if (parsed.repaired) {
                        com.tomato.clock.ai.AiJsonLog.record(
                            task, modelLabel,
                            parsed.repairs.joinToString("+").ifBlank { "repaired" },
                            "抽取修复后解析成功（$source）", raw
                        )
                    }
                    return JsonOutcome.Ok(parsed.obj, raw, parsed.repaired, parsed.repairs)
                }
                is com.tomato.clock.ai.JsonResilience.Result.Failed -> {
                    if (raw.isNotBlank()) {
                        lastRaw = raw
                        lastKind = parsed.kind.label
                        lastDetail = parsed.message
                    } else {
                        lastKind = com.tomato.clock.ai.JsonResilience.ErrorKind.EMPTY.label
                        lastDetail = parsed.message
                    }
                }
            }
            return null
        }

        // 1) JSON Mode 主路径（流式回退且已有输出时跳过）
        val first: AiResult<JsonObject>? = if (skipJsonMode) null else try {
            countCall()
            withDeadline(timeoutMs) { aiClient.completeJsonObject(bound) }
        } catch (_: TimeoutCancellationException) {
            return JsonOutcome.Err(timeoutMessage)
        } catch (t: Throwable) {
            AiResult.Failure.Network(t)
        }
        if (first != null) when (first) {
            is AiResult.Success -> return JsonOutcome.Ok(first.data, first.data.toString())
            is AiResult.Failure.Parse -> accept(first.raw, "jsonMode")?.let { return it }
            is AiResult.Failure -> Unit
        }

        // 2) 纯文本回退：部分中转/推理模型不支持 json_object
        budgetGuard(prefix)?.let { return JsonOutcome.Err(it, lastRaw, lastKind) }
        val retry = try {
            countCall()
            withDeadline(timeoutMs) { aiClient.complete(bound.copy(jsonMode = false)) }
        } catch (_: TimeoutCancellationException) {
            return JsonOutcome.Err(timeoutMessage)
        } catch (t: Throwable) {
            AiResult.Failure.Network(t)
        }
        when (retry) {
            is AiResult.Success -> accept(retry.data.content, "plain")?.let { return it }
            is AiResult.Failure -> {
                // 首次不是解析失败（网络/鉴权/额度等）时，沿用原有错误语义
                if (skipJsonMode || first !is AiResult.Failure.Parse) {
                    return JsonOutcome.Err(prefix + "：" + retry.describe(), lastRaw, lastKind)
                }
            }
        }
        if (lastRaw.isBlank() && lastKind != com.tomato.clock.ai.JsonResilience.ErrorKind.EMPTY.label) {
            return JsonOutcome.Err(
                prefix + "：" + if (retry is AiResult.Failure) retry.describe() else "AI 返回内容为空",
                lastRaw, lastKind
            )
        }

        // 3) 带错误反馈的重试：把原始输出与错误类型一起塞回下一轮，温度更低，最多 2 次
        var feedbackRaw = lastRaw
        var feedbackKind = lastKind.ifBlank { com.tomato.clock.ai.JsonResilience.classify(lastRaw).label }
        for (attempt in 1..2) {
            val fixRequest = bound.copy(
                messages = bound.messages +
                    ChatMessage(ChatRole.ASSISTANT, ChatContent.Text(feedbackRaw.take(4000))) +
                    ChatMessage(
                        ChatRole.USER,
                        ChatContent.Text(
                            "你上一次的输出无法解析为合法 JSON（错误类型：$feedbackKind）。原始输出如下：\n" +
                                feedbackRaw.take(4000) +
                                "\n\n请只输出修正后的合法 JSON 对象，不要任何解释文字，不要 Markdown 代码围栏，不要调用任何工具。"
                        )
                    ),
                jsonMode = false,
                temperature = (bound.temperature - 0.2).coerceAtLeast(0.0)
            )
            val fixed = try {
                countCall()
                withDeadline(timeoutMs) { aiClient.complete(fixRequest) }
            } catch (_: TimeoutCancellationException) {
                return JsonOutcome.Err(timeoutMessage)
            } catch (t: Throwable) {
                AiResult.Failure.Network(t)
            }
            if (fixed is AiResult.Success) {
                val text = fixed.data.content
                accept(text, "feedback#$attempt")?.let { return it }
                if (text.isNotBlank()) {
                    feedbackRaw = text
                    feedbackKind = lastKind
                }
            } else if (fixed is AiResult.Failure) {
                com.tomato.clock.ai.AiJsonLog.record(
                    task, modelLabel,
                    feedbackKind.ifBlank { "parse" },
                    "反馈重试请求失败：" + fixed.describe(), feedbackRaw
                )
                break
            }
        }

        // 4) 降级记录：原始输出完整落盘，标注任务/模型/错误类型/已降级
        val kind = lastKind.ifBlank { com.tomato.clock.ai.JsonResilience.classify(lastRaw).label }
        com.tomato.clock.ai.AiJsonLog.record(
            task, modelLabel, kind,
            "抽取修复与反馈重试均失败，由调用方降级：" + lastDetail, lastRaw,
            degraded = true
        )
        val msg = prefix + "：" + when {
            lastRaw.isBlank() -> "AI 返回内容为空"
            else -> "AI 返回内容不是合法 JSON（$kind）"
        }
        return JsonOutcome.Err(msg, lastRaw, kind)
    }

    /**
     * 0.4.56：SSE 流式 JSON 请求（规范题 / 备课首段）。
     *  - 模型边吐 token 边用 [LectureStreamPreview] 解析半截 JSON，通过 [LectureEvent.Partial] 实时渲染；
     *  - 流结束后仍走完整的 [JsonResilience] 抽取修复 + schema 校验（由调用方执行）；
     *  - 流式不受支持/失败/输出无法解析时自动回退现有非流式 [requestJson]，不影响兼容性。
     */
    private suspend fun requestJsonStreaming(
        request: ChatRequest,
        prefix: String,
        timeoutMs: Long = 0L,
        model: com.tomato.clock.ai.AiModelSelection? = null,
        task: String = prefix,
        stage: LectureStage,
        onEvent: (LectureEvent) -> Unit
    ): JsonOutcome {
        val timeoutMessage = prefix + "：AI 响应超时（" + (timeoutMs / 1000) + " 秒），请重试或换一个更快的模型"
        // 0.4.65：调用预算熔断
        budgetGuard(prefix)?.let { return JsonOutcome.Err(it, "", "") }
        val bound = if (model != null) request.copy(modelSelection = model) else request
        val modelLabel = model?.model?.takeIf { it.isNotBlank() }
            ?: runCatching { aiClient.currentModelName() }.getOrDefault("").ifBlank { "自动" }
        val raw = StringBuilder()
        var lastEmitted = 0
        fun emitPreview(force: Boolean) {
            val text = raw.toString()
            if (text.isBlank()) return
            // 0.4.65：半截 JSON 解析成本随全文长度线性增长，阈值同步放大，
            // 把整段流式解析从 O(n²) 压回 O(n)，长输出流式期间主线程不再掉帧
            val minDelta = when {
                text.length > 3000 -> 500
                text.length > 1200 -> 200
                else -> 36
            }
            if (!force && text.length - lastEmitted < minDelta) return
            lastEmitted = text.length
            val preview = LectureStreamPreview.parse(stage, text)
            onEvent(
                LectureEvent.Partial(
                    stage = stage,
                    title = preview.title,
                    body = preview.body,
                    lines = preview.lines,
                    receivedChars = text.length
                )
            )
        }

        var streamResult: AiResult<ChatResponse> = AiResult.Failure.Disabled
        var thrown: Throwable? = null
        var contentDeltas = 0
        val streamStart = System.currentTimeMillis()
        countCall()
        val result: AiResult<ChatResponse>? = try {
            withDeadline(timeoutMs) {
                coroutineScope {
                    val events = Channel<AiStreamEvent>(Channel.UNLIMITED)
                    val job = launch {
                        val r = try {
                            aiClient.completeStream(bound) { ev -> events.send(ev) }
                        } catch (t: Throwable) {
                            if (t is CancellationException) throw t
                            thrown = t
                            AiResult.Failure.Network(t)
                        }
                        streamResult = r
                        events.close()
                    }
                    for (ev in events) {
                        if (ev is AiStreamEvent.Content) {
                            contentDeltas++
                            raw.append(ev.delta)
                            emitPreview(false)
                        }
                    }
                    job.join()
                    streamResult
                }
            }
        } catch (_: TimeoutCancellationException) {
            return JsonOutcome.Err(timeoutMessage)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            thrown = t
            null
        }

        // 诊断日志：便于真机排查「流式是否生效 / 为什么回退」；不记录题目与 Key
        runCatching {
            android.util.Log.w(
                "LectureStream",
                "task=$task stream done chars=${raw.length} deltas=$contentDeltas " +
                    "result=${result?.let { it.javaClass.simpleName }} cost=${System.currentTimeMillis() - streamStart}ms"
            )
        }
        if (thrown != null) {
            runCatching {
                android.util.Log.w("LectureStream", "task=$task stream threw ${thrown?.message}; fallback non-stream")
            }
            // 非流式路径与旧行为一致：结构化请求会做完整抽取修复/反馈重试
            return requestJson(bound, prefix, timeoutMs, model, task)
        }
        val okResult = result as? AiResult.Success
        val failureParseRaw = (result as? AiResult.Failure.Parse)?.raw.orEmpty()
        val rawText = raw.toString().ifBlank { okResult?.data?.content.orEmpty() }.ifBlank { failureParseRaw }
        if (rawText.isNotBlank()) {
            if (raw.isEmpty()) raw.append(rawText)
            emitPreview(true)
            when (val parsed = com.tomato.clock.ai.JsonResilience.parseObject(rawText)) {
                is com.tomato.clock.ai.JsonResilience.Result.Ok -> {
                    if (parsed.repaired) {
                        com.tomato.clock.ai.AiJsonLog.record(
                            task, modelLabel,
                            parsed.repairs.joinToString("+").ifBlank { "repaired" },
                            "流式输出抽取修复后解析成功", rawText
                        )
                    }
                    return JsonOutcome.Ok(parsed.obj, rawText, parsed.repaired, parsed.repairs)
                }
                is com.tomato.clock.ai.JsonResilience.Result.Failed -> {
                    com.tomato.clock.ai.AiJsonLog.record(
                        task, modelLabel, parsed.kind.label,
                        "流式输出解析失败，回退非流式修复：" + parsed.message, rawText
                    )
                    // JSON Mode 已尝试过（流式），回退直接走纯文本修复，不再重复请求一次 json_object
                    return requestJson(bound, prefix, timeoutMs, model, task, skipJsonMode = true)
                }
            }
        }
        val failure = result as? AiResult.Failure
        // 明确不支持流式 / 协议类 400 / 空内容 / 解析失败 → 回退非流式
        val fallbackToNonStream = failure == null ||
            failure is AiResult.Failure.Disabled ||
            failure is AiResult.Failure.Unsupported ||
            failure is AiResult.Failure.Parse ||
            (failure is AiResult.Failure.Network && looksLikeStreamUnsupported(failure.cause?.message.orEmpty()))
        if (fallbackToNonStream) {
            runCatching {
                android.util.Log.w(
                    "LectureStream",
                    "task=$task fallback non-stream: ${failure?.describe() ?: "malformed/empty"}"
                )
            }
            return requestJson(bound, prefix, timeoutMs, model, task)
        }
        val err = failure as AiResult.Failure
        return JsonOutcome.Err(prefix + "：" + err.describe(), "", "")
    }

    /** 流式协议不被网关支持时的典型错误（HTTP 400/404/405/501 或明确提及 stream/SSE/response_format）。 */
    private fun looksLikeStreamUnsupported(message: String): Boolean {
        val m = message.lowercase()
        return m.contains("http 400") || m.contains("http 404") || m.contains("http 405") ||
            m.contains("http 501") || m.contains("stream") || m.contains("sse") ||
            m.contains("response_format") || m.contains("unsupported")
    }

    /**
     * 0.4.47：schema 校验失败时的反馈消息——把原始输出 + 具体问题塞回下一轮，
     * 明确要求「只输出修正后的合法 JSON」，避免整段重新生成浪费 token。
     */
    private fun feedbackMessages(raw: String, issues: List<String>): List<ChatMessage> {
        if (raw.isBlank() || issues.isEmpty()) return emptyList()
        return listOf(
            ChatMessage(ChatRole.ASSISTANT, ChatContent.Text(raw.take(5000))),
            ChatMessage(
                ChatRole.USER,
                ChatContent.Text(
                    "上一次输出未通过校验，具体问题：\n" +
                        issues.joinToString("\n") { "- $it" } +
                        "\n请只输出修正后的完整合法 JSON 对象，不要任何解释文字，不要 Markdown 代码围栏，不要调用任何工具。"
                )
            )
        )
    }

    private fun fail(
        stage: LectureStage,
        message: String,
        onEvent: (LectureEvent) -> Unit
    ): LectureResult.Failure {
        onEvent(LectureEvent.Stage(stage, LectureStageStatus.FAILED, message))
        return LectureResult.Failure(stage, message)
    }

    // ------------------------------------------------------------------
    // 提示词
    // ------------------------------------------------------------------

    private fun normalizePrompt(raw: String, subjectHint: String, conversationContext: String = ""): String {
        val hint = subjectHint.trim().ifBlank { "（未提供，请根据题目内容判断学科）" }
        return buildString {
            appendLine("你是一位严谨的中小学学科老师兼命题人。请先把学生输入的题目整理成一道规范、无歧义的考试题，并独立解出答案与关键方法。")
            appendLine()
            if (conversationContext.isNotBlank()) {
                appendLine("【同一 AI 对话的上文（仅帮助理解指代与背景；题目以【学生题目】为准）】")
                // 0.4.47：上下文做减法（6000 → 2500 字），减少 token 占用与输出格式错乱诱因
                appendLine(conversationContext.take(2500))
                appendLine()
            }
            appendLine("【学生题目】")
            appendLine(raw)
            appendLine()
            appendLine("【学科提示】")
            appendLine(hint)
            appendLine()
            appendLine("【题目重写要求】")
            appendLine("1. 把题目重写为条件完整、表述规范、可直接作答的考试题：调整语序、统一数学记号、明确所求。")
            appendLine("2. 可以补全原题隐含的合理条件（如函数的定义域、变量的取值范围、几何题的共线约定），但不得改变题意，不得增加或删除实质条件。")
            appendLine("3. 不得在题干中泄露答案、提示或解题步骤；题干是给学生看的，不是解答。")
            appendLine("4. 若原题本身缺少关键条件、无法唯一确定答案，不要编造条件；保留原条件，并在 answer 中说明「条件不足，无法确定」。")
            appendLine("5. 自己完整解一遍题，给出最终答案 answer（简短、可直接核对）和关键方法 keyMethod（一句话）；提炼 2–4 个知识点。")
            appendLine("6. 拟一个简洁标题（不超过 18 个字），判断难度（基础 / 中等 / 较难）与学科。")
            appendLine("7. 给出 2 种解法思路 approaches（若确实只有一种自然解法可只给 1 种）：name 解法名（如「配方法」「求导法」）、idea 一句话核心思路、keySteps 3–5 个关键步骤、caution 一句话易错点。把最适合学生、最稳妥的解法放在第一位作为主推解法；不同解法必须都能得到同一个正确答案。")
            appendLine()
            appendLine("【输出格式｜硬性约束】只输出一个合法 JSON 对象；禁止输出任何解释文字、思考过程或 Markdown 代码围栏（```）；字段名必须与下方示例完全一致，不要增删字段名：")
            appendLine("""{"title":"简洁标题","subject":"高中数学","normalizedText":"完整规范的题干（纯文本，不含答案）","knowledgePoints":["知识点1","知识点2"],"answer":"最终答案","keyMethod":"关键方法","difficulty":"中等","approaches":[{"name":"配方法","idea":"化成顶点式看最值","keySteps":["配方","找顶点","比较端点"],"caution":"别漏端点"}]}""")
        }
    }

    /**
     * 0.4.59：第一级「只出整课大纲」提示词——短输出、快返回，先让用户看到课程骨架；
     * 每步只给 title、seconds、keyPoint（一句话要点），不写分镜。
     */
    private fun outlinePrompt(
        problem: LectureProblem,
        conversationContext: String,
        personalNotes: String
    ): String = buildString {
        appendLine("你是善于启发的理科名师。请先为下面这道题设计一节 AI 讲题动画微课的整课大纲（只出大纲，不写分镜）。")
        appendLine("【第一级：只出整课大纲】本次只输出课程骨架，不写任何分镜内容。")
        appendLine("【学科】" + problem.subject.ifBlank { "（未提供）" } + "；【题目】" + problem.title)
        appendLine("【规范题干】" + problem.normalizedText.take(1800))
        if (problem.answer.isNotBlank()) appendLine("【参考答案】" + problem.answer.take(400))
        if (problem.keyMethod.isNotBlank()) appendLine("【关键方法】" + problem.keyMethod.take(240))
        if (problem.knowledgePoints.isNotEmpty()) appendLine("【知识点】" + problem.knowledgePoints.take(6).joinToString("、"))
        if (problem.approaches.isNotEmpty()) {
            appendLine("【解题思路】")
            problem.approaches.take(3).forEachIndexed { i, a ->
                appendLine("${i + 1}. ${a.name}：${a.idea.take(80)}")
            }
        }
        if (conversationContext.isNotBlank()) {
            appendLine("【同一 AI 对话的上文（仅辅助衔接，不要重复）】")
            appendLine(conversationContext.take(900))
        }
        if (personalNotes.isNotBlank()) {
            appendLine("【学生个人错题/笔记（仅作参考）】")
            appendLine(personalNotes.take(900))
        }
        appendLine("【大纲要求】")
        appendLine("1. 共 5–8 步，按真实讲课顺序：读题审题 → 思路/方法 → 关键推导（可拆多步）→ 易错点/检验 → 结论与方法归纳。")
        appendLine("2. 最后一步必须是收束/总结，回扣题目结论并提炼方法。")
        appendLine("3. 每步只给：title（≤18 字，不能重复）、seconds（预计讲解秒数 12–60）、keyPoint（一句话要点，≤30 字）。")
        appendLine("4. 只设计大纲，不要写 narration、board、cues、steps、scene、题目答案等分镜内容。")
        appendLine("【输出格式｜硬性约束】只输出一个合法 JSON 对象，不要解释文字、不要 Markdown 围栏、不要调用工具：")
        appendLine("""{"title":"微课标题","outline":[{"title":"步骤标题","seconds":20,"keyPoint":"这一步要讲清的一句话要点"}]}""")
    }

    internal fun preparePrompt(
        problem: LectureProblem,
        sources: List<LectureSource>,
        conversationContext: String = "",
        personalNotes: String = ""
    ): String {
        val kp = problem.knowledgePoints.joinToString("、").ifBlank { "（未提供）" }
        val sourceBlock = buildSourceBlock(sources)
        val primary = problem.approaches.firstOrNull()
        val approachLine = if (primary != null && (primary.name.isNotBlank() || primary.idea.isNotBlank())) {
            val steps = primary.keySteps.joinToString(" → ").ifBlank { "（未分步）" }
            "【主推解法（0.4.36：备课主线请按此展开）】" +
                primary.name.ifBlank { "主解法" } + "：" + primary.idea +
                "；关键步骤：" + steps +
                "；易错点：" + primary.caution.ifBlank { "（无）" } +
                "。若有其他备选解法，不要在主线里混着讲，可在最后一步一句话提及。"
        } else ""
        return buildString {
            appendLine("你是一位善于启发的理科名师，正在为学生录制一节「AI 讲题」动画微课。请像欧拉讲题、豆包爱学一样，把学生真正讲懂，而不是把答案一甩了之。")
            appendLine()
            appendLine("【题目信息】")
            appendLine("标题：" + problem.title.ifBlank { "（未命名）" })
            appendLine("学科：" + problem.subject.ifBlank { "（未提供）" })
            appendLine("难度：" + problem.difficulty.ifBlank { "（未提供）" })
            appendLine("规范题干：" + problem.normalizedText)
            appendLine("知识点：" + kp)
            appendLine("参考答案：" + problem.answer.ifBlank { "（未提供，请独立求解并与推导保持一致）" })
            appendLine("关键方法：" + problem.keyMethod.ifBlank { "（未提供，请自行提炼）" })
            appendLine()
            if (conversationContext.isNotBlank()) {
                appendLine("【同一 AI 对话的上文（学生在此前聊过的内容与当前空间资料；与本次讲题共享，勿提出已知信息）】")
                // 0.4.47：上下文做减法（6000 → 2500 字），单次输出更稳、响应更快
                appendLine(conversationContext.take(2500))
                appendLine()
            }
            appendLine("【联网检索资料（供备课参考）】")
            appendLine(sourceBlock)
            appendLine()
            if (personalNotes.isNotBlank()) {
                appendLine("【学生个人错题本 / 复习卡片（本地检索，可能相关；酌情引用以建立联系，如「你之前在这类题上卡过…」，不要编造未列出的记录）】")
                appendLine(personalNotes)
                appendLine()
            }
            if (approachLine.isNotBlank()) {
                appendLine(approachLine)
                appendLine()
            }
            appendLine("【教学要求（务必逐条落实）】")
            appendLine("1. 先读题、标条件：带着学生圈出已知、所求与隐含条件（如定义域、闭区间），说明这些条件为什么重要。")
            appendLine("2. 启发式拆解：先问「这道题在考什么」「看到什么特征就想到什么」，用设问、类比、反例引发思考，让每一步都讲清「为什么」。")
            appendLine("3. 搭知识桥梁：把当前题与已学概念、公式、方法连接起来（如配方法、对称轴、单调性），说清楚适用条件。")
            appendLine("4. 分步推理：不要跳步，关键计算与变形要完整，每一步交代依据，形成推理链。每一步 narration 的第一句必须先自然承接上一步的结论（如「刚才我们得到了……，接下来……」），再展开新内容；步与步之间要有过渡句，不允许话题突兀跳转。")
            appendLine("4.1 【禁止一上来就展示完整解题过程】第 1 步只读题、标条件、给思考方向，第 2 步只定思路，不要在第 1 步把完整推导、最终答案或整份解答一次性倒出来；后续步骤每步只推进一个关键动作，结论/答案放到收束步骤再揭晓。")
            appendLine("4.2 【得分关键步骤一个都不能少】所有采分点（列式、定理/公式依据、关键变形、定义域/取值检验、作答结论）都必须在 steps 与 cues 中完整出现，不得跳过；非核心计算（如基础求导、移项、通分、代入化简）可以写成一行动作说明简化，但仍必须完整呈现结果，禁止凭空跳到下一步结果。")
            appendLine("4.3 【文字稿与板书逐行同步】每步 cues 的每一句 say 都必须配一条 cue.board（像老师边说边写：先说先写、后说后写）；板书内容严格按 speaking 顺序逐行出现，不提前剧透后面句子的式子，也不出现 say 里没提到的结论。")
            appendLine("5. 点出易错点：明确提醒最常见的错误（如漏看定义域、混淆顶点与端点、忘记比较端点），并说明如何规避。")
            appendLine("6. 最后收束：回到题目本身给出清晰结论，并提炼可迁移的方法或套路。")
            appendLine("7. 共 5–8 个教学步骤，顺序为：读题 → 拆解/搭桥 → 分步推理（可多步）→ 易错点 → 总结。")
            appendLine("8. narration 是朗读稿：用自然口语的中文，像老师面对面对学生说话。不能出现 LaTeX、星号、井号、竖线等 Markdown/公式符号，不要念生硬的符号串；公式用中文读法，例如「x 的平方减四 x 加三」「二分之一」。每步 60–140 字，适合直接 TTS 朗读。")
            appendLine("""9. board 是给屏幕「看」的板书：Markdown 文本，可含行内公式 ${'$'}...${'$'} 与块级公式 ${'$'}${'$'}...${'$'}${'$'}（LaTeX），也可用 \\(...\\) 行内公式。公式要与 narration 对应，常用 \frac、\sqrt、^、_、\le、\ge、\in、\times 等简单命令，不要用 \begin{aligned} 等复杂环境。公式里如果要写中文，必须用 \text{中文} 包住。不要整段重复朗读稿。""")
            appendLine("10. formula 只放本步一行核心公式的纯 LaTeX（不要带 ${'$'} 定界符、不要写 Markdown 粗体/列表、不要写题目选项或整段中文说明；公式里需要中文时用 \text{...}），没有则留空字符串。")
            appendLine("11. 顶层 scene 是整节课共用的基础图，只放题目本来就有的对象；没有几何图形就省略 scene。")
            appendLine("""   - 平面：{"dim":2,"points":[{"id":"A","x":0,"y":0,"label":"A"},{"id":"B","x":4,"y":0,"label":"B"}],"lines":[{"id":"AB","from":"A","to":"B"}]}""")
            appendLine("""   - 立体：{"dim":3,"points":[{"id":"A","x":0,"y":0,"z":0,"label":"A"},{"id":"A1","x":0,"y":0,"z":4,"label":"A₁"}],"lines":[{"id":"AA1","from":"A","to":"A1","style":"dashed"}],"polygons":[{"id":"f1","points":["A","B","C"]}]}""")
            appendLine("""   - 立体图必须给真实三维坐标（z 是高度），被遮挡的棱加 "style":"dashed"，平面用 polygons 声明。""")
            appendLine("12. 每个 step 可给 cues：一句话一动作，这是「讲到哪画到哪」的关键。格式：")
            appendLine("""   {"say":"我们过点 A 作 BC 的平行线","ops":[{"op":"parallel","id":"l1","through":"A","of":["B","C"]}],"focus":["l1"]}""")
            appendLine("   - say 是这一句要念的话，10–30 字，必须是能直接朗读的口语，不能出现符号、公式或 LaTeX。")
            appendLine("   - ops 里禁止写坐标（只有 point 补点可以写），只写构造意图；引用的 id 必须是 scene 已有的或前面 op 刚生成的。")
            appendLine("   - 可用 op：point / segment / line / ray / polygon / circle / midpoint / parallel / perpendicular / intersect / foot / angle / label。")
            appendLine("""   - 常用写法：中点 {"op":"midpoint","id":"M","of":["A","B"]}；过点作平行 {"op":"parallel","id":"l1","through":"A","of":["B","C"]}；""")
            appendLine("""     作垂线 {"op":"perpendicular","id":"h","through":"A","of":["B","C"]}；求交点 {"op":"intersect","id":"F","line":"l1","of":["D","E"]}；垂足 {"op":"foot","id":"H","from":"A","line":"BC"}；""")
            appendLine("""     连线 {"op":"segment","id":"AF","from":"A","to":"F","style":"dashed"}；填充面 {"op":"polygon","id":"f2","ids":["A","B","C"]}；角标记 {"op":"angle","id":"a1","vertex":"B","of":["A","C"],"label":"90°"}。""")
            appendLine("   - focus 写这一句要重点强调的对象 id（点、线、面、角），这一句念到就亮起来；没有就留空数组。")
            appendLine("   - 可给每句一个 board：与 say 对应的短板书（10–20 字，如关键式子、结论短语，可含 $ 行内公式）。短板书是这句话上黑板的内容，say 是朗读稿；两者含义一一对应。没有就留空字符串。")
            appendLine("   - 【文字稿与板书严格对应】say 里只要出现具体板书动作，board 必须同步写出对应内容，不得只说只写：① say 说「列个小表格 / 画个表 / 整理成表格 / 列表对比」时，board 必须给出 Markdown 表格（用 | 列名 | 列名 | 表头、| --- | --- | 分隔、| 数据 | 数据 | 数据行，整张表写在同一句 board 里，用 \\n 换行），表头与数据行必须和 say 念到的内容一致；② say 说「设…… / 记…… / 两边同时…… / 代入……」时 board 必须写出对应的式子；③ say 说「标出 / 圈出 / 填上」时 board 必须出现对应文字或数值；④ board 里不得出现 say 没有提到的结论或公式。")
            appendLine("   - marks：这一句念到时老师同步用铅笔在黑板/题干上做的批注（0–2 条，只标重点句，全课轮换不同样式）。格式：")
            appendLine("""     {"style":"wavy","text":"要标注的原文片段","note":"关键条件","target":"problem"}""")
            appendLine("""     {"style":"arrow","text":"起点原文片段","to":"终点原文片段","note":"对应关系","target":"problem"}""")
            appendLine("     * style 从 wavy（波浪线）/ box（框出）/ circle（圈出）/ highlight（荧光笔）/ underline（下划线）/ double（双下划线）/ line（连线）/ arrow（箭头）中轮换使用，增强手写课堂感，不要全课只用一种；line/arrow 用于把两个相关条件或式子连起来，必须填 to（同一目标文本里的另一段原文），说明指向关系。")
            appendLine("     * target=\"problem\"：在【规范题干】原文里原样复制要圈画的连续片段（如 \"x→0\" 或 \"x \\\\to 0\"、\"定义域\"、\"最大值\"），比如念到「圈出关键条件 x 趋于 0」时就把题干里的 x→0 圈出来；target=\"line\"：text 必须是本句 say 中连续出现的短语；target=\"formula\"：text 必须是本步 formula 中的一段；target=\"board\"：text 在本步 board 中。")
            appendLine("     * note 是短旁批（如「关键条件」「易错」「核心公式」，不超过 6 字），可留空；第一步（读题）至少给 1 个 target=\"problem\" 的批注，把关键条件直接标在题干上。")
            appendLine("   - 一步给 3–6 句 cues，各句 say 连起来要覆盖该步 narration 的完整内容，顺序一致。")
            appendLine("13. 立体几何题必须用 dim=3 的 scene；讲截面或某个平面时用 polygon op 生成面并 focus 它，不要退回 visual 的 geometry。")
            appendLine("""14. 函数题含参数（a、b、c、k、m 等）时，在该步给 params：[{"name":"a","value":1,"min":-5,"max":5,"step":0.5}]，expression 直接用参数名写（如 a*x^2+b*x+c），前端会生成滑块实时重画，禁止把系数写死。""")
            appendLine("15. visual 用于几何以外的板书式画布，只能选 none / graph / number_line / geometry / bars 之一，并严格按下列字段输出（未用到的字段可省略）：")
            appendLine("""   - graph：{"type":"graph","expression":"x^2-4x+3","xMin":-1,"xMax":4,"yMin":-2,"yMax":5,"markers":[{"x":2,"label":"顶点 (2,-1)"}],"caption":"..."}""")
            appendLine("     expression 必须是只含 x、参数名、数字、+ - * / ^、括号和 sqrt/sin/cos/tan/log/ln/exp/abs 等函数的安全表达式（不要写 f(x)=，不要 LaTeX 反斜杠），并保证 xMin < xMax。")
            appendLine("""   - number_line：{"type":"number_line","xMin":-1,"xMax":4,"markers":[{"x":2,"label":"对称轴"}],"ranges":[{"from":0,"to":2,"label":"递减"}],"caption":"..."}""")
            appendLine("""   - geometry：{"type":"geometry","points":[{"id":"A","x":0,"y":0,"label":"A"},{"id":"B","x":3,"y":0,"label":"B"}],"segments":[{"from":"A","to":"B"}],"caption":"..."}；segments 的 from/to 必须引用 points 里出现的 id。""")
            appendLine("""   - bars：{"type":"bars","bars":[{"label":"甲","value":3,"max":5}],"caption":"..."}""")
            appendLine("""   - none：{"type":"none"}，只展示板书。""")
            appendLine("   至少 2 个步骤能可视化（scene 作图或 visual 非 none），并且要和该步推理内容对应：几何优先 scene+cues，函数/方程优先 graph，不等式/区间 number_line，统计/比例 bars；markers 的 x 尽量落在 xMin..xMax 内。")
            appendLine("16. estimatedSeconds 按朗读时长估计（约每秒 4–5 字），取 12–35 的整数。")
            appendLine("17. keyPoint：一句话点出本步核心，不超过 24 字。")
            appendLine("18. outline：与 steps 一一对应，每项为 {\"title\":\"与对应步骤相同的标题\",\"seconds\":该步的 estimatedSeconds}。")
            appendLine("19. 所有数学内容必须正确：计算要复算，结论要与参考答案一致；若发现参考答案有误，按正确推导讲解。")
            appendLine("20. quickChecks：随堂小测，给 1–2 道低难度单选题（检测是否跟上，不考偏题怪题），每题 4 个选项、answerIndex 从 0 开始、explanation 一句话说明。题目要基于本课关键步骤。没有把握可给空数组。")
            appendLine("21. variant：讲完后的同类变式题，只改数字或换一个问法，难度与原题相当；给 question（完整题目）、answer（最终答案）、hint（一句话思路提示，不直接给答案）、explanation（简要解析）。")
            appendLine("22. warmups：正式讲解前的「先想一想」启发式提问，给 1–2 道（优先 2 道），不要直接泄露答案或完整推导。每题：question 引导性问题（如「2x 表示什么？」「怎样抵消左边的 3？」）、options 3–4 个选项、answerIndex 正确答案下标（从 0 开始）、hint 一句话思考方向、reference 一句话参考思路。没有把握可给空数组。")
            appendLine("23. teachBack：课后「换我来讲」脚手架。startLine 是 AI 写给学生的初始步骤（如「2x = 8」），steps 是学生需要自己补全的 3–5 个关键步骤（每项一句话要点，如「两边同时减 3」「两边同时除以 2」「代入检验」），closing 是最终结论。")
            appendLine("24. 【讲题策略·按学生学情动态调整】上文【学生学情与今日状态】给出了建模数据与今日表现时，必须据此调整：① 若基础较弱 / 正确率偏低 / 近期偏难 / 今日专注时长很少或精力不足：步骤拆得更细（每步只做一个小动作）、每句 say 控制在 10–22 字、多给铺垫与过渡句、关键步骤放慢并重复强调；② 若状态良好 / 基础扎实：可适当精炼，每句 say 15–30 字，但同样禁止跳步与剧透；③ 无论学情如何，都不得一开始就给出完整解题过程，必须循序渐进。")
            appendLine()
            appendLine("【输出格式｜硬性约束】只输出一个合法 JSON 对象；禁止输出任何解释文字、思考过程或 Markdown 代码围栏（```）；禁止调用任何工具；字段名必须与下方示例完全一致：")
            appendLine("""{"title":"微课标题","scene":{"dim":2,"points":[],"lines":[]},"outline":[{"title":"步骤标题","seconds":20}],"steps":[{"title":"...","narration":"...","board":"...","formula":"...","estimatedSeconds":20,"keyPoint":"...","cues":[{"say":"...","ops":[],"focus":[]}],"params":[],"visual":{"type":"none"}}],"quickChecks":[{"question":"...","options":["A","B","C","D"],"answerIndex":0,"explanation":"..."}],"variant":{"question":"...","answer":"...","hint":"...","explanation":"..."},"warmups":[{"question":"...","options":["A","B","C"],"answerIndex":0,"hint":"...","reference":"..."}],"teachBack":{"startLine":"2x = 8","steps":["两边同时减 3","两边同时除以 2","代入检验"],"closing":"x = 4"}}""")
        }
    }

    /**
     * 0.4.9 续写分镜：首段已在播放，这一次只写接下来的 1–3 步，不重写整份教案。
     * 提供已写步骤摘要与基础 scene，保证后续 cues 引用既有对象、推理衔接不断。
     */
    internal fun continuationPrompt(
        problem: LectureProblem,
        lesson: LectureLesson,
        conversationContext: String,
        batch: List<String>
    ): String {
        val from = lesson.steps.size + 1
        val to = lesson.steps.size + batch.size
        return buildString {
            appendLine("你是善于启发的理科名师，继续写同一节 AI 讲题动画微课的分镜。前 " + lesson.steps.size + " 步已经写好并且正在播放，这一次只续写第 " + from + " 到第 " + to + " 步。")
            appendLine("【学科】" + problem.subject.ifBlank { "（未提供）" } + "；【题目】" + problem.title)
            appendLine("【规范题干】" + problem.normalizedText.take(1800))
            appendLine("【参考答案】" + problem.answer.take(600))
            appendLine("【关键方法】" + problem.keyMethod.take(300))
            if (conversationContext.isNotBlank()) {
                appendLine("【同一对话上文（仅辅助衔接，不要重复已说过的内容）】")
                // 0.4.47：续写上下文进一步压缩到 1200 字
                appendLine(conversationContext.take(1200))
            }
            appendLine("【整课大纲】")
            lesson.outline.forEachIndexed { i, item -> appendLine((i + 1).toString() + ". " + item.title + "（约 " + item.seconds + " 秒）") }
            appendLine("【只读：已写步骤摘要，禁止重复或改写】")
            lesson.steps.forEachIndexed { i, step ->
                // 0.4.69：最后一步给完整 narration，让续写第一句能准确承接它的结论
                val narr = step.narration.replace(Regex("\\s+"), " ")
                appendLine((i + 1).toString() + ". " + step.title + "：" + narr.take(if (i == lesson.steps.lastIndex) 400 else 160))
            }
            appendLine("【基础 scene（全课共用，不要在本次重定义）】")
            appendLine(Json.encodeToString(LectureScene.serializer(), lesson.scene).take(5000))
            // 0.4.59：检索结果已并行拿到，直接注入后续分镜 prompt，不再另起一次串行检索
            appendLine("【联网检索参考资料（仅作补充，禁止编造来源）】")
            appendLine(buildSourceBlock(lesson.sources).take(1500))
            appendLine("【本次只写这 " + batch.size + " 步，顺序与标题必须一致】")
            batch.forEachIndexed { i, title -> appendLine((from + i).toString() + ". " + title) }
            appendLine("【续写要求】")
            val lastTitle = lesson.steps.lastOrNull()?.title.orEmpty()
            appendLine("1. 承接上一步：第 " + from + " 步 narration 的第一句要先自然承接上面最后一步（第 " + lesson.steps.size + " 步「" + lastTitle + "」）的结论或留下的悬念，再展开新内容；只讲本次列出的新内容，不要重讲、不要跳过大纲步骤、不要提前讲后面的步骤。语气、称呼与已写步骤保持一致，步与步之间要有过渡句。")
            appendLine("2. 每步都要有 title、narration、board、formula、estimatedSeconds、keyPoint、visual；每步 cues 3–6 句，或给足以自动切句的完整 narration。")
            appendLine("3. narration 用自然口语中文，不出现 Markdown/LaTeX；公式用中文读法。board 可用 Markdown 和 $ 行内公式。")
            appendLine("4. cues 的 ops 只能引用原 scene 已有的 id 或前文已经构造出的 id，不能重定义坐标；focus 用同一对象 id。沿用上一段教学语气。")
            appendLine("4.1 cues 每句可带 marks 手写批注（0–2 条，只标重点）：[{\"style\":\"wavy|box|circle|highlight|underline|double|line|arrow\",\"text\":\"原文片段\",\"to\":\"连线/箭头终点原文片段\",\"note\":\"关键条件\",\"target\":\"problem|line|formula|board\"}]；target=problem 时 text 必须原样复制自【规范题干】，target=line 时必须是本句 say 的连续子串；line/arrow 必须给 to；样式轮换使用。")
            appendLine("4.2 每句可给 board：与 say 对应的短板书（10–20 字，可含 $ 行内公式），只上黑板；say 是朗读稿，两者含义一一对应，必须逐句同步（先说先写、不提前剧透）。没有就留空字符串。")
            appendLine("4.2.1 say 说「列个小表格 / 画个表 / 整理成表格 / 列表对比」时，board 必须同步给出 Markdown 表格（| 列名 | 列名 | + | --- | --- | + 数据行，整表写在同一条 board 中，用 \\n 换行），表头与数据必须与 say 一致。")
            appendLine("4.2.2 得分关键步骤不得跳过；非核心计算（基础求导、移项、通分、代入化简）可简化为一行说明，但结果必须完整写出，不能凭空跳到下一步；后续步骤同样不得一上来就给出完整过程或最终答案。")
            appendLine("4.2.3 讲题策略按学生学情动态调整：上文【学生学情与今日状态】显示基础薄弱/正确率偏低/今日专注很少时，步骤更细、句子更短（10–22 字）、多过渡；状态好时可精炼但依旧不跳步。")
            appendLine("5. 最后一步必须是收束/总结；若本次包含大纲最后一步，要明确回到题目给出结论并提炼方法。")
            appendLine("6. 【硬性约束】只返回一个合法 JSON 对象；禁止围栏（```）、禁止解释文字、禁止调用工具；字段名与下方示例一致。格式：")
            appendLine("""{"steps":[{"title":"","narration":"","board":"","formula":"","estimatedSeconds":20,"keyPoint":"","cues":[{"say":"","ops":[],"focus":[],"marks":[]}],"params":[],"visual":{"type":"none"}}]}""")
        }
    }

    private fun buildSourceBlock(sources: List<LectureSource>): String {
        if (sources.isEmpty()) {
            return "（本次未联网检索到可参考资料，请基于通用教材知识备课，不要虚构引用或来源。）"
        }
        return sources.take(4).mapIndexed { index, s ->
            val title = s.title.replace(Regex("\\s+"), " ").trim().ifBlank { "未命名资料" }
            val snippet = s.snippet.replace(Regex("\\s+"), " ").trim().take(300).ifBlank { "（无摘要）" }
            buildString {
                append(index + 1).append(". ").append(title)
                if (s.url.isNotBlank()) append("（").append(s.url.trim()).append("）")
                append("\n   摘要：").append(snippet)
            }
        }.joinToString("\n")
    }

    private fun retrieveQuery(problem: LectureProblem): String {
        return (listOf(problem.subject, problem.title) + problem.knowledgePoints.take(3))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")
    }

    private fun fallbackTitle(normalizedText: String): String {
        return normalizedText.replace(Regex("\\s+"), " ").trim().take(18)
    }

    // ------------------------------------------------------------------
    // 教案 JSON → LectureLesson 解析（全程容错：单个 visual 异常不丢整课）
    // ------------------------------------------------------------------

    private fun parseSteps(rawSteps: List<JsonObject>): List<LectureStep> {
        val out = ArrayList<LectureStep>()
        for (item in rawSteps) {
            val step = runCatching { parseStep(item) }.getOrNull() ?: continue
            out += step
        }
        return out
    }

    private fun parseStep(item: JsonObject): LectureStep? {
        val title = item.str("title").trim()
        val narration = item.str("narration").trim()
        if (title.isEmpty() || narration.isEmpty()) return null
        val seconds = (item.intValue("estimatedSeconds") ?: estimateSeconds(narration)).coerceIn(12, 90)
        val visual = try {
            parseVisual(item["visual"] as? JsonObject)
        } catch (_: Throwable) {
            LectureVisual()
        }
        val (board, formula) = normalizeStepBoardFormula(
            board = item.str("board"),
            formula = item.str("formula")
        )
        return LectureStep(
            title = title.take(60),
            narration = narration,
            board = board,
            formula = formula,
            visual = visual,
            estimatedSeconds = seconds,
            keyPoint = item.str("keyPoint").trim().take(80),
            cues = LectureSceneJson.parseCues(item.array("cues")),
            params = LectureSceneJson.parseParams(item.array("params"))
        )
    }

    private fun estimateSeconds(narration: String): Int {
        val chars = narration.replace(Regex("\\s+"), "").length
        return (chars / 5).coerceIn(12, 90)
    }

    /** 0.4.33：解析随堂小测（缺字段/选项不足则丢弃，不影响整课）。 */
    private fun parseQuickChecks(raw: List<JsonObject>): List<LectureQuickCheck> {
        val out = ArrayList<LectureQuickCheck>()
        for (item in raw.take(3)) {
            val question = runCatching { item.str("question") }.getOrNull().orEmpty().trim()
            val options = runCatching { item.array("options").map { it.toString().trim('"') }.filter { s -> s.isNotBlank() } }
                .getOrNull().orEmpty()
            if (question.isBlank() || options.size < 2) continue
            val answerIndex = (runCatching { item.intValue("answerIndex") }.getOrNull() ?: 0).coerceIn(0, options.lastIndex)
            val explanation = runCatching { item.str("explanation") }.getOrNull().orEmpty().trim()
            out += LectureQuickCheck(question, options, answerIndex, explanation)
        }
        return out
    }

    /** 0.4.33：解析变式题。 */
    private fun parseVariant(raw: JsonObject?): LectureVariant? {
        if (raw == null) return null
        return runCatching {
            val q = raw.str("question").trim()
            if (q.isBlank()) return@runCatching null
            LectureVariant(
                question = q,
                answer = raw.str("answer").trim(),
                hint = raw.str("hint").trim(),
                explanation = raw.str("explanation").trim()
            )
        }.getOrNull()
    }

    /** 0.4.38：解析「先想一想」提问（缺字段/选项不足按无选项处理，不影响整课）。 */
    private fun parseWarmups(raw: List<JsonObject>): List<LectureWarmup> {
        val out = ArrayList<LectureWarmup>()
        for (item in raw.take(3)) {
            val question = runCatching { item.str("question") }.getOrNull().orEmpty().trim()
            if (question.isBlank()) continue
            val options = runCatching {
                item.array("options").map { it.toString().trim('"') }.filter { s -> s.isNotBlank() }
            }.getOrNull().orEmpty()
            val answerIndex = if (options.size >= 2) {
                (runCatching { item.intValue("answerIndex") }.getOrNull() ?: 0).coerceIn(0, options.lastIndex)
            } else 0
            out += LectureWarmup(
                question = question,
                options = if (options.size >= 2) options else emptyList(),
                answerIndex = answerIndex,
                hint = runCatching { item.str("hint") }.getOrNull().orEmpty().trim(),
                reference = runCatching { item.str("reference") }.getOrNull().orEmpty().trim()
            )
        }
        return out
    }

    /** 0.4.38：解析「换我来讲」脚手架。 */
    private fun parseTeachBack(raw: JsonObject?): LectureTeachBack? {
        if (raw == null) return null
        return runCatching {
            val start = raw.str("startLine").trim()
            val steps = raw.strList("steps").map { it.trim() }.filter { it.isNotEmpty() }.take(6)
            if (start.isBlank() && steps.isEmpty()) return@runCatching null
            LectureTeachBack(
                startLine = start,
                steps = steps,
                closing = raw.str("closing").trim()
            )
        }.getOrNull()
    }

    /** 0.4.36：解析 1–3 个解法思路；空名/空思路的丢弃。 */
    private fun parseApproaches(raw: List<JsonObject>): List<LectureApproach> {
        val out = ArrayList<LectureApproach>()
        for (item in raw.take(3)) {
            out += runCatching {
                LectureApproach(
                    name = item.str("name").trim(),
                    idea = item.str("idea").trim(),
                    keySteps = item.strList("keySteps").map { it.trim() }.filter { it.isNotEmpty() }.take(6),
                    caution = item.str("caution").trim()
                )
            }.getOrNull() ?: continue
        }
        return out.filter { it.name.isNotBlank() || it.idea.isNotBlank() }.take(3)
    }

    /**
     * 0.4.33：互动追问 / 「没听懂」重讲。
     * 带当前步骤与最近对话上下文，避免重复已解释内容；返回口语化补充稿 + 可选板书。
     */
    suspend fun followUp(
        lesson: LectureLesson,
        stepIndex: Int,
        mode: FollowUpMode,
        question: String,
        history: List<LectureTutorTurn>,
        model: com.tomato.clock.ai.AiModelSelection? = null
    ): Result<LectureFollowUpReply> {
        val step = lesson.steps.getOrNull(stepIndex.coerceIn(0, lesson.steps.lastIndex.coerceAtLeast(0)))
            ?: return Result.failure(IllegalStateException("教案里没有这一步骤"))
        val prompt = buildString {
            appendLine("你是一位善于启发的学科老师，正在一对一给学生讲题。学生正在听第 ${stepIndex + 1} 步「${step.title}」。")
            appendLine("【题目】" + lesson.problem.normalizedText.take(1200))
            appendLine("【参考答案】" + lesson.problem.answer.take(400))
            appendLine("【当前步骤讲解原稿】" + step.narration.take(600))
            if (step.board.isNotBlank()) appendLine("【当前步骤板书】" + step.board.take(500))
            // 0.4.35：追问时也带上学生相关的个人错题/笔记
            val personal = runCatching { personalKnowledge?.retrieve(lesson.problem) }.getOrNull().orEmpty()
            if (personal.isNotEmpty()) {
                appendLine("【学生个人错题本 / 复习卡片（可能相关，酌情引用，不要编造）】")
                appendLine(PersonalRagRules.format(personal))
            }
            appendLine("【最近对话】")
            appendLine(LectureInteractionRules.historyBlock(history))
            when (mode) {
                FollowUpMode.CONFUSED ->
                    appendLine("【学生反馈】没听懂这一步。请换一种更简单、更基础的说法重讲：先用一句大白话点明这一步在做什么，再给一个具体例子或类比，最后回到本题对应位置。不要原样重复原稿，不要一次灌太多。")
                FollowUpMode.QUESTION ->
                    appendLine("【学生追问】" + question.take(400) + "\n请直接、具体地回答这个问题，并结合当前步骤，必要时指出常见误区。")
            }
            appendLine()
            appendLine("【要求】")
            appendLine("1. say：给学生的口头回答，2–4 句自然口语中文，像面对面说话，60–140 字；不能出现 LaTeX、Markdown 符号；公式用中文读法。")
            appendLine("2. board：要直接续写在黑板上的内容（必填，不要留空）：用 Markdown + \$行内公式\$ 或 \$\$块级公式\$\$ 写出回答的推导步骤、关键公式或要点，像老师接着往黑板下面写；公式里的中文用 \\text{...} 包住，中文解释放在公式外；不要照抄 say 的口头话，也不要只写一句空话。")
            appendLine("3. 数学必须正确；不确定就说明不确定，不要编造。")
            appendLine("4. 只输出合法 JSON：{\"say\":\"...\",\"board\":\"...\"}")
        }
        val request = ChatRequest(
            messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text(prompt))),
            jsonMode = true,
            jsonSchema = LectureJsonSchemas.followUp,
            jsonSchemaName = "xike_followup",
            temperature = 0.4,
            maxTokens = 1200,
            profile = AiTaskProfile.FAST
        )
        var out = requestJson(request, "答疑失败", 35_000L, model, task = "followUp")
        // 0.4.55：schema 校验失败（缺 say/board）带错误反馈重试一次，不直接让用户看到失败
        if (out is JsonOutcome.Ok) {
            val issues = LectureJsonSchemas.validateFollowUp(out.obj)
            if (issues.isNotEmpty()) {
                val rawOut = out.raw.ifBlank { out.obj.toString() }
                out = requestJson(
                    request, "答疑失败", 35_000L, model, task = "followUp_retry",
                    extraMessages = feedbackMessages(rawOut, issues)
                )
            }
        }
        return when (out) {
            is JsonOutcome.Ok -> {
                val finalIssues = LectureJsonSchemas.validateFollowUp(out.obj)
                val say = runCatching { out.obj.str("say") }.getOrNull().orEmpty().trim()
                val board = runCatching { out.obj.str("board") }.getOrNull().orEmpty().trim()
                if (finalIssues.isNotEmpty() && say.isBlank()) {
                    Result.failure(IllegalStateException("AI 没有给出有效回复（" + finalIssues.joinToString("；") + "）"))
                } else if (say.isBlank()) {
                    Result.failure(IllegalStateException("AI 没有给出有效回复"))
                } else {
                    Result.success(LectureFollowUpReply(say = say, board = board))
                }
            }
            is JsonOutcome.Err -> Result.failure(IllegalStateException(out.message))
        }
    }

    /** 0.4.33：按需生成变式题（教案自带变式题时无需调用）。 */
    suspend fun generateVariant(
        lesson: LectureLesson,
        model: com.tomato.clock.ai.AiModelSelection? = null
    ): Result<LectureVariant> {
        val prompt = buildString {
            appendLine("你是学科命题老师。根据下面的题目，出一道同类变式题，只改数字或换一个问法，难度相当。")
            appendLine("【原题】" + lesson.problem.normalizedText.take(1500))
            appendLine("【原题答案】" + lesson.problem.answer.take(400))
            appendLine("【关键方法】" + lesson.problem.keyMethod.take(300))
            appendLine("【要求】")
            appendLine("1. 变式题必须完整、可独立作答，不能依赖原题图；若原题依赖图形，请改成文字可描述的等价题。")
            appendLine("2. 自己独立解一遍，保证 answer 正确。")
            appendLine("3. hint 只给一句话思路提示，不泄露最终答案。")
            appendLine("4. 只输出合法 JSON：{\"question\":\"...\",\"answer\":\"...\",\"hint\":\"...\",\"explanation\":\"...\"}")
        }
        val request = ChatRequest(
            messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text(prompt))),
            jsonMode = true,
            jsonSchema = LectureJsonSchemas.variant,
            jsonSchemaName = "xike_variant",
            temperature = 0.5,
            maxTokens = 1400,
            profile = AiTaskProfile.REASONING
        )
        return when (val out = requestJson(request, "变式题生成失败", 45_000L, model, task = "variant")) {
            is JsonOutcome.Ok -> {
                val v = parseVariant(out.obj)
                if (v == null) Result.failure(IllegalStateException("AI 返回的变式题不完整"))
                else Result.success(v)
            }
            is JsonOutcome.Err -> Result.failure(IllegalStateException(out.message))
        }
    }


    /**
     * 0.4.38：「换我来讲」——AI 老师校验学生补全的一步是否到位。
     * 返回 {ok: 是否通过, reply: 给学生的即时反馈}；通过后学生继续下一步。
     */
    suspend fun evaluateTeachBackStep(
        lesson: LectureLesson,
        scaffold: LectureTeachBack,
        stepIndex: Int,
        accepted: List<String>,
        studentInput: String,
        model: com.tomato.clock.ai.AiModelSelection? = null
    ): Result<TeachBackVerdict> {
        val expected = scaffold.steps.getOrNull(stepIndex).orEmpty()
        val prompt = buildString {
            appendLine("你是一位善于启发的学科老师，正在让学生「换我来讲」这道题。你只给了起点，学生需要自己补全后面的关键步骤。")
            appendLine("【题目】" + lesson.problem.normalizedText.take(1200))
            appendLine("【起点】" + scaffold.startLine.take(200))
            appendLine("【完整参考步骤】" + scaffold.steps.joinToString(" → ").take(800))
            appendLine("【学生已完成】" + if (accepted.isEmpty()) "（无）" else accepted.joinToString("；").take(600))
            appendLine("【当前应补全的步骤 ${stepIndex + 1}】" + expected.take(200))
            appendLine("【学生写下的这一步】" + studentInput.take(500))
            appendLine("【判断要求】")
            appendLine("1. 如果学生这一步抓住了关键操作/依据（不要求和标准答案字面一致，意思对即可），ok 为 true，reply 给一句肯定 + 一句补充。")
            appendLine("2. 如果明显缺关键操作或理解偏差，ok 为 false，reply 用启发式追问指出问题，不要直接给出完整答案（最多提示方向）。")
            appendLine("3. 只输出合法 JSON：{\"ok\":true,\"reply\":\"...\"}")
        }
        val request = ChatRequest(
            messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text(prompt))),
            jsonMode = true,
            jsonSchema = LectureJsonSchemas.teachBackJudge,
            jsonSchemaName = "xike_teachback_judge",
            temperature = 0.3,
            maxTokens = 700,
            profile = AiTaskProfile.FAST
        )
        return when (val out = requestJson(request, "换我来讲判定失败", 30_000L, model, task = "teachBackJudge")) {
            is JsonOutcome.Ok -> {
                val ok = runCatching { out.obj.str("ok").lowercase() == "true" || out.obj.toString().contains("\"ok\":true") }
                    .getOrDefault(false)
                val reply = runCatching { out.obj.str("reply") }.getOrNull().orEmpty().trim()
                Result.success(TeachBackVerdict(ok = ok, reply = reply.ifBlank { if (ok) "这一步说得对，继续下一步。" else "再想一想：这一步的依据是什么？" }))
            }
            is JsonOutcome.Err -> Result.failure(IllegalStateException(out.message))
        }
    }

    /**
     * 0.4.38：「换我来讲」——学生补全所有关键步骤后，生成一份以学生口吻为主的个人讲解作品。
     * 返回分段段落列表，便于 UI 逐段「改这一步」精修。
     */
    suspend fun composeTeachBackWork(
        lesson: LectureLesson,
        scaffold: LectureTeachBack,
        accepted: List<String>,
        model: com.tomato.clock.ai.AiModelSelection? = null
    ): Result<List<String>> {
        val prompt = buildString {
            appendLine("你是写作助手。请根据学生自己补全的步骤，整理出一份「以学生第一人称口吻」的讲解作品。")
            appendLine("【题目】" + lesson.problem.normalizedText.take(1200))
            appendLine("【起点】" + scaffold.startLine.take(200))
            appendLine("【学生补全的步骤】")
            accepted.forEachIndexed { i, s -> appendLine("${i + 1}. $s") }
            appendLine("【要求】")
            appendLine("1. 保留学生的思路与用词，不要改成老师讲课口吻；可以润色衔接，但不要新增学生没写过的关键结论。")
            appendLine("2. 分成 3–6 段，适合逐段精修：每段 1–3 句，第一段点题，最后一段给结论。")
            appendLine("3. 只输出合法 JSON：{\"paragraphs\":[\"...\",\"...\"]}")
        }
        val request = ChatRequest(
            messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text(prompt))),
            jsonMode = true,
            jsonSchema = LectureJsonSchemas.teachBackCompose,
            jsonSchemaName = "xike_teachback_compose",
            temperature = 0.5,
            maxTokens = 1200,
            profile = AiTaskProfile.FAST
        )
        return when (val out = requestJson(request, "生成我的讲解失败", 35_000L, model, task = "teachBackCompose")) {
            is JsonOutcome.Ok -> {
                val paragraphs = runCatching { out.obj.strList("paragraphs").map { it.trim() }.filter { it.isNotEmpty() } }
                    .getOrNull().orEmpty()
                if (paragraphs.isEmpty()) Result.failure(IllegalStateException("AI 没有返回有效的讲解段落"))
                else Result.success(paragraphs.take(8))
            }
            is JsonOutcome.Err -> Result.failure(IllegalStateException(out.message))
        }
    }

    private fun parseOutline(arr: List<JsonObject>): List<LectureOutlineItem> =
        arr.mapNotNull { item ->
            val title = item.str("title").trim()
            if (title.isEmpty()) return@mapNotNull null
            val seconds = (item.intValue("seconds") ?: item.intValue("estimatedSeconds") ?: 20).coerceIn(4, 120)
            val keyPoint = item.str("keyPoint").ifBlank { item.str("summary") }.ifBlank { item.str("idea") }
                .replace(Regex("\\s+"), " ").trim().take(48)
            LectureOutlineItem(title.take(60), seconds, keyPoint)
        }.take(12)

    private fun parseVisual(raw: JsonObject?): LectureVisual {
        if (raw == null) return LectureVisual()
        val type = when (raw.str("type").trim().lowercase()) {
            "graph" -> "graph"
            "number_line" -> "number_line"
            "geometry" -> "geometry"
            "bars" -> "bars"
            else -> "none"
        }
        if (type == "none") return LectureVisual(type = "none")
        return try {
            when (type) {
                "graph" -> parseGraphVisual(raw)
                "number_line" -> parseNumberLineVisual(raw)
                "geometry" -> parseGeometryVisual(raw)
                "bars" -> parseBarsVisual(raw)
                else -> LectureVisual()
            }
        } catch (_: Throwable) {
            LectureVisual(type = "none", caption = raw.str("caption").trim().take(120))
        }
    }

    private fun parseGraphVisual(raw: JsonObject): LectureVisual {
        val expression = raw.str("expression").trim()
        val caption = raw.str("caption").trim().take(120)
        val dMin = raw.doubleValue("xMin") ?: -5.0
        val dMax = raw.doubleValue("xMax") ?: 5.0
        if (expression.isEmpty() || expression.length > 300 || dMin >= dMax) {
            return LectureVisual(type = "none", caption = caption)
        }
        val xMin = dMin.coerceIn(-1000.0, 1000.0)
        val xMax = dMax.coerceIn(-1000.0, 1000.0)
        if (xMin >= xMax) return LectureVisual(type = "none", caption = caption)
        if (!isPlottable(expression, xMin, xMax)) return LectureVisual(type = "none", caption = caption)
        var yMin = raw.doubleValue("yMin")?.coerceIn(-1000.0, 1000.0)
        var yMax = raw.doubleValue("yMax")?.coerceIn(-1000.0, 1000.0)
        if (yMin != null && yMax != null && yMin >= yMax) {
            yMin = null
            yMax = null
        }
        return LectureVisual(
            type = "graph",
            expression = expression,
            xMin = xMin,
            xMax = xMax,
            yMin = yMin,
            yMax = yMax,
            markers = sanitizeMarkers(raw.array("markers")),
            caption = caption
        )
    }

    /** 至少有一个采样点能被安全求值器算出来，才把 expression 交给渲染器。 */
    private fun isPlottable(expression: String, xMin: Double, xMax: Double): Boolean {
        if (MathExpression.evaluate(expression, xMin) != null) return true
        if (MathExpression.evaluate(expression, xMax) != null) return true
        val span = xMax - xMin
        for (i in 1..8) {
            val x = xMin + span * i / 9.0
            if (MathExpression.evaluate(expression, x) != null) return true
        }
        return false
    }

    private fun parseNumberLineVisual(raw: JsonObject): LectureVisual {
        val dMin = raw.doubleValue("xMin") ?: -5.0
        val dMax = raw.doubleValue("xMax") ?: 5.0
        if (dMin >= dMax) return LectureVisual()
        val xMin = dMin.coerceIn(-1000.0, 1000.0)
        val xMax = dMax.coerceIn(-1000.0, 1000.0)
        if (xMin >= xMax) return LectureVisual()
        val markers = sanitizeMarkers(raw.array("markers"))
        val ranges = raw.array("ranges").mapNotNull { r ->
            val from = r.doubleValue("from") ?: return@mapNotNull null
            val to = r.doubleValue("to") ?: return@mapNotNull null
            if (from == to) return@mapNotNull null
            val lo = minOf(from, to).coerceIn(-1000.0, 1000.0)
            val hi = maxOf(from, to).coerceIn(-1000.0, 1000.0)
            if (lo >= hi) null else LectureRange(lo, hi, r.str("label").trim().take(40))
        }.take(12)
        if (markers.isEmpty() && ranges.isEmpty()) return LectureVisual()
        return LectureVisual(
            type = "number_line",
            xMin = xMin,
            xMax = xMax,
            markers = markers,
            ranges = ranges,
            caption = raw.str("caption").trim().take(120)
        )
    }

    private fun parseGeometryVisual(raw: JsonObject): LectureVisual {
        val points = raw.array("points").mapIndexedNotNull { index, p ->
            val x = p.doubleValue("x") ?: return@mapIndexedNotNull null
            val y = p.doubleValue("y") ?: return@mapIndexedNotNull null
            val id = p.str("id").trim().ifBlank { "P" + (index + 1) }
            LecturePoint(
                id = id.take(16),
                x = x.coerceIn(-1000.0, 1000.0),
                y = y.coerceIn(-1000.0, 1000.0),
                label = p.str("label").trim().take(40).ifBlank { id }
            )
        }.take(24)
        if (points.isEmpty()) return LectureVisual(type = "none", caption = raw.str("caption").trim().take(120))
        val ids = points.map { it.id }.toSet()
        val segments = raw.array("segments").mapNotNull { s ->
            val from = s.str("from").trim()
            val to = s.str("to").trim()
            if (from.isNotEmpty() && to.isNotEmpty() && from != to && from in ids && to in ids) {
                LectureSegment(from, to)
            } else {
                null
            }
        }.take(32)
        return LectureVisual(
            type = "geometry",
            points = points,
            segments = segments,
            caption = raw.str("caption").trim().take(120)
        )
    }

    private fun parseBarsVisual(raw: JsonObject): LectureVisual {
        val bars = raw.array("bars").mapNotNull { b ->
            val rawValue = b.doubleValue("value") ?: return@mapNotNull null
            val value = rawValue.coerceIn(-1000.0, 1000.0)
            val rawMax = b.doubleValue("max")
            val max = when {
                rawMax == null -> maxOf(abs(value), 1.0)
                rawMax <= 0.0 -> return@mapNotNull null
                else -> rawMax.coerceIn(1e-6, 1000.0)
            }
            LectureBar(label = b.str("label").trim().take(40), value = value, max = max)
        }.take(12)
        if (bars.isEmpty()) return LectureVisual(type = "none", caption = raw.str("caption").trim().take(120))
        return LectureVisual(type = "bars", bars = bars, caption = raw.str("caption").trim().take(120))
    }

    private fun sanitizeMarkers(arr: List<JsonObject>): List<LectureMarker> =
        arr.mapNotNull { m ->
            val x = m.doubleValue("x") ?: return@mapNotNull null
            LectureMarker(
                x = x.coerceIn(-1000.0, 1000.0),
                label = m.str("label").trim().take(40),
                y = m.doubleValue("y")?.coerceIn(-1000.0, 1000.0)
            )
        }.take(12)

    // ------------------------------------------------------------------
    // JsonObject 读取小工具（JSON 抽取/修复统一由 JsonResilience 负责）
    // ------------------------------------------------------------------

    private fun JsonObject.str(key: String): String {
        val p = this[key] as? JsonPrimitive ?: return ""
        return p.contentOrNull?.trim().orEmpty()
    }

    private fun JsonObject.doubleValue(key: String): Double? {
        val p = this[key] as? JsonPrimitive ?: return null
        val v = p.contentOrNull?.trim()?.toDoubleOrNull() ?: return null
        return if (v.isFinite()) v else null
    }

    private fun JsonObject.intValue(key: String): Int? {
        val p = this[key] as? JsonPrimitive ?: return null
        val v = p.contentOrNull?.trim()?.toDoubleOrNull() ?: return null
        if (!v.isFinite()) return null
        return v.coerceIn(-100000.0, 100000.0).toInt()
    }

    private fun JsonObject.array(key: String): List<JsonObject> =
        (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

    private fun JsonObject.strList(key: String): List<String> {
        val arr = this[key] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }.take(8)
    }
}

/**
 * 0.4.52：清洗模型的 board / formula 字段。
 * 模型偶尔把整段题目/带 Markdown 粗体的板书塞进 formula，导致被当成 LaTeX 源码显示；
 * 这里去掉 formula 的多余 $ 定界符，发现它是 Markdown 板书时迁移到 board 并清空 formula。
 */
internal fun normalizeStepBoardFormula(board: String, formula: String): Pair<String, String> {
    val b = board.trim()
    var f = formula.trim()
    if (f.isEmpty()) return b to ""
    f = f.removeSurrounding("$$")
        .removeSurrounding("$")
        .removeSurrounding("\\(", "\\)")
        .removeSurrounding("\\[", "\\]")
        .trim()
    val markdownBlock = f.contains("**") ||
        Regex("""(^|\n)\s*(?:[-*•]|#{1,3})\s""").containsMatchIn(f)
    if (markdownBlock) {
        val merged = when {
            b.isBlank() -> f
            b.contains(f) -> b
            else -> b + "\n\n" + f
        }
        return merged to ""
    }
    return b to f
}

/** 0.4.25：读题结构化输出提示词——只转写、不解答、不补全，看不清处用 [?] 标注并列入 unsure。 */
private const val READ_JSON_PROMPT =
    "你是严谨的学科题目 OCR 助手。只转写，不解题，不补全。\n" +
        "输出 JSON：{\"text\":\"题干原文\",\"latex\":\"关键公式 LaTeX，没有则空字符串\",\"options\":\"选项，没有则空字符串\",\"figure\":\"图形要素，没有则空字符串\",\"unsure\":[\"看不清的位置\"]}\n" +
        "看不清的地方在原位用 [?] 标出并列入 unsure，禁止猜测。只输出 JSON，不要额外解释。"

private val readJson = Json { ignoreUnknownKeys = true; isLenient = true }
