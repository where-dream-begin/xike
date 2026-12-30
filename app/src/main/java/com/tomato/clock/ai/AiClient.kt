package com.tomato.clock.ai

import android.util.Log
import com.tomato.clock.data.datastore.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

interface AiClient {
    /** true = baseUrl/model/Key 均已配置且 ai_enabled=true；配置存于 DataStore（异步），故为 suspend（000 v1.3） */
    suspend fun isConfigured(): Boolean
    suspend fun complete(request: ChatRequest): AiResult<ChatResponse>
    suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject>

    /**
     * 2026-12-27 v10.4 会话级模型选择：null = 跟随设置（auto）；
     * 传具体模型名则优先使用该模型。默认空实现，既有测试替身无需改动。
     */
    fun setModelOverride(model: String?) {}

    /**
     * 2026-12-27 0.2.5：同时指定提供商与模型（同名模型存在多个提供商时用于优先）；
     * 默认退化为 [setModelOverride]。
     */
    fun setModelSelection(providerId: String?, model: String?) {
        setModelOverride(model)
    }

    /** 2026-12-27 0.2.7：当前实际会优先使用的模型名（用于挑选模型专属提示词）；未知返回空串 */
    suspend fun currentModelName(): String = ""

    /** 2026-12-27 0.2.7：当前会话手动选择的提供商 / 模型；auto 时返回 null。 */
    fun currentModelSelection(): AiModelSelection? = null

    /** 0.4.8：当前配置里是否至少有一个模型声明支持该输入模态（未知按不支持处理，走回退）。 */
    suspend fun supportsInput(modality: InputModality): Boolean = modality == InputModality.TEXT

    /**
     * 0.4.9：指定一个模型检查输入能力，不借用其它模型。
     * [selection] 为 null 时沿用当前 auto 规则（默认实现兼容旧测试替身）。
     */
    suspend fun supportsInput(modality: InputModality, selection: AiModelSelection?): Boolean =
        if (selection == null) supportsInput(modality) else modality == InputModality.TEXT

    /**
     * 0.4.26：读图失败时自动跑一次图片探针并回写能力（只在还没探针过的模型上启用）。
     * 返回探针后该模型是否确认支持图片输入。
     */
    suspend fun probeImageCapability(selection: AiModelSelection): Boolean = false

    /**
     * 流式完成：逐段回调 [AiStreamEvent.Reasoning] / [AiStreamEvent.Content]，结束回调 [AiStreamEvent.Done]。
     * 默认回退到一次性 [complete]，保证既有非流式实现（测试 fake 等）无需改动也能用。
     */
    suspend fun completeStream(
        request: ChatRequest,
        onEvent: suspend (AiStreamEvent) -> Unit
    ): AiResult<ChatResponse> = when (val r = complete(request)) {
        is AiResult.Success -> {
            if (r.data.reasoning.isNotEmpty()) onEvent(AiStreamEvent.Reasoning(r.data.reasoning))
            if (r.data.content.isNotEmpty()) onEvent(AiStreamEvent.Content(r.data.content))
            onEvent(AiStreamEvent.Done(r.data.promptTokens, r.data.completionTokens))
            r
        }
        is AiResult.Failure -> r
    }
}

/** 2026-12-27 v9 AI 用量记录钩子（token 消耗面板用） */
fun interface AiUsageRecorder {
    suspend fun record(model: String, promptTokens: Int, completionTokens: Int, ok: Boolean, now: Long)
}

class AiClientImpl(
    private val settingsRepository: SettingsRepository,
    private val usageRecorder: AiUsageRecorder? = null,
    /**
     * 0.4.16：随包 models.dev 模态目录。配置里没有该模型的能力记录时（旧版单模型配置、
     * 手动新增但没做检测的模型）在请求前按目录补齐，否则视觉模型会被当成纯文本拒绝图片。
     */
    private val capabilityCatalog: () -> ModelCapabilityCatalog? = { null }
) : AiClient {

    private val json = Json { ignoreUnknownKeys = true }

    /** 对话页手动选择的模型；null 表示 auto（跟随设置与自动切换） */
    @Volatile
    private var modelOverride: String? = null

    /** 对话页手动选择模型所属的提供商（同名模型时优先） */
    @Volatile
    private var providerOverride: String? = null

    /** 0.2.9：不支持 tools 参数的 provider/model（首次 400 后记住，避免每次都多打一次请求） */
    private val nativeSearchUnsupported = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** 0.4.55：不支持 response_format=json_schema 的 provider/model（首次 400/422 后记住，退回 json_object） */
    private val jsonSchemaUnsupported = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** 0.4.71：连 json_object 也不支持的 provider/model（如部分推理模型/网关），退回不带 response_format 纯文本 JSON */
    private val jsonObjectUnsupported = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** 0.4.71：不接受 stream_options 的网关（422/400），退回不带 stream_options 的流式请求 */
    private val streamOptionsUnsupported = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    override fun setModelOverride(model: String?) {
        modelOverride = model?.trim()?.takeIf { it.isNotEmpty() }
        if (modelOverride == null) providerOverride = null
    }

    override fun setModelSelection(providerId: String?, model: String?) {
        providerOverride = providerId?.trim()?.takeIf { it.isNotEmpty() }
        modelOverride = model?.trim()?.takeIf { it.isNotEmpty() }
        if (modelOverride == null) providerOverride = null
    }

    override fun currentModelSelection(): AiModelSelection? =
        modelOverride?.let { AiModelSelection(providerOverride, it) }

    /**
     * 0.4.26：真跑一次图片探针，并把结果写回该提供商的能力表。
     * 已经探针过的模型直接返回现有判断，避免每次都花 30 秒；
     * 旧版单模型配置（providers 为空）不写回设置，只返回本次探针结果，避免破坏密钥读取。
     */
    override suspend fun probeImageCapability(selection: AiModelSelection): Boolean {
        val s = settingsRepository.currentSnapshot()
        if (!s.aiEnabled) return false
        val providers = ProviderPool.effective(
            providers = s.aiProviders,
            legacyBaseUrl = s.aiBaseUrl,
            legacyModels = ModelPool.candidates(s.aiModelName, s.aiModelPool)
        )
        val provider = providers.firstOrNull {
            (selection.providerId == null || it.id == selection.providerId) && it.models.contains(selection.model)
        } ?: providers.firstOrNull { it.models.contains(selection.model) } ?: return false
        val existing = provider.modelCapabilities[selection.model]
        if (existing != null && existing.source.startsWith("probe")) {
            return existing.inputs.contains(InputModality.IMAGE)
        }
        val key = if (s.aiProviders.isEmpty()) {
            settingsRepository.aiApiKey.first().orEmpty()
        } else {
            settingsRepository.providerApiKeys()[provider.id].orEmpty()
        }
        if (key.isBlank() || provider.baseUrl.isBlank()) return false
        val probed = ModelImageProbe.probeImage(provider.baseUrl, key, selection.model)
        if (probed.status == ImageProbeStatus.ERROR) return false
        val checkedAt = System.currentTimeMillis()
        val base = existing ?: ModelCapabilities.UNKNOWN
        val next = when (probed.status) {
            ImageProbeStatus.SUPPORTED ->
                base.copy(inputs = base.inputs + InputModality.IMAGE, source = "probe", checkedAt = checkedAt)
            ImageProbeStatus.UNSUPPORTED ->
                base.copy(inputs = base.inputs - InputModality.IMAGE, source = "probe", checkedAt = checkedAt)
            else ->
                base.copy(inputs = base.inputs - InputModality.IMAGE, source = "probe:timeout", checkedAt = checkedAt)
        }
        if (s.aiProviders.isNotEmpty()) {
            runCatching {
                settingsRepository.setProviders(
                    providers.map { p ->
                        if (p.id != provider.id) p
                        else p.copy(modelCapabilities = p.modelCapabilities + (selection.model to next))
                    }
                )
            }
        }
        return next.inputs.contains(InputModality.IMAGE)
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    override suspend fun isConfigured(): Boolean = loadConfigOutcome(required = setOf(InputModality.TEXT)) is LoadOutcome.Ok

    override suspend fun supportsInput(modality: InputModality): Boolean =
        loadConfigOutcome(required = setOf(InputModality.TEXT, modality)) is LoadOutcome.Ok

    override suspend fun supportsInput(modality: InputModality, selection: AiModelSelection?): Boolean =
        loadConfigOutcome(
            required = setOf(InputModality.TEXT, modality),
            selection = selection
        ) is LoadOutcome.Ok

    override suspend fun currentModelName(): String =
        (loadConfigOutcome(required = setOf(InputModality.TEXT)) as? LoadOutcome.Ok)?.config?.candidates?.firstOrNull()?.model.orEmpty()

    override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> {
        val outcome = loadConfigOutcome(preferStrong(request), requiredInputs(request), request.modelSelection)
        if (outcome !is LoadOutcome.Ok) return logFailure("complete", outcomFailure(outcome))
        val config = outcome.config
        val (raw, model) = withContext(Dispatchers.IO) { execute(request, config) }
        val result = logFailure("complete", raw)
        if (result is AiResult.Success) {
            runCatching {
                usageRecorder?.record(
                    model, result.data.promptTokens, result.data.completionTokens,
                    true, System.currentTimeMillis()
                )
            }
        }
        return result
    }

    override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> {
        return when (val r = complete(request.copy(jsonMode = true))) {
            is AiResult.Success -> logFailure("completeJsonObject", parseJsonObject(r.data.content))
            is AiResult.Failure -> r
        }
    }

    override suspend fun completeStream(
        request: ChatRequest,
        onEvent: suspend (AiStreamEvent) -> Unit
    ): AiResult<ChatResponse> {
        val outcome = loadConfigOutcome(preferStrong(request), requiredInputs(request), request.modelSelection)
        if (outcome !is LoadOutcome.Ok) return logFailure("completeStream", outcomFailure(outcome))
        val config = outcome.config
        val (raw, model) = withContext(Dispatchers.IO) { executeStream(request, config, onEvent) }
        val result = logFailure("completeStream", raw)
        if (result is AiResult.Success) {
            runCatching {
                usageRecorder?.record(
                    model, result.data.promptTokens, result.data.completionTokens,
                    true, System.currentTimeMillis()
                )
            }
        }
        return result
    }

    /** M11 联调诊断（E-050）：失败类型与响应片段入 logcat，绝不记录 Key */
    private fun <T> logFailure(tag: String, result: AiResult<T>): AiResult<T> {
        if (result is AiResult.Failure) {
            val detail = when (result) {
                is AiResult.Failure.Auth -> "auth http=${result.httpCode}"
                is AiResult.Failure.Quota -> "quota http=${result.httpCode}"
                is AiResult.Failure.Network -> "network ${result.cause.message}"
                is AiResult.Failure.Parse -> "parse raw=${result.raw.take(300)}"
                is AiResult.Failure.Disabled -> "disabled"
                is AiResult.Failure.Unsupported -> "unsupported ${result.detail}"
            }
            Log.w("AiClient", "$tag failed: $detail")
        }
        return result
    }

    /** 0.2.5：候选 = 各 provider × 其模型；每个候选自带 baseUrl 与 Key */
    private data class Config(val candidates: List<AiCandidate>)

    private sealed interface LoadOutcome {
        data class Ok(val config: Config) : LoadOutcome
        data object Disabled : LoadOutcome
        data class Unsupported(val detail: String) : LoadOutcome
    }

    private fun outcomFailure(outcome: LoadOutcome): AiResult.Failure = when (outcome) {
        is LoadOutcome.Unsupported -> AiResult.Failure.Unsupported(outcome.detail)
        else -> AiResult.Failure.Disabled
    }

    /** 当前请求自带的多模态输入需求（Text 永远需要）。 */
    private fun requiredInputs(request: ChatRequest): Set<InputModality> =
        request.messages.flatMap { it.content.requiredInputs() }.toSet().ifEmpty { setOf(InputModality.TEXT) }

    private suspend fun loadConfigOutcome(
        preferStrong: Boolean = false,
        required: Set<InputModality> = setOf(InputModality.TEXT),
        selection: AiModelSelection? = null
    ): LoadOutcome {
        val s = settingsRepository.currentSnapshot()
        if (!s.aiEnabled) return LoadOutcome.Disabled
        // 未配置 provider 时把旧版「Base URL + 主模型/备用模型」当作默认 provider，老用户无感升级
        val providers = withBundledCapabilities(
            ProviderPool.effective(
                providers = s.aiProviders,
                legacyBaseUrl = s.aiBaseUrl,
                legacyModels = ModelPool.candidates(s.aiModelName, s.aiModelPool)
            )
        )
        if (providers.isEmpty()) return LoadOutcome.Disabled
        val keys = if (s.aiProviders.isEmpty()) {
            val legacyKey = settingsRepository.aiApiKey.first() ?: return LoadOutcome.Disabled
            mapOf(ProviderPool.LEGACY_ID to legacyKey)
        } else {
            settingsRepository.providerApiKeys()
        }
        val picked = selection ?: modelOverride?.let { AiModelSelection(providerOverride, it) }
        // 只有请求显式固定的模型（AI 讲题继承）才强制单模型；普通会话仍保留原有自动路由/回退。
        val exact = selection != null
        val rawCandidates = ProviderPool.candidates(
            providers = providers,
            keys = keys,
            providerHint = picked?.providerId,
            modelOverride = picked?.model,
            // 讲题显式继承的模型只走该模型：不按梯度换强模型，也不跨模型自动切换。
            auto = if (exact) false else s.aiAutoModel,
            preferStrong = preferStrong && !exact
        )
        if (rawCandidates.isEmpty()) return LoadOutcome.Disabled
        val capable = rawCandidates.filter { fitsRequired(it, required) }
        if (capable.isNotEmpty()) return LoadOutcome.Ok(Config(capable))
        // 普通聊天手选了不支持该模态的模型时才自动借用其它多模态模型；讲题继承的模型不偷换。
        if (!exact && required.any { it != InputModality.TEXT }) {
            val alt = ProviderPool.candidates(
                providers = providers, keys = keys, providerHint = null, modelOverride = null,
                auto = true, preferStrong = preferStrong
            ).filter { fitsRequired(it, required) }
            if (alt.isNotEmpty()) return LoadOutcome.Ok(Config(alt))
        }
        val labels = required.filter { it != InputModality.TEXT }.joinToString("、") { it.label }.ifBlank { "文本" }
        return LoadOutcome.Unsupported("当前配置的模型不支持「$labels」输入，或输出不是文本；已回退。")
    }

    /** 能力未知按纯文本处理：只有明确声明支持某种模态，才会把该模态发给模型。 */
    private fun fitsRequired(candidate: AiCandidate, required: Set<InputModality>): Boolean =
        required.all { candidate.capabilities.supports(it) } && candidate.capabilities.supportsTextOutput

    /** 0.4.16：随包目录补齐只在内存里做，不回写设置（旧版单模型配置没有 provider 数组，回写会破坏密钥读取）。 */
    private val bundledCapabilityCache =
        java.util.concurrent.ConcurrentHashMap<String, ModelCapabilities>()

    private fun withBundledCapabilities(providers: List<AiProvider>): List<AiProvider> {
        val catalog = runCatching { capabilityCatalog() }.getOrNull() ?: return providers
        return providers.map { provider ->
            val missing = provider.models.filter { model ->
                val cap = provider.modelCapabilities[model]
                cap == null || cap.source == ModelCapabilities.SOURCE_UNKNOWN
            }
            if (missing.isEmpty()) return@map provider
            val found = LinkedHashMap<String, ModelCapabilities>()
            missing.forEach { model ->
                val cacheKey = provider.id + "|" + provider.baseUrl + "|" + model
                val cached = bundledCapabilityCache[cacheKey]
                    ?: runCatching { catalog.lookup(provider.id, provider.baseUrl, listOf(model)) }
                        .getOrNull()?.get(model)
                        ?.also { bundledCapabilityCache[cacheKey] = it }
                if (cached != null) found[model] = cached
            }
            if (found.isEmpty()) provider else provider.copy(modelCapabilities = provider.modelCapabilities + found)
        }
    }

    /**
     * 2026-12-27 0.2.7 模型梯度路由：
     * REASONING 强制优先强模型；FAST 保持原顺序（便宜模型在前）；
     * AUTO 时按请求特征判断——JSON 结构化输出或上下文超过 [AUTO_STRONG_CHARS] 字视为复杂任务。
     */
    private fun preferStrong(request: ChatRequest): Boolean = when (request.profile) {
        AiTaskProfile.REASONING -> true
        AiTaskProfile.FAST -> false
        AiTaskProfile.AUTO -> request.jsonMode ||
            request.messages.sumOf { textLength(it.content) } >= AUTO_STRONG_CHARS
    }

    private fun textLength(content: ChatContent): Int = when (content) {
        is ChatContent.Text -> content.text.length
        is ChatContent.WithImage -> content.text.length
        is ChatContent.WithAudio -> content.text.length
        is ChatContent.WithVideo -> content.text.length
    }

    /**
     * 2026-12-27 0.2.5 跨模型/跨提供商自动切换：按候选顺序尝试，
     * 额度/网关类失败（429/402/5xx）自动换下一个；全部失败才返回最后一次失败。
     * @return (结果, 实际使用的模型)
     */
    private fun execute(request: ChatRequest, config: Config): Pair<AiResult<ChatResponse>, String> {
        var last: AiResult<ChatResponse> = AiResult.Failure.Disabled
        var used = config.candidates.first().model
        for ((index, candidate) in config.candidates.withIndex()) {
            used = candidate.model
            val r = executeOnce(request, candidate)
            if (r is AiResult.Success) return r to candidate.model
            last = r
            val next = config.candidates.getOrNull(index + 1)
            if (next == null || !ModelPool.isModelSwitchable(r as AiResult.Failure)) break
            Log.w(
                "AiClient",
                "provider=${candidate.providerId} model=${candidate.model} 失败（${(r as AiResult.Failure).describe()}），" +
                    "自动切换到 ${next.providerId}/${next.model}"
            )
        }
        return last to used
    }

    /**
     * 0.4.71：请求体兼容降级链（非流式）——
     * 原生联网 tools → 去 tools；json_schema → json_object → 完全不传 response_format。
     * 400 与 422 都视为「该字段不被支持」逐级降级并记住，避免 DeepSeek 等厂商/网关首请求直接失败。
     * 推理模型（deepseek-reasoner / R1 / o 系列）从一开始就不带 response_format 与 tools。
     */
    private fun executeOnce(request: ChatRequest, candidate: AiCandidate): AiResult<ChatResponse> {
        val nativeKey = "${candidate.providerId}/${candidate.model}"
        val reasoning = AiVendorCompat.isReasoningModel(candidate.model)
        var useNative = candidate.nativeSearch && !reasoning && !nativeSearchUnsupported.contains(nativeKey)
        var useSchema = request.jsonMode && request.jsonSchema != null && !reasoning && !jsonSchemaUnsupported.contains(nativeKey)
        var useJsonObj = request.jsonMode && !useSchema && !reasoning && !jsonObjectUnsupported.contains(nativeKey)
        while (true) {
            val effective = request.copy(
                jsonMode = useSchema || useJsonObj,
                jsonSchema = if (useSchema) request.jsonSchema else null
            )
            val (code, result) = postChat(effective, candidate, useNative)
            if (!AiVendorCompat.isParamReject(code)) return result
            when {
                useNative -> {
                    useNative = false
                    nativeSearchUnsupported += nativeKey
                    Log.w("AiClient", "原生联网不被支持（$nativeKey，HTTP $code），改为纯文本协议")
                }
                useSchema -> {
                    useSchema = false
                    useJsonObj = true
                    jsonSchemaUnsupported += nativeKey
                    Log.w("AiClient", "JSON Schema 结构化输出不被支持（$nativeKey，HTTP $code），降级为 json_object")
                }
                useJsonObj -> {
                    useJsonObj = false
                    jsonObjectUnsupported += nativeKey
                    Log.w("AiClient", "json_object 不被支持（$nativeKey，HTTP $code），降级为普通 JSON 文本")
                }
                else -> return result
            }
        }
    }

    private fun postChat(
        request: ChatRequest,
        candidate: AiCandidate,
        nativeSearch: Boolean
    ): Pair<Int, AiResult<ChatResponse>> {
        val body = buildRequestJson(
            request, candidate.model, stream = false, nativeSearch = nativeSearch,
            dropTemperature = AiVendorCompat.isReasoningModel(candidate.model)
        ).toString()
        val httpRequest = Request.Builder()
            .url(AiVendorCompat.chatCompletionsUrl(candidate.baseUrl))
            .header("Authorization", "Bearer ${candidate.apiKey}")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return try {
            client.newCall(httpRequest).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                resp.code to when {
                    resp.code == 401 || resp.code == 403 -> {
                        Log.w("AiClient", "http ${resp.code} body=${text.take(200)}")
                        AiResult.Failure.Auth(resp.code)
                    }
                    resp.code == 402 || resp.code == 429 -> {
                        // 诊断用：把网关返回的原因带进日志（不含 Key），区分「额度用尽」与「频率/上游饱和」
                        Log.w("AiClient", "http ${resp.code} body=${text.take(300)}")
                        AiResult.Failure.Quota(resp.code)
                    }
                    !resp.isSuccessful -> {
                        Log.w("AiClient", "http ${resp.code} body=${text.take(300)}")
                        AiResult.Failure.Network(IOException("HTTP ${resp.code}"))
                    }
                    else -> parseChatResponse(text)
                }
            }
        } catch (e: IOException) {
            -1 to AiResult.Failure.Network(e)
        }
    }

    /**
     * 流式 /chat/completions：先按 HTTP 状态映射错误，再读 SSE（text/event-stream）。
     * 若服务端忽略 stream=true 返回普通 JSON，也兼容回退到一次性解析。
     * 2026-12-27 v10.3：只有「尚未输出任何内容」时才换模型，避免半截回复被打断。
     */
    private suspend fun executeStream(
        request: ChatRequest,
        config: Config,
        onEvent: suspend (AiStreamEvent) -> Unit
    ): Pair<AiResult<ChatResponse>, String> {
        var started = false
        val guarded: suspend (AiStreamEvent) -> Unit = { event ->
            if (event !is AiStreamEvent.Done) started = true
            onEvent(event)
        }
        var last: AiResult<ChatResponse> = AiResult.Failure.Disabled
        var used = config.candidates.first().model
        for ((index, candidate) in config.candidates.withIndex()) {
            used = candidate.model
            val r = executeStreamOnce(request, candidate, guarded)
            if (r is AiResult.Success) return r to candidate.model
            last = r
            val next = config.candidates.getOrNull(index + 1)
            if (next == null || started || !ModelPool.isModelSwitchable(r as AiResult.Failure)) break
            Log.w(
                "AiClient",
                "stream provider=${candidate.providerId} model=${candidate.model} 失败" +
                    "（${(r as AiResult.Failure).describe()}），自动切换到 ${next.providerId}/${next.model}"
            )
        }
        return last to used
    }

    private suspend fun executeStreamOnce(
        request: ChatRequest,
        candidate: AiCandidate,
        onEvent: suspend (AiStreamEvent) -> Unit
    ): AiResult<ChatResponse> {
        val nativeKey = "${candidate.providerId}/${candidate.model}"
        val reasoning = AiVendorCompat.isReasoningModel(candidate.model)
        val useNative = candidate.nativeSearch && !reasoning && !nativeSearchUnsupported.contains(nativeKey)
        val schemaActive = request.jsonMode && request.jsonSchema != null && !reasoning && !jsonSchemaUnsupported.contains(nativeKey)
        val jsonObjActive = request.jsonMode && !schemaActive && !reasoning && !jsonObjectUnsupported.contains(nativeKey)
        val useStreamOptions = !streamOptionsUnsupported.contains(nativeKey)
        val effective = request.copy(
            jsonMode = schemaActive || jsonObjActive,
            jsonSchema = if (schemaActive) request.jsonSchema else null
        )
        val body = buildRequestJson(
            effective, candidate.model, stream = true, nativeSearch = useNative,
            dropTemperature = reasoning, includeStreamOptions = useStreamOptions
        ).toString()
        val httpRequest = Request.Builder()
            .url(AiVendorCompat.chatCompletionsUrl(candidate.baseUrl))
            .header("Authorization", "Bearer ${candidate.apiKey}")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val call = client.newCall(httpRequest)
        // 协程取消（离开页面 / VM 销毁）时立即断开 SSE 连接
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        val result = try {
            call.execute().use { resp ->
                when {
                    resp.code == 401 || resp.code == 403 -> {
                        Log.w("AiClient", "stream http ${resp.code} body=${resp.body?.string().orEmpty().take(200)}")
                        AiResult.Failure.Auth(resp.code)
                    }
                    resp.code == 402 || resp.code == 429 -> {
                        Log.w("AiClient", "stream http ${resp.code} body=${resp.body?.string().orEmpty().take(300)}")
                        AiResult.Failure.Quota(resp.code)
                    }
                    !resp.isSuccessful -> {
                        Log.w("AiClient", "stream http ${resp.code} body=${resp.body?.string().orEmpty().take(300)}")
                        AiResult.Failure.Network(IOException("HTTP ${resp.code}"))
                    }
                    else -> {
                        val contentType = resp.header("Content-Type").orEmpty()
                        if (contentType.contains("text/event-stream", ignoreCase = true)) {
                            val streamBody = resp.body
                            if (streamBody == null) AiResult.Failure.Parse("empty stream body")
                            else readSseStream(streamBody, onEvent)
                        } else {
                            val text = resp.body?.string() ?: ""
                            when (val parsed = parseChatResponse(text)) {
                                is AiResult.Success -> {
                                    val data = parsed.data
                                    if (data.reasoning.isNotEmpty()) onEvent(AiStreamEvent.Reasoning(data.reasoning))
                                    if (data.content.isNotEmpty()) onEvent(AiStreamEvent.Content(data.content))
                                    onEvent(AiStreamEvent.Done(data.promptTokens, data.completionTokens))
                                    parsed
                                }
                                is AiResult.Failure -> parsed
                            }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            // 被取消时不要伪装成网络失败
            currentCoroutineContext().ensureActive()
            AiResult.Failure.Network(e)
        } finally {
            cancelHandle?.dispose()
        }
        // 0.4.71：流式同样逐级降级——tools → json_schema → json_object → 无 response_format → 去 stream_options；
        // 400 与 422（FastAPI/Rust 校验风格，如 unknown variant `web_search`）都算参数被拒，并记住避免重复失败
        if (result is AiResult.Failure.Network) {
            val code = when (result.cause.message) {
                "HTTP 400" -> 400
                "HTTP 422" -> 422
                else -> -1
            }
            if (AiVendorCompat.isParamReject(code)) {
                when {
                    useNative -> {
                        nativeSearchUnsupported += nativeKey
                        Log.w("AiClient", "stream 原生联网不被支持（$nativeKey，HTTP $code），改为纯文本协议")
                        return executeStreamOnce(effective, candidate, onEvent)
                    }
                    schemaActive -> {
                        jsonSchemaUnsupported += nativeKey
                        Log.w("AiClient", "stream JSON Schema 不被支持（$nativeKey，HTTP $code），降级为 json_object")
                        return executeStreamOnce(effective.copy(jsonSchema = null), candidate, onEvent)
                    }
                    jsonObjActive -> {
                        jsonObjectUnsupported += nativeKey
                        Log.w("AiClient", "stream json_object 不被支持（$nativeKey，HTTP $code），降级为普通 JSON 文本")
                        return executeStreamOnce(effective.copy(jsonMode = false, jsonSchema = null), candidate, onEvent)
                    }
                    useStreamOptions -> {
                        streamOptionsUnsupported += nativeKey
                        Log.w("AiClient", "stream stream_options 不被支持（$nativeKey，HTTP $code），去掉后重试")
                        return executeStreamOnce(effective, candidate, onEvent)
                    }
                }
            }
        }
        return result
    }

    /** 逐行读 SSE：data: JSON / data: [DONE]；兼容 reasoning_content 与部分网关的 reasoning 字段 */
    private suspend fun readSseStream(
        body: ResponseBody,
        onEvent: suspend (AiStreamEvent) -> Unit
    ): AiResult<ChatResponse> {
        val content = StringBuilder()
        val reasoning = StringBuilder()
        var promptTokens = 0
        var completionTokens = 0
        var reasoningTokens = 0
        var finishReason = ""
        var sawData = false
        var parsedAny = false
        val source = body.source()
        while (true) {
            val line = source.readUtf8Line() ?: break
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith(":")) continue
            if (!trimmed.startsWith("data:")) continue
            val payload = trimmed.removePrefix("data:").trim()
            if (payload == "[DONE]") break
            sawData = true
            val root = try {
                json.parseToJsonElement(payload).jsonObject
            } catch (e: IllegalArgumentException) {
                continue
            }
            root["error"]?.let { err ->
                return AiResult.Failure.Network(IOException(err.toString().take(200)))
            }
            (root["usage"] as? JsonObject)?.let { usage ->
                (usage["prompt_tokens"] as? JsonPrimitive)?.intOrNull?.let { promptTokens = it }
                (usage["completion_tokens"] as? JsonPrimitive)?.intOrNull?.let { completionTokens = it }
                (usage["completion_tokens_details"] as? JsonObject)?.let { details ->
                    (details["reasoning_tokens"] as? JsonPrimitive)?.intOrNull?.let { reasoningTokens = it }
                }
            }
            val choice = (root["choices"] as? JsonArray)?.firstOrNull()?.let { it as? JsonObject }
            if (choice != null) {
                (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull
                    ?.takeIf { it.isNotBlank() }?.let { finishReason = it }
                val delta = choice["delta"]?.let { it as? JsonObject }
                if (delta != null) {
                    val reasoningDelta = delta.stringOrEmpty("reasoning_content")
                        .ifEmpty { delta.stringOrEmpty("reasoning") }
                    if (reasoningDelta.isNotEmpty()) {
                        reasoning.append(reasoningDelta)
                        parsedAny = true
                        onEvent(AiStreamEvent.Reasoning(reasoningDelta))
                    }
                    val contentDelta = delta.stringOrEmpty("content")
                    if (contentDelta.isNotEmpty()) {
                        content.append(contentDelta)
                        parsedAny = true
                        onEvent(AiStreamEvent.Content(contentDelta))
                    }
                }
            }
        }
        if (!parsedAny) {
            return AiResult.Failure.Parse(if (sawData) "[empty stream]" else "[unrecognized stream]")
        }
        onEvent(AiStreamEvent.Done(promptTokens, completionTokens))
        return AiResult.Success(
            ChatResponse(
                content = content.toString(),
                promptTokens = promptTokens,
                completionTokens = completionTokens,
                reasoning = reasoning.toString(),
                reasoningTokens = reasoningTokens,
                finishReason = finishReason
            )
        )
    }

    private fun JsonObject.stringOrEmpty(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun buildRequestJson(
        request: ChatRequest,
        model: String,
        stream: Boolean = false,
        nativeSearch: Boolean = false,
        /** 0.4.71：推理模型（DeepSeek reasoner / o 系列等）不支持 temperature，直接不传 */
        dropTemperature: Boolean = false,
        /** 0.4.71：网关不接受 stream_options 时去掉，避免 400/422 */
        includeStreamOptions: Boolean = true
    ): kotlinx.serialization.json.JsonObject =
        buildJsonObject {
            put("model", model)
            if (!dropTemperature) put("temperature", request.temperature)
            put("max_tokens", request.maxTokens)
            put("messages", buildJsonArray {
                request.messages.forEach { add(buildMessageJson(it)) }
            })
            if (request.jsonMode) {
                val schema = request.jsonSchema
                if (schema != null) {
                    put("response_format", buildJsonObject {
                        put("type", "json_schema")
                        put("json_schema", buildJsonObject {
                            put("name", request.jsonSchemaName)
                            put("strict", false)
                            put("schema", schema)
                        })
                    })
                } else {
                    put("response_format", buildJsonObject { put("type", "json_object") })
                }
            }
            // 0.2.9 官方原生联网：OpenAI 兼容的搜索工具声明
            if (nativeSearch) {
                put("tools", buildJsonArray {
                    add(buildJsonObject { put("type", "web_search") })
                })
            }
            if (stream) {
                put("stream", true)
                if (includeStreamOptions) {
                    put("stream_options", buildJsonObject { put("include_usage", true) })
                }
            }
        }

    private fun buildMessageJson(m: ChatMessage): kotlinx.serialization.json.JsonObject = buildJsonObject {
        put("role", m.role.name.lowercase())
        when (val c = m.content) {
            is ChatContent.Text -> put("content", c.text)
            is ChatContent.WithImage -> put("content", buildJsonArray {
                add(buildJsonObject { put("type", "text"); put("text", c.text) })
                add(buildJsonObject {
                    put("type", "image_url")
                    put("image_url", buildJsonObject {
                        put("url", "data:image/jpeg;base64,${c.imageBase64Jpeg}")
                    })
                })
            })
            is ChatContent.WithAudio -> put("content", buildJsonArray {
                add(buildJsonObject { put("type", "text"); put("text", c.text) })
                add(buildJsonObject {
                    put("type", "input_audio")
                    put("input_audio", buildJsonObject {
                        put("data", c.audioBase64)
                        put("format", c.format)
                    })
                })
            })
            is ChatContent.WithVideo -> put("content", buildJsonArray {
                add(buildJsonObject { put("type", "text"); put("text", c.text) })
                add(buildJsonObject {
                    put("type", "video_url")
                    put("video_url", buildJsonObject {
                        put("url", "data:${c.mimeType};base64,${c.videoBase64}")
                    })
                })
            })
        }
    }

    private fun parseChatResponse(text: String): AiResult<ChatResponse> = try {
        val root = json.parseToJsonElement(text).jsonObject
        val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
        val message = choice?.get("message")?.jsonObject
        val content = message?.get("content")?.jsonPrimitive?.content
            ?: return AiResult.Failure.Parse(text.take(500))
        val usage = root["usage"]?.jsonObject
        val reasoning = (message["reasoning_content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            .ifEmpty { (message["reasoning"] as? JsonPrimitive)?.contentOrNull.orEmpty() }
        val completionTokens = usage?.get("completion_tokens")?.jsonPrimitive?.intOrNull ?: 0
        val reasoningTokens = (usage?.get("completion_tokens_details") as? JsonObject)
            ?.get("reasoning_tokens")?.jsonPrimitive?.intOrNull ?: 0
        val finishReason = (choice?.get("finish_reason") as? JsonPrimitive)?.contentOrNull.orEmpty()
        AiResult.Success(
            ChatResponse(
                content = content,
                promptTokens = usage?.get("prompt_tokens")?.jsonPrimitive?.intOrNull ?: 0,
                completionTokens = completionTokens,
                reasoning = reasoning,
                reasoningTokens = reasoningTokens,
                finishReason = finishReason
            )
        )
    } catch (e: IllegalArgumentException) {
        AiResult.Failure.Parse(text.take(500))
    }

    /**
     * 2026-12-27 解析容错；0.4.47 起统一走 [JsonResilience]：
     * 抽取（去围栏/取配对括号）→ 轻量修复（尾逗号/单引号/换行/Python 字面量/截断）→ 解析。
     */
    private fun parseJsonObject(content: String): AiResult<JsonObject> =
        when (val r = JsonResilience.parseObject(content)) {
            is JsonResilience.Result.Ok -> AiResult.Success(r.obj)
            is JsonResilience.Result.Failed -> AiResult.Failure.Parse(content.take(500))
        }

    private companion object {
        /** AUTO 档位：上下文超过该字数视为复杂任务，优先强模型 */
        const val AUTO_STRONG_CHARS = 1200
    }
}
