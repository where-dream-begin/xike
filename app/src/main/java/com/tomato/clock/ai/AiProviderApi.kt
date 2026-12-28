package com.tomato.clock.ai

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 2026-12-27 0.2.5 「获取可用模型」：GET {baseUrl}/models（Bearer Key），
 * 解析 OpenAI 兼容的 data[].id；同时兼容 models[].name 与纯字符串数组。
 */
/** 0.4.8：/models 返回的模型清单 + 能从响应元数据里读到的输入输出模态。 */
data class ProviderModelCatalog(
    val ids: List<String>,
    val capabilities: Map<String, ModelCapabilities> = emptyMap()
)

object AiProviderApi {

    private val json = Json { ignoreUnknownKeys = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** 纯解析函数（可单测）：容忍空响应与异常结构，结果去重升序 */
    fun parseModels(text: String): List<String> = parseModelCatalog(text).ids

    /**
     * 0.4.8：解析 /models。除了 id，还读取常见供应商的模态字段：
     * OpenRouter 的 architecture.input_modalities / output_modalities；部分网关的
     * modalities:{input:[],output:[]}；capabilities:{vision:true,audio:true,...}。
     * 没有任何模态字段时 capabilities 为空（不猜，按未检测处理）。
     */
    fun parseModelCatalog(text: String): ProviderModelCatalog {
        if (text.isBlank()) return ProviderModelCatalog(emptyList())
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return ProviderModelCatalog(emptyList())
        val items = ArrayList<JsonElement>()
        when (root) {
            is JsonArray -> items.addAll(root)
            is JsonObject -> listOf("data", "models").forEach { key -> (root[key] as? JsonArray)?.let { items.addAll(it) } }
            else -> Unit
        }
        val ids = LinkedHashSet<String>()
        val caps = HashMap<String, ModelCapabilities>()
        items.forEach { el ->
            val id = idOf(el).trim()
            if (id.isEmpty() || id.length > 120) return@forEach
            ids += id
            val obj = el as? JsonObject ?: return@forEach
            extractModelCapabilities(obj)?.let { caps[id] = it }
        }
        val sorted = ids.sorted()
        return ProviderModelCatalog(sorted, caps)
    }

    private fun strings(el: JsonElement?): List<String> = when (el) {
        is JsonArray -> el.flatMap { item ->
            when (item) {
                is JsonPrimitive -> item.contentOrNull?.split(Regex("[\\s,;/|]+")).orEmpty().filter { it.isNotBlank() }
                is JsonObject -> listOfNotNull(
                    (item["id"] as? JsonPrimitive)?.contentOrNull,
                    (item["name"] as? JsonPrimitive)?.contentOrNull,
                    (item["type"] as? JsonPrimitive)?.contentOrNull
                )
                else -> emptyList()
            }
        }
        is JsonPrimitive -> el.contentOrNull?.split(Regex("[\\s,;/|]+")).orEmpty().filter { it.isNotBlank() }
        else -> emptyList()
    }

    private fun extractModelCapabilities(obj: JsonObject): ModelCapabilities? {
        val architecture = obj["architecture"] as? JsonObject
        val modalities = obj["modalities"] as? JsonObject
        val capsObj = obj["capabilities"] as? JsonObject
        val inRaw = ArrayList<String>()
        val outRaw = ArrayList<String>()
        inRaw += strings(architecture?.get("input_modalities"))
        inRaw += strings(architecture?.get("inputModalities"))
        inRaw += strings(obj["input_modalities"])
        inRaw += strings(obj["inputModalities"])
        inRaw += strings(obj["input_modality"])
        inRaw += strings(modalities?.get("input"))
        inRaw += if (obj["modalities"] is JsonArray) strings(obj["modalities"]) else emptyList()
        outRaw += strings(architecture?.get("output_modalities"))
        outRaw += strings(architecture?.get("outputModalities"))
        outRaw += strings(obj["output_modalities"])
        outRaw += strings(obj["outputModalities"])
        outRaw += strings(modalities?.get("output"))
        var booleansFound = false
        fun flagTrue(vararg keys: String): Boolean = keys.any { k ->
            val c = capsObj?.get(k) ?: obj[k]
            when (c) {
                is JsonPrimitive -> when (c.contentOrNull?.lowercase()) { "true", "1", "yes", "supported" -> true; else -> false }
                else -> false
            }
        }
        if (flagTrue("vision", "image", "image_input", "supports_vision", "supports_image_input", "supportsImageInput")) {
            inRaw += "image"; booleansFound = true
        }
        if (flagTrue("audio", "audio_input", "supports_audio_input", "supportsAudioInput")) {
            inRaw += "audio"; booleansFound = true
        }
        if (flagTrue("video", "video_input", "supports_video_input", "supportsVideoInput")) {
            inRaw += "video"; booleansFound = true
        }
        val inputs = inRaw.mapNotNull(InputModality::fromRaw).toSet().toMutableSet()
        val outputs = outRaw.mapNotNull(OutputModality::fromRaw).toSet()
        if (inputs.isEmpty() && !booleansFound) return null
        if (booleansFound && inputs.isEmpty()) inputs += InputModality.TEXT
        if (InputModality.TEXT !in inputs && (obj["capabilities"] == null && obj["architecture"] == null && obj["modalities"] == null)) {
            inputs += InputModality.TEXT
        }
        return ModelCapabilities(
            inputs = inputs,
            outputs = outputs.ifEmpty { setOf(OutputModality.TEXT) },
            source = ModelCapabilities.SOURCE_API,
            checkedAt = System.currentTimeMillis()
        )
    }

    private fun idOf(element: kotlinx.serialization.json.JsonElement): String {
        if (element is JsonPrimitive) return element.contentOrNull.orEmpty()
        val obj = element as? JsonObject ?: return ""
        return (obj["id"] as? JsonPrimitive)?.contentOrNull
            ?: (obj["name"] as? JsonPrimitive)?.contentOrNull
            ?: ""
    }

    suspend fun fetchModels(baseUrl: String, apiKey: String): AiResult<List<String>> =
        when (val r = fetchModelCatalog(baseUrl, apiKey)) {
            is AiResult.Success -> AiResult.Success(r.data.ids)
            is AiResult.Failure -> r
        }

    /** 0.4.8：获取模型列表 + 响应里能解析出来的模态能力。 */
    suspend fun fetchModelCatalog(baseUrl: String, apiKey: String): AiResult<ProviderModelCatalog> {
        val base = baseUrl.trim().trimEnd('/')
        if (base.isBlank()) return AiResult.Failure.Disabled
        if (apiKey.isBlank()) return AiResult.Failure.Auth(401)
        val request = Request.Builder()
            .url("$base/models")
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(request).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    when {
                        resp.code == 401 || resp.code == 403 -> AiResult.Failure.Auth(resp.code)
                        resp.code == 402 || resp.code == 429 -> AiResult.Failure.Quota(resp.code)
                        !resp.isSuccessful -> {
                            Log.w("AiProviderApi", "models http ${resp.code} body=${text.take(200)}")
                            AiResult.Failure.Network(IOException("HTTP ${resp.code}"))
                        }
                        else -> {
                            val catalog = parseModelCatalog(text)
                            if (catalog.ids.isEmpty()) {
                                Log.w("AiProviderApi", "models 解析为空：${text.take(200)}")
                                AiResult.Failure.Parse(text.take(300))
                            } else {
                                AiResult.Success(catalog)
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                AiResult.Failure.Network(e)
            }
        }
    }
}
