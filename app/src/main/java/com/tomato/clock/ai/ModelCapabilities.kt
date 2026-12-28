package com.tomato.clock.ai

/** 0.4.8：模型输入 / 输出模态——上传前先检查模型能不能吃下这种内容。 */
enum class InputModality(val label: String) {
    TEXT("文本"), IMAGE("图片"), AUDIO("音频"), VIDEO("视频");

    companion object {
        /** 兼容各家 /models 的 modalities 字段：text / input_text / image / vision / audio / video。 */
        fun fromRaw(raw: String): InputModality? {
            val s = raw.trim().lowercase()
            return when {
                s.isBlank() -> null
                s.contains("text") -> TEXT
                s.contains("image") || s.contains("vision") || s == "img" -> IMAGE
                s.contains("audio") || s.contains("voice") || s == "speech" -> AUDIO
                s.contains("video") || s == "movie" -> VIDEO
                else -> null
            }
        }
    }
}

enum class OutputModality(val label: String) {
    TEXT("文本");
    companion object {
        fun fromRaw(raw: String): OutputModality? = if (raw.contains("text", ignoreCase = true)) TEXT else null
    }
}

data class ModelCapabilities(
    val inputs: Set<InputModality> = setOf(InputModality.TEXT),
    val outputs: Set<OutputModality> = setOf(OutputModality.TEXT),
    val source: String = SOURCE_UNKNOWN,
    val checkedAt: Long = 0L
) {
    fun supports(input: InputModality): Boolean = input in inputs
    val supportsTextOutput: Boolean get() = OutputModality.TEXT in outputs
    val supportsAllInputs: Boolean get() = inputs.containsAll(InputModality.values().toSet())

    fun summary(): String {
        val ins = InputModality.values().filter { it in inputs }.joinToString("+") { it.label }.ifBlank { "未知" }
        val outs = OutputModality.values().filter { it in outputs }.joinToString("+") { it.label }.ifBlank { "未知" }
        return "输入 $ins → 输出 $outs"
    }

    /** 多个来源冲突时取交集（保守，宁可回退 OCR 也不把图片发给不支持它的模型）。 */
    fun intersect(other: ModelCapabilities): ModelCapabilities = copy(
        inputs = inputs.intersect(other.inputs),
        outputs = outputs.intersect(other.outputs),
        source = if (source == other.source) source else "$source+${other.source}"
    )

    companion object {
        const val SOURCE_UNKNOWN = "unknown"
        const val SOURCE_API = "api"
        const val SOURCE_MODELS_DEV = "models.dev"
        const val SOURCE_MANUAL = "manual"
        /** 没有任何能力记录时：只按纯文本模型处理，图片/音频/视频一律走回退路径。 */
        val UNKNOWN = ModelCapabilities(source = SOURCE_UNKNOWN)
    }
}
