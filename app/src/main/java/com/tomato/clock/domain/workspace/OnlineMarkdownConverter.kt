package com.tomato.clock.domain.workspace

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 0.4.7：本地解析不了的格式（旧版 Office .doc/.xls/.ppt、Pages、其它）的免费在线兜底。
 * 使用 inktomd.com 公开 API：POST https://www.inktomd.com/api/convert，multipart 字段 file，返回 {markdown}。
 * 无 API Key；页面说明限 50 次/小时/IP。调用的前提是用户在弹窗里明确同意上传（会上传原文件到第三方）。
 * 任何网络/限流/格式问题都抛 IOException，由 WorkspaceFileParser 统一转成可读消息。
 */
object OnlineMarkdownConverter {
    const val ENDPOINT = "https://www.inktomd.com/api/convert"
    const val PROVIDER = "inktomd.com"

    private val json = Json { ignoreUnknownKeys = true }
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .build()
    }

    suspend fun convert(bytes: ByteArray, fileName: String): String = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) throw IOException("文件是空的")
        val name = fileName.ifBlank { "document" }
        val mediaType = guessMediaType(name).toMediaType()
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", name, bytes.toRequestBody(mediaType))
            .build()
        val request = Request.Builder().url(ENDPOINT)
            .header("Accept", "application/json")
            .post(body).build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("在线转换平台返回 HTTP ${response.code}" + (raw.take(120).takeIf { it.isNotBlank() }?.let { "：$it" } ?: ""))
            }
            parseMarkdown(raw) ?: throw IOException("在线转换平台返回格式不符合预期")
        }
    }

    /** 纯函数：解析 inktomd 响应里的 markdown，便于单测。 */
    fun parseMarkdown(raw: String): String? {
        if (raw.isBlank()) return null
        return runCatching {
            json.parseToJsonElement(raw).jsonObject["markdown"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun guessMediaType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "doc" -> "application/msword"
        "xls" -> "application/vnd.ms-excel"
        "ppt" -> "application/vnd.ms-powerpoint"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
        "odp" -> "application/vnd.oasis.opendocument.presentation"
        "pdf" -> "application/pdf"
        else -> "application/octet-stream"
    }
}
