package com.tomato.clock.ai

enum class ChatRole { SYSTEM, USER, ASSISTANT }

sealed interface ChatContent {
    data class Text(val text: String) : ChatContent
    data class WithImage(val text: String, val imageBase64Jpeg: String) : ChatContent
    /** 0.4.8：音频输入（OpenAI Chat Completions 的 input_audio 格式） */
    data class WithAudio(val text: String, val audioBase64: String, val format: String = "mp3") : ChatContent
    /** 0.4.8：视频输入（OpenAI 兼容多模态网关的 video_url 格式） */
    data class WithVideo(val text: String, val videoBase64: String, val mimeType: String = "video/mp4") : ChatContent
}

/** 这条内容需要模型具备哪些输入模态；Text 永远需要。 */
fun ChatContent.requiredInputs(): Set<InputModality> = when (this) {
    is ChatContent.Text -> setOf(InputModality.TEXT)
    is ChatContent.WithImage -> setOf(InputModality.TEXT, InputModality.IMAGE)
    is ChatContent.WithAudio -> setOf(InputModality.TEXT, InputModality.AUDIO)
    is ChatContent.WithVideo -> setOf(InputModality.TEXT, InputModality.VIDEO)
}

data class ChatMessage(
    val role: ChatRole,
    val content: ChatContent
)

/** 2026-12-27 0.2.7 模型梯度路由：一次请求希望优先用哪一档模型 */
enum class AiTaskProfile {
    /** 按请求自身特征自动判断（长上下文 / JSON 结构化输出 → 强模型） */
    AUTO,
    /** 简单对话、分类提取：优先便宜/快速的模型 */
    FAST,
    /** 复杂推理、长文本拆解：优先 pro/reasoner 这类强模型 */
    REASONING
}

/**
 * 一次请求固定使用的模型（用于「AI 讲题继承原对话所选手动模型」）。
 * providerId 可空；非空时同名模型优先取该提供商。
 */
data class AiModelSelection(val providerId: String? = null, val model: String)

data class ChatRequest(
    val messages: List<ChatMessage>,
    val jsonMode: Boolean = false,
    /**
     * 0.4.55：可选 JSON Schema 结构化输出约束。
     * 非空且模型/网关支持时发送 response_format=json_schema；不支持时由 AiClient 自动退回 json_object 并记住。
     */
    val jsonSchema: kotlinx.serialization.json.JsonObject? = null,
    val jsonSchemaName: String = "xike_response",
    val temperature: Double = 0.3,
    val maxTokens: Int = 2048,
    /** 2026-12-27 0.2.7：模型梯度路由档位（auto 时由 AiClient 按上下文长度/JSON 模式推断） */
    val profile: AiTaskProfile = AiTaskProfile.AUTO,
    /**
     * 0.4.9：可选显式模型。设置后只走这一个模型，不按梯度换强模型、跨模型自动切换或
     * 因多模态不匹配而改走其它主 AI 模型（讲题应继承原对话模型；读图失败按 OCR 回退）。
     */
    val modelSelection: AiModelSelection? = null
)

data class ChatResponse(
    val content: String,
    val promptTokens: Int,
    val completionTokens: Int,
    /** DeepSeek 等推理模型返回的 reasoning_content；普通模型为空串 */
    val reasoning: String = "",
    /** 其中思维链消耗的 token 数（completion_tokens_details.reasoning_tokens；无则 0） */
    val reasoningTokens: Int = 0,
    /** 0.2.13：finish_reason（stop / length / tool_calls…）；length = 输出被 max_tokens 截断 */
    val finishReason: String = ""
)

/** 流式输出事件：思维链增量 / 正文增量 / 结束（含 token 用量） */
sealed interface AiStreamEvent {
    data class Reasoning(val delta: String) : AiStreamEvent
    data class Content(val delta: String) : AiStreamEvent
    data class Done(val promptTokens: Int, val completionTokens: Int) : AiStreamEvent
}

sealed interface AiResult<out T> {
    data class Success<T>(val data: T) : AiResult<T>
    sealed class Failure : AiResult<Nothing> {
        data class Network(val cause: Throwable) : Failure()
        data class Auth(val httpCode: Int) : Failure()
        data class Quota(val httpCode: Int) : Failure()
        data class Parse(val raw: String) : Failure()
        data object Disabled : Failure()
        /** 0.4.8：当前配置的模型不具备请求所需的输入模态；上层应回退 OCR / 本地解析。 */
        data class Unsupported(val detail: String) : Failure()
    }
}

/**
 * 2026-12-27 v10.2：失败原因人话描述（目标 AI / 待办 AI / 追问等共用），
 * 让「无法调用」变成可诊断的原因，避免用户只能看到兜底结果。
 */
fun AiResult.Failure.describe(): String = when (this) {
    is AiResult.Failure.Auth -> "API Key 无效或没有权限（HTTP $httpCode）"
    is AiResult.Failure.Quota -> "AI 额度不足或被限流（HTTP $httpCode）"
    is AiResult.Failure.Network -> "网络/网关错误：${cause.message ?: "连接失败"}"
    is AiResult.Failure.Parse -> "AI 返回格式异常"
    is AiResult.Failure.Unsupported -> detail
    AiResult.Failure.Disabled -> "未配置 AI"
}
