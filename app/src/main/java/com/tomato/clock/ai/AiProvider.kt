package com.tomato.clock.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 2026-12-27 0.2.5 模型提供商（Provider）：一个提供商 = 自己的 API 地址 + Key + 模型列表。
 * API Key 不进快照（与既有约定一致），由 SettingsRepository 单独加密存取。
 */
data class AiProvider(
    val id: String,
    val name: String,
    val protocol: String = "openai",
    val baseUrl: String = "",
    val models: List<String> = emptyList(),
    val enabled: Boolean = true,
    /** 2026-12-27 0.2.9：该提供商是否支持官方原生联网（请求体带 tools:[{type:"web_search"}]） */
    val nativeSearch: Boolean = false,
    /** 0.4.8：每个模型最近一次检测到的输入/输出模态（缺省 = 未检测，按纯文本处理） */
    val modelCapabilities: Map<String, ModelCapabilities> = emptyMap()
)

/** 一次实际请求的候选（provider + 模型 + Key） */
data class AiCandidate(
    val providerId: String,
    val providerName: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val nativeSearch: Boolean = false,
    val capabilities: ModelCapabilities = ModelCapabilities.UNKNOWN
)

/** 对话模型选择弹窗的分组 */
data class AiModelGroup(
    val providerId: String,
    val providerName: String,
    val models: List<String>
)

/**
 * 提供商清单与候选顺序（纯函数，可单测）：
 * - 默认按添加顺序尝试（provider 顺序 → 该 provider 内模型顺序）；
 * - 对话里手动指定的模型排到最前；
 * - auto 关闭时只尝试第一个候选。
 */
object ProviderPool {

    const val MAX_PROVIDERS = 12
    const val MAX_MODELS_PER_PROVIDER = 60

    /** 一次请求最多尝试的候选数，避免 12 个 provider × 60 个模型全打一遍 */
    const val MAX_ATTEMPTS = 12

    /** 兼容旧单配置时使用的 provider id */
    const val LEGACY_ID = "default"

    private val ID_REGEX = Regex("^[a-z][a-z0-9_-]{0,31}$")
    private val json = Json { ignoreUnknownKeys = true }

    /** Provider ID：小写字母开头，仅小写字母/数字/下划线/中划线，2-32 位 */
    fun isValidId(id: String): Boolean = ID_REGEX.matches(id)

    /**
     * 2026-12-27 0.2.7 强模型识别（模型梯度路由用）：名字里带 pro / reasoner / r1 / max /
     * large / 72b / 671b 等视为复杂任务优先档；flash / mini / lite / small / turbo 视为便宜档。
     */
    fun isStrongModel(model: String): Boolean {
        val m = model.lowercase()
        val strong = listOf("pro", "reasoner", "r1", "max", "large", "opus", "sonnet", "72b", "671b", "ultra")
        val cheap = listOf("flash", "mini", "lite", "small", "turbo", "nano")
        if (cheap.any { m.contains(it) }) return false
        return strong.any { m.contains(it) }
    }

    fun sanitizeModels(models: List<String>): List<String> =
        models.map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= 120 }
            .distinct()
            .take(MAX_MODELS_PER_PROVIDER)

    /** 清洗单个提供商：去空行、去重、限长；id 不合法返回 null */
    fun sanitize(provider: AiProvider): AiProvider? {
        val id = provider.id.trim()
        if (!isValidId(id)) return null
        val cleanedModels = sanitizeModels(provider.models)
        return provider.copy(
            id = id,
            name = provider.name.trim().ifBlank { id },
            protocol = provider.protocol.ifBlank { "openai" },
            baseUrl = provider.baseUrl.trim().trimEnd('/'),
            models = cleanedModels,
            modelCapabilities = provider.modelCapabilities.filterKeys { it in cleanedModels }
        )
    }

    fun sanitizeAll(providers: List<AiProvider>): List<AiProvider> =
        providers.mapNotNull { sanitize(it) }
            .distinctBy { it.id }
            .take(MAX_PROVIDERS)

    // —— 持久化：JSON 数组（不含 Key） ——

    fun encode(providers: List<AiProvider>): String = buildJsonArray {
        sanitizeAll(providers).forEach { provider ->
            addJsonObject {
                put("id", provider.id)
                put("name", provider.name)
                put("protocol", provider.protocol)
                put("baseUrl", provider.baseUrl)
                put("enabled", provider.enabled)
                put("nativeSearch", provider.nativeSearch)
                putJsonArray("models") { provider.models.forEach { add(it) } }
                if (provider.modelCapabilities.isNotEmpty()) {
                    put("modelCapabilities", buildJsonObject {
                        provider.modelCapabilities.forEach { (model, cap) ->
                            put(model, buildJsonObject {
                                putJsonArray("inputs") { cap.inputs.forEach { add(it.name.lowercase()) } }
                                putJsonArray("outputs") { cap.outputs.forEach { add(it.name.lowercase()) } }
                                put("source", cap.source)
                                put("checkedAt", cap.checkedAt)
                            })
                        }
                    })
                }
            }
        }
    }.toString()

    fun decode(raw: String): List<AiProvider> {
        if (raw.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(raw) }.getOrNull() as? JsonArray ?: return emptyList()
        return root.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.string("id")
            if (id.isEmpty()) return@mapNotNull null
            AiProvider(
                id = id,
                name = obj.string("name").ifBlank { id },
                protocol = obj.string("protocol").ifBlank { "openai" },
                baseUrl = obj.string("baseUrl"),
                models = (obj["models"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?: emptyList(),
                enabled = (obj["enabled"] as? JsonPrimitive)?.contentOrNull?.toBoolean() ?: true,
                nativeSearch = (obj["nativeSearch"] as? JsonPrimitive)?.contentOrNull?.toBoolean() ?: false,
                modelCapabilities = decodeModelCapabilities(obj["modelCapabilities"] as? JsonObject)
            )
        }.let { sanitizeAll(it) }
    }

    /** Key 映射（id → 密文）JSON 编解码 */
    fun encodeKeys(keys: Map<String, String>): String = buildJsonObject {
        keys.filterValues { it.isNotBlank() }.forEach { (id, cipher) -> put(id, cipher) }
    }.toString()

    fun decodeKeys(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyMap()
        return obj.mapNotNull { (id, value) ->
            val cipher = (value as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (cipher.isBlank()) null else id to cipher
        }.toMap()
    }

    /**
     * 实际生效的提供商：配置了 provider 列表就用列表；
     * 否则把旧版「Base URL + 主模型/备用模型」当作一个默认 provider（老用户无感升级）。
     */
    fun effective(
        providers: List<AiProvider>,
        legacyBaseUrl: String,
        legacyModels: List<String>
    ): List<AiProvider> {
        val cleaned = sanitizeAll(providers)
        if (cleaned.isNotEmpty()) return cleaned
        val models = sanitizeModels(legacyModels)
        if (legacyBaseUrl.isBlank() || models.isEmpty()) return emptyList()
        return listOf(
            AiProvider(
                id = LEGACY_ID,
                name = "默认提供商",
                baseUrl = legacyBaseUrl.trim().trimEnd('/'),
                models = models
            )
        )
    }

    /** 对话输入舱的分组展示（只含可用的：启用 + 有地址 + 有模型） */
    fun groups(providers: List<AiProvider>): List<AiModelGroup> =
        sanitizeAll(providers)
            .filter { it.enabled && it.baseUrl.isNotBlank() && it.models.isNotEmpty() }
            .map { AiModelGroup(it.id, it.name, it.models) }

    /**
     * 候选顺序：
     * - [modelOverride] 非空时，同名模型排最前（[providerHint] 对应的 provider 再优先）；
     * - [auto] = false 时只返回一个候选；
     * - 单次最多 [MAX_ATTEMPTS] 个候选。
     */
    fun candidates(
        providers: List<AiProvider>,
        keys: Map<String, String>,
        providerHint: String?,
        modelOverride: String?,
        auto: Boolean,
        preferStrong: Boolean = false
    ): List<AiCandidate> {
        val all = ArrayList<AiCandidate>()
        sanitizeAll(providers).forEach { provider ->
            if (!provider.enabled || provider.baseUrl.isBlank()) return@forEach
            val key = keys[provider.id].orEmpty()
            if (key.isBlank() || provider.models.isEmpty()) return@forEach
            provider.models.forEach { model ->
                all += AiCandidate(
                    provider.id, provider.name, provider.baseUrl, key, model, provider.nativeSearch,
                    provider.modelCapabilities[model] ?: ModelCapabilities.UNKNOWN
                )
            }
        }
        if (all.isEmpty()) return emptyList()
        val picked = modelOverride?.trim().orEmpty()
        val ordered = if (picked.isEmpty()) all else {
            val hint = providerHint?.trim().orEmpty()
            val matching = all.filter { it.model == picked }
                .sortedBy { if (it.providerId == hint) 0 else 1 }
            if (matching.isEmpty()) {
                val hintCandidate = all.firstOrNull { it.providerId == hint } ?: all.first()
                listOf(hintCandidate.copy(model = picked)) + all
            } else {
                matching + all.filterNot { it.model == picked }
            }
        }
        return (if (auto) {
            // 0.2.7 梯度路由：复杂任务优先强模型（保持原有相对顺序，auto 关闭时尊重用户手选）
            if (preferStrong) {
                ordered.filter { isStrongModel(it.model) } + ordered.filterNot { isStrongModel(it.model) }
            } else ordered
        } else ordered.take(1)).take(MAX_ATTEMPTS)
    }

    private fun decodeModelCapabilities(obj: JsonObject?): Map<String, ModelCapabilities> {
        if (obj == null) return emptyMap()
        return obj.mapNotNull { (model, el) ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val ins = (o["inputs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(InputModality::fromRaw) }?.toSet().orEmpty()
            val outs = (o["outputs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(OutputModality::fromRaw) }?.toSet().orEmpty()
            if (ins.isEmpty()) return@mapNotNull null
            model to ModelCapabilities(
                inputs = ins,
                outputs = outs.ifEmpty { setOf(OutputModality.TEXT) },
                source = (o["source"] as? JsonPrimitive)?.contentOrNull ?: ModelCapabilities.SOURCE_MANUAL,
                checkedAt = (o["checkedAt"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
            )
        }.toMap()
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
}
