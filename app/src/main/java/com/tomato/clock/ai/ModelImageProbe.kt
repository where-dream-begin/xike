package com.tomato.clock.ai

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 0.4.8：图片探针检测结果。TIMEOUT = 30 秒内无返回 → 按不支持视觉处理并跳过。 */
enum class ImageProbeStatus { SUPPORTED, UNSUPPORTED, TIMEOUT, ERROR }
data class ImageProbeResult(val status: ImageProbeStatus, val detail: String = "")

/**
 * 真实能力探针：用 64×64 的「OK」小图发一次 /chat/completions。
 * 收到了正常 choices → 支持图片输入；超时（默认 30s）/ HTTP 400 → 不支持并跳过。
 * 429/5xx/网络异常不算“不支持”，返回 ERROR，保留原能力不变（避免临时波动把能力抹掉）。
 */
object ModelImageProbe {
    const val DEFAULT_TIMEOUT_MS = 30_000L
    private val json = Json { ignoreUnknownKeys = true }
    private val mediaType = "application/json; charset=utf-8".toMediaType()
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    /** 64×64 白底黑框 + 黑色 OK，足够让模型看到一张合法 PNG。 */
    private const val TINY_PNG_BASE64 = "iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAIAAAAlC+aJAAABtUlEQVR4nOXaoY7qUBAG4L8/14PuI4AgpQZyJLwHkudBkJAQ0mB4BghYQJBU8gI1uGJICWauaLaBu3vF3l1Y/t5PdY6ayZypmBzPzKCMEEeII8T9ug08z4MIexvdcnUg9+L/Je/+msh3gBBHiCPEEeIIcYQ4QhwhjhBHiCPEEeIIcYQ4QhwhjhBH/FcFRFEUhmGn0wnDcDab5Ye1Wi3/SJIkCILj8YhnshvvT24tFgvnXJqmZpamqXNutVqZWbVaNbMsy5xzu93OHgz3SX6igG63u91ui3Cz2fR6vaKAfr8/mUwelvZ3FOD7fpZlRZhlme/7eQHD4XAwGNhT4D7Jfx9iM8tXNNfrdTQaPfvqv/lEAfV6PY7jIozjuNFoAKhUKvv9/nw+j8djPJ/9vTt/WC6XzrnT6VQM8Xq9LmYgSRLf9w+Hw+vOgJlNp9MgCNrtdqvViqIoP8wLMLP5fN5sNi+Xy2My/zhJ73YTmt9pid2olWY7TYgjxBHiCHGEOEIcIY4QR4gjxBHiCHGEOEIcIY4QR4gjxBHiCHGEOEIcUb5Hf57O40uUoAPeiy8Sy98B/nQCX/UbASl4/sGokIMAAAAASUVORK5CYII="

    private fun endpoint(baseUrl: String): String {
        var base = baseUrl.trim().trimEnd('/')
        while (base.endsWith("/chat/completions")) base = base.removeSuffix("/chat/completions").trimEnd('/')
        return if (base.isEmpty()) "" else "$base/chat/completions"
    }

    private fun requestBody(model: String): String = buildString {
        append("{\"model\":").append(quote(model))
        append(",\"max_tokens\":8,\"temperature\":0,\"messages\":[{\"role\":\"user\",\"content\":[")
        append("{\"type\":\"text\",\"text\":\"这是图片输入能力探针。请只回答 OK。\"},")
        append("{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/png;base64,").append(TINY_PNG_BASE64).append("\"}}]}]}")
    }

    private fun quote(s: String): String = buildString {
        append('"'); for (c in s) when (c) { '"', '\\' -> append('\\').append(c); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t"); else -> append(c) }; append('"')
    }

    suspend fun probeImage(baseUrl: String, apiKey: String, model: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): ImageProbeResult {
        val endpoint = endpoint(baseUrl)
        if (endpoint.isBlank()) return ImageProbeResult(ImageProbeStatus.ERROR, "API 地址为空")
        if (apiKey.isBlank()) return ImageProbeResult(ImageProbeStatus.ERROR, "API 密钥为空")
        if (model.isBlank()) return ImageProbeResult(ImageProbeStatus.ERROR, "模型名为空")
        val request = try {
            Request.Builder().url(endpoint)
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", "application/json")
                .post(requestBody(model).toRequestBody(mediaType)).build()
        } catch (e: Exception) {
            return ImageProbeResult(ImageProbeStatus.ERROR, "接口地址无效")
        }
        val result = withTimeoutOrNull(timeoutMs.coerceAtLeast(1L)) { await(request) }
            ?: return ImageProbeResult(ImageProbeStatus.TIMEOUT, "${timeoutMs / 1000} 秒内无返回")
        return result
    }

    private suspend fun await(request: Request): ImageProbeResult = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(ImageProbeResult(ImageProbeStatus.ERROR, e.message?.take(120) ?: "网络异常"), null)
            }
            override fun onResponse(call: Call, response: Response) {
                val code = response.code
                val text = try { response.use { it.body?.string().orEmpty() } } catch (_: Exception) { "" }
                val result = classify(code, text)
                if (cont.isActive) cont.resume(result, null)
            }
        })
    }

    /** 纯函数（测试用）：2xx 有 choices → 支持；400/404/415/422 → 模态不支持；其余暂态错误保留原判。 */
    fun classify(code: Int, body: String): ImageProbeResult {
        if (code in 200..299) {
            val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            val hasError = root?.get("error") != null
            val choices = (root?.get("choices") as? JsonArray)?.size ?: 0
            if (!hasError && choices > 0) return ImageProbeResult(ImageProbeStatus.SUPPORTED, "HTTP $code，收到 choices")
            return ImageProbeResult(ImageProbeStatus.ERROR, "响应异常（HTTP $code）")
        }
        return when (code) {
            400, 404, 415, 422 -> ImageProbeResult(ImageProbeStatus.UNSUPPORTED, "HTTP $code：模型拒绝图片输入")
            401, 403 -> ImageProbeResult(ImageProbeStatus.ERROR, "鉴权失败（HTTP $code）")
            429, in 500..599 -> ImageProbeResult(ImageProbeStatus.ERROR, "暂时不可用（HTTP $code）")
            else -> ImageProbeResult(ImageProbeStatus.UNSUPPORTED, "HTTP $code")
        }
    }
}
