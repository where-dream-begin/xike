package com.tomato.clock.domain.lecture

import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.datastore.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 用户自配 OCR 模型的 OpenAI 兼容实现（POST {baseUrl}/chat/completions，视觉 message content）。
 *
 * 安全约定：请求头中的 Key 仅用于本次请求；不打印 Key，也不记录图片 base64。
 */
class OcrClientImpl(
    private val settingsRepository: SettingsRepository,
    private val client: OkHttpClient = defaultOcrHttpClient()
) : OcrClient {

    override suspend fun isConfigured(): Boolean = try {
        val snapshot = settingsRepository.currentSnapshot()
        snapshot.ocrBaseUrl.isNotBlank() &&
            snapshot.ocrModel.isNotBlank() &&
            !settingsRepository.ocrApiKey.first().isNullOrBlank()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    override suspend fun recognize(imageBase64Jpeg: String, hint: String): OcrResult {
        val snapshot: AppSettings = try {
            settingsRepository.currentSnapshot()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return OcrResult.Failure("OCR 请求失败：读取 OCR 配置失败")
        }
        val apiKey = try {
            settingsRepository.ocrApiKey.first()?.trim().orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return OcrResult.Failure("OCR 请求失败：读取 OCR 配置失败")
        }
        val baseUrl = snapshot.ocrBaseUrl.trim()
        val model = snapshot.ocrModel.trim()
        if (baseUrl.isEmpty() || model.isEmpty() || apiKey.isEmpty()) {
            return OcrResult.Failure(NOT_CONFIGURED_MESSAGE, needsConfig = true)
        }

        val endpoint = normalizeOcrEndpoint(baseUrl)
        val request = try {
            Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", "application/json")
                .post(buildOcrRequestBody(model, hint, imageBase64Jpeg).toRequestBody(JSON_MEDIA_TYPE))
                .build()
        } catch (_: Exception) {
            return OcrResult.Failure("OCR 请求失败：OCR Base URL 无效，请检查设置")
        }

        val (code, responseBody) = try {
            withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    response.code to response.body?.string().orEmpty()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            // 0.4.64：超时给出可行动的提示，不再把裸的 "timeout" 直接抛给用户
            val isTimeout = e is java.net.SocketTimeoutException
            if (isTimeout) {
                return OcrResult.Failure("读题超时：视觉模型响应较慢（题图较大或模型负载高），请重试一次，或换用更快的 OCR 模型")
            }
            return OcrResult.Failure("OCR 请求失败：${e.message?.take(200) ?: "网络异常"}")
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            return OcrResult.Failure("OCR 请求失败：${e.message?.take(200) ?: "未知错误"}")
        }

        if (code !in 200..299) return httpFailure(code, responseBody)

        val text = try {
            parseOcrText(responseBody)
        } catch (_: Exception) {
            return OcrResult.Failure("OCR 返回格式异常：请检查模型与接口是否兼容")
        }
        // 0.4.25：输出被 max_tokens 截断时不能把半截题面当完整题目，明确失败让用户换模型或重试
        if (finishReasonOf(responseBody).equals("length", ignoreCase = true)) {
            return OcrResult.Failure("OCR 输出被截断：题面较长，请换用输出上限更大的 OCR 模型或重试")
        }
        if (text.isBlank()) return OcrResult.Failure(EMPTY_RESULT_MESSAGE)
        return OcrResult.Success(text = text, model = model)
    }

    private fun httpFailure(code: Int, body: String): OcrResult.Failure {
        val brief = body.trim().take(OCR_MAX_ERROR_BODY)
        val message = when (code) {
            401, 403 -> "OCR 密钥无效或无权限（HTTP $code）"
            404 -> "OCR 接口不存在（HTTP 404）：请检查 Base URL、模型名与 OpenAI /chat/completions 接口兼容性"
            402, 429 -> "OCR 额度不足或请求被限流（HTTP $code）"
            else -> if (brief.isEmpty()) {
                "OCR 请求失败（HTTP $code）"
            } else {
                "OCR 请求失败（HTTP $code）：$brief"
            }
        }
        return OcrResult.Failure(message)
    }

    companion object {
        const val NOT_CONFIGURED_MESSAGE =
            "OCR 模型未配置：请到 设置 → AI 讲题 · OCR 模型 配置支持图片的视觉模型"
        const val EMPTY_RESULT_MESSAGE = "OCR 未识别到文字，请换一张更清晰的题目图片"
    }
}

/**
 * 统一用户输入的 Base URL：允许带 / 不带 /v1、带尾部 /，也容忍误填完整的 /chat/completions。
 * 不清洗 /v1 等路径前缀（不同网关的版本路径不同），只保证不重复拼接 chat/completions。
 */
internal fun normalizeOcrEndpoint(baseUrl: String): String {
    var base = baseUrl.trim().trimEnd('/')
    while (base.endsWith("/chat/completions")) {
        base = base.removeSuffix("/chat/completions").trimEnd('/')
    }
    return if (base.isEmpty()) "" else "$base/chat/completions"
}

internal fun defaultOcrHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    // 0.4.64：多模态模型读 1600-2048px 题图经常超过 45 秒，放宽到 120 秒减少误报超时
    .readTimeout(120, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .build()

private val OCR_JSON = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private const val OCR_PROMPT =
    "你是严谨的数学题 OCR 助手。请完整、准确地识别图片中的题目文字，保留公式（用 $...$ 或纯文本皆可）与选项、题号、单位；不要解答、不要编造。只输出识别到的题目文本。"

private const val OCR_MAX_TOKENS = 2000
private const val OCR_MAX_ERROR_BODY = 300

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

private fun buildOcrRequestBody(model: String, hint: String, imageBase64Jpeg: String): String {
    val prompt = buildString {
        append(OCR_PROMPT)
        val extra = hint.trim()
        if (extra.isNotEmpty()) {
            append('\n')
            append(extra)
        }
    }
    val image = imageBase64Jpeg.trim()
    val imageUrl = if (image.startsWith("data:image/")) image else "data:image/jpeg;base64,$image"
    return buildJsonObject {
        put("model", model)
        put("temperature", 0)
        put("max_tokens", OCR_MAX_TOKENS)
        putJsonArray("messages") {
            add(buildJsonObject {
                put("role", "user")
                putJsonArray("content") {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", prompt)
                    })
                    add(buildJsonObject {
                        put("type", "image_url")
                        putJsonObject("image_url") { put("url", imageUrl) }
                    })
                }
            })
        }
    }.toString()
}

private fun parseOcrText(responseBody: String): String {
    val root = OCR_JSON.parseToJsonElement(responseBody).jsonObject
    val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
        ?: throw IllegalArgumentException("missing choices")
    val message = choice["message"] as? JsonObject
        ?: throw IllegalArgumentException("missing message")
    val content = extractContentText(message["content"])
    return stripOcrCodeFence(content).trim()
}

/** 0.4.25：读取 choices[0].finish_reason（stop / length / …）；解析失败按空处理。 */
private fun finishReasonOf(responseBody: String): String = runCatching {
    val root = OCR_JSON.parseToJsonElement(responseBody).jsonObject
    val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@runCatching ""
    jsonString(choice["finish_reason"]).orEmpty()
}.getOrDefault("")

/** choices[0].message.content 可为 string，也可为 [{type:"text",text:"..."}, ...] 数组。 */
private fun extractContentText(content: JsonElement?): String = when (content) {
    is JsonPrimitive -> if (content.isString) content.content else ""
    is JsonArray -> buildString {
        content.forEach { part ->
            when (part) {
                is JsonPrimitive -> if (part.isString) append(part.content)
                is JsonObject -> append(jsonString(part["text"]).orEmpty())
                else -> Unit
            }
        }
    }
    is JsonObject -> jsonString(content["text"]).orEmpty()
    else -> ""
}

private fun jsonString(element: JsonElement?): String? =
    (element as? JsonPrimitive)?.takeIf { it.isString }?.content

/** 仅剥掉包住整段内容的 ``` 围栏，保留围栏内的原文。 */
internal fun stripOcrCodeFence(raw: String): String {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("```")) return trimmed
    val firstBreak = trimmed.indexOf('\n')
    var body = if (firstBreak >= 0) trimmed.substring(firstBreak + 1) else trimmed.removePrefix("```")
    val endTrimmed = body.trimEnd()
    if (endTrimmed.endsWith("```")) body = endTrimmed.removeSuffix("```") else body = endTrimmed
    return body.trim()
}
