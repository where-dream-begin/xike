package com.tomato.clock.domain.note

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.ai.InputModality
import com.tomato.clock.domain.lecture.OcrClient
import com.tomato.clock.domain.lecture.OcrResult
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

class NoteAnalyzer(private val aiClient: AiClient, private val ocrClient: OcrClient? = null) {

    /** vision 分析：压缩后的 base64 JPEG + 学科上下文 → 结构化结果 JSON 字符串（§4.2 校验后） */
    suspend fun analyze(base64Jpeg: String, subject: String): AiResult<String> {
        var mainFailure: AiResult.Failure? = null
        if (runCatching { aiClient.supportsInput(InputModality.IMAGE) }.getOrDefault(false)) {
            val r = aiClient.completeJsonObject(imageRequest(base64Jpeg, subject))
            when (r) {
                is AiResult.Success -> return validate(r.data)
                is AiResult.Failure -> mainFailure = r
            }
        }
        // 主模型不支持图片，或图片分析失败：回退 OCR 模型只抽文字，再让文本模型做笔记分析。
        val ocr = ocrClient
        if (ocr != null && runCatching { ocr.isConfigured() }.getOrDefault(false)) {
            when (val o = ocr.recognize(base64Jpeg, hint = "学习笔记照片，学科：${subject.ifBlank { "未标注" }}；请转写全部文字")) {
                is OcrResult.Success -> if (o.text.isNotBlank()) return analyzeText(o.text, subject)
                is OcrResult.Failure -> if (mainFailure == null) mainFailure = AiResult.Failure.Parse(o.message)
            }
        }
        return mainFailure ?: AiResult.Failure.Unsupported("当前配置的模型不支持图片输入，且未配置 OCR 模型。请选择支持图片的多模态模型或配置 OCR 模型。")
    }

    private fun imageRequest(base64Jpeg: String, subject: String) = ChatRequest(
        messages = listOf(
            ChatMessage(
                role = ChatRole.USER,
                content = ChatContent.WithImage(
                    text = ANALYZE_PROMPT.format(subject.ifBlank { "未标注学科" }),
                    imageBase64Jpeg = base64Jpeg
                )
            )
        ),
        jsonMode = true,
        maxTokens = 800
    )

    private suspend fun analyzeText(ocrText: String, subject: String): AiResult<String> {
        val prompt = ANALYZE_PROMPT.format(subject.ifBlank { "未标注学科" }) +
            "\n\n图片识别出的笔记文字（可能含识别误差；只依据这些文字分析）：\n" + ocrText.take(12_000)
        val request = ChatRequest(
            messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text(prompt))),
            jsonMode = true,
            maxTokens = 800
        )
        return when (val r = aiClient.completeJsonObject(request)) {
            is AiResult.Success -> validate(r.data)
            is AiResult.Failure -> r
        }
    }

    private fun validate(obj: JsonObject): AiResult<String> {
        // E-030：kotlinx 的 jsonPrimitive/jsonArray 扩展对类型不符的值抛异常（强转语义），
        // 与 T7 用例 topicsNotArrayMapsToParse 要求的 Failure.Parse 矛盾 → 统一安全类型转换
        val summary = (obj["summary"] as? JsonPrimitive)?.contentOrNull ?: ""
        val topics = obj["topics"] as? JsonArray
        return if (summary.isBlank() || topics == null) {
            AiResult.Failure.Parse(obj.toString().take(500))
        } else {
            AiResult.Success(obj.toString())
        }
    }

    companion object {
        const val ANALYZE_PROMPT =
            "这是一张学习笔记照片（学科：%s）。请输出JSON对象：" +
                "{\"summary\":\"不超过120字的内容概括\",\"topics\":[\"要点1\",\"要点2\"]," +
                "\"quality\":\"工整|潦草|模糊\",\"suggestion\":\"不超过60字的学习建议\"}。" +
                "只输出JSON，禁止其他文字。"

        /** 测试辅助：安全读取 JsonObject 的字符串字段（纯逻辑，单测覆盖） */
        fun readStringOrNull(obj: JsonObject, key: String): String? =
            runCatching { obj[key]?.jsonPrimitive?.contentOrNull }.getOrNull()
    }
}
