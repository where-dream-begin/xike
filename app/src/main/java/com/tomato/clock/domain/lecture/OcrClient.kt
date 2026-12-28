package com.tomato.clock.domain.lecture

/**
 * OCR 模型由用户自配（设置 → AI 讲题 · OCR 模型）。本接口只负责把题图读成文字；
 * 不绑定供应商，只要兼容 OpenAI /chat/completions 的视觉模型即可。
 */
sealed interface OcrResult {
    data class Success(val text: String, val model: String = "") : OcrResult
    data class Failure(val message: String, val needsConfig: Boolean = false) : OcrResult
}

interface OcrClient {
    suspend fun isConfigured(): Boolean
    suspend fun recognize(imageBase64Jpeg: String, hint: String = ""): OcrResult
}
