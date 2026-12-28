package com.tomato.clock.ai

import kotlinx.serialization.json.JsonObject

/**
 * 测试夹具：预设响应的 AiClient 假实现（004 §2 #8，005 等后续模块复用）。
 * 用法：测试内配置 [nextResult] / [nextJsonObject]，断言 [requestCount] 与 [lastRequest]。
 */
class FakeAiClient : AiClient {

    /** isConfigured() 的返回值 */
    var configured: Boolean = true

    /** 0.4.8：默认纯文本；可打开以模拟支持图片输入的多模态模型 */
    var imageInputSupported: Boolean = false

    /** complete() 的预设返回；null 时返回 Disabled */
    var nextResult: AiResult<ChatResponse>? = null

    /** completeJsonObject() 的预设返回；null 时返回 Disabled */
    var nextJsonObject: AiResult<JsonObject>? = null

    var requestCount: Int = 0
        private set

    var lastRequest: ChatRequest? = null
        private set

    override suspend fun isConfigured(): Boolean = configured

    override suspend fun supportsInput(modality: InputModality): Boolean =
        modality == InputModality.TEXT || (modality == InputModality.IMAGE && imageInputSupported)

    override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> {
        requestCount++
        lastRequest = request
        return nextResult ?: AiResult.Failure.Disabled
    }

    override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> {
        requestCount++
        lastRequest = request
        return nextJsonObject ?: AiResult.Failure.Disabled
    }
}
