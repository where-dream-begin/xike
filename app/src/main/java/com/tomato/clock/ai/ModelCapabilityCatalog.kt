package com.tomato.clock.ai

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URI

/**
 * 0.4.8：离线模型模态目录（来自 models.dev 的公开数据，压缩后随 APK 打包）。
 * 只在用户配置里没有 provider 原生 /models 模态字段时兜底；能力未知的模型按纯文本处理。
 */
class ModelCapabilityCatalog internal constructor(
    private val providers: Map<String, ProviderEntry>,
    private val globalModels: Map<String, List<ModelCapabilities>>,
    private val globalSuffix: Map<String, List<ModelCapabilities>>
) {
    data class ProviderEntry(val id: String, val name: String, val api: String, val models: Map<String, ModelCapabilities>)

    private val json = Json { ignoreUnknownKeys = true }

    fun lookup(providerId: String, baseUrl: String, modelIds: List<String>, now: Long = System.currentTimeMillis()): Map<String, ModelCapabilities> {
        val provider = findProvider(providerId, baseUrl)
        val out = LinkedHashMap<String, ModelCapabilities>()
        modelIds.forEach { raw ->
            val id = raw.trim()
            if (id.isEmpty()) return@forEach
            val low = id.lowercase()
            val fromProvider = provider?.let { p ->
                p.models[low] ?: p.models.entries.firstOrNull { (k, _) -> k.endsWith("/$low") }?.value
            }
            val hit = fromProvider ?: consensus(globalModels[low]) ?: consensus(globalSuffix[id.substringAfterLast('/').lowercase()])
            if (hit != null) out[id] = hit.copy(source = ModelCapabilities.SOURCE_MODELS_DEV, checkedAt = now)
        }
        return out
    }

    /** 0.4.8：启动时给「已知但还没检测」的模型补上离线 models.dev 目录的模态，用户无需先打开模型设置。 */
    fun fillMissing(providers: List<AiProvider>, now: Long = System.currentTimeMillis()): List<AiProvider> {
        var changedAny = false
        val updated = providers.map { p ->
            val missing = p.models.filter { model ->
                val cap = p.modelCapabilities[model]
                cap == null || cap.source == ModelCapabilities.SOURCE_UNKNOWN
            }
            if (missing.isEmpty()) return@map p
            val found = lookup(p.id, p.baseUrl, missing, now)
            if (found.isEmpty()) return@map p
            changedAny = true
            p.copy(modelCapabilities = p.modelCapabilities + found)
        }
        return if (changedAny) updated else providers
    }

    private fun findProvider(providerId: String, baseUrl: String): ProviderEntry? {
        val id = providerId.trim().lowercase()
        providers[id]?.let { return it }
        val host = runCatching { URI(baseUrl).host?.lowercase() }.getOrNull() ?: return null
        return providers.values.firstOrNull { p -> runCatching { URI(p.api).host?.lowercase() }.getOrNull() == host }
    }

    /** 多个 provider 的同名模型能力不一致时：取最常见的一档，出现并列就取交集（保守）。 */
    private fun consensus(list: List<ModelCapabilities>?): ModelCapabilities? {
        if (list.isNullOrEmpty()) return null
        val grouped = list.groupBy { it.inputs to it.outputs }.values
        val max = grouped.maxOf { it.size }
        val best = grouped.filter { it.size == max }
        if (best.size == 1) return best.first().first()
        return best.map { it.first() }.reduce { a, b -> a.intersect(b) }
    }

    companion object {
        private const val ASSET = "model_modalities.json"
        private val cache = java.util.concurrent.atomic.AtomicReference<ModelCapabilityCatalog?>(null)
        private val parserJson = Json { ignoreUnknownKeys = true }

        /** 只应通过 App 资源调用；测试可直接传 JSON 文本。 */
        fun forApp(context: Context): ModelCapabilityCatalog {
            cache.get()?.let { return it }
            synchronized(this) {
                cache.get()?.let { return it }
                val text = context.applicationContext.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val built = parse(text)
                cache.set(built)
                return built
            }
        }

        fun parse(text: String): ModelCapabilityCatalog {
            val root = parserJson.parseToJsonElement(text).jsonObject
            val providers = HashMap<String, ProviderEntry>()
            val exact = HashMap<String, ArrayList<ModelCapabilities>>()
            val suffix = HashMap<String, ArrayList<ModelCapabilities>>()
            root.forEach { (pid, el) ->
                val obj = el as? JsonObject ?: return@forEach
                val modelsObj = obj["models"] as? JsonObject ?: return@forEach
                val models = HashMap<String, ModelCapabilities>()
                modelsObj.forEach { (mid, mv) ->
                    val m = mv as? JsonObject ?: return@forEach
                    val caps = capsFrom(m["input"], m["output"]) ?: return@forEach
                    val low = mid.lowercase()
                    models[low] = caps
                    exact.getOrPut(low) { ArrayList() }.add(caps)
                    suffix.getOrPut(low.substringAfterLast('/')) { ArrayList() }.add(caps)
                }
                providers[pid.lowercase()] = ProviderEntry(pid, (obj["name"] as? JsonPrimitive)?.contentOrNull.orEmpty(), (obj["api"] as? JsonPrimitive)?.contentOrNull.orEmpty(), models)
            }
            return ModelCapabilityCatalog(providers, exact, suffix)
        }

        private fun capsFrom(inputEl: kotlinx.serialization.json.JsonElement?, outputEl: kotlinx.serialization.json.JsonElement?): ModelCapabilities? {
            val inputs = (inputEl as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(InputModality::fromRaw) }?.toSet().orEmpty()
            val outputs = (outputEl as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(OutputModality::fromRaw) }?.toSet().orEmpty()
            if (inputs.isEmpty()) return null
            return ModelCapabilities(inputs, outputs.ifEmpty { setOf(OutputModality.TEXT) }, ModelCapabilities.SOURCE_MODELS_DEV)
        }
    }
}
