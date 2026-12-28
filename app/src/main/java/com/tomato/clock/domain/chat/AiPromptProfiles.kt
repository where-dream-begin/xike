package com.tomato.clock.domain.chat

/**
 * 2026-12-27 0.2.7 应用级提示词：按模型家族给出专门优化的静态前缀。
 * 关键约束：**静态内容（身份、权限、协议、模型策略）全部放在最前且逐字稳定**，
 * 动态数据（当前事实、历史压缩态）放在后面 —— 这样同一对话/同一家族的前缀完全一致，
 * 可命中 MiMo / DeepSeek 的 Prompt Caching（前缀缓存），降低输入费用并缩短首字延迟。
 */
enum class ModelFamily { MIMO, DEEPSEEK, GENERIC }

object AiPromptProfiles {

    /** 按模型名识别家族：小米 MiMo / DeepSeek / 其他通用 */
    fun familyOf(model: String): ModelFamily {
        val m = model.lowercase()
        return when {
            m.contains("mimo") || m.contains("mi-mo") || m.contains("xiaomi") -> ModelFamily.MIMO
            m.contains("deepseek") -> ModelFamily.DEEPSEEK
            else -> ModelFamily.GENERIC
        }
    }

    /** 模型家族专属的应用级策略（不是某个页面的局部提示，而是全局管家行为） */
    fun familyGuidance(family: ModelFamily): String = when (family) {
        ModelFamily.MIMO ->
            "当前模型：小米 MiMo（Flash 档）。行为要求：结论先行、句子短；不要复述用户原话；" +
                "需要数据时先用 list_todos 一次问全，再批量给 [TOOL]；单轮最多 8 条工具调用；" +
                "能直接落地成动作就不要展开长篇分析。"
        ModelFamily.DEEPSEEK ->
            "当前模型：DeepSeek。行为要求：动手前先自检上下文与 id，不确定就先 list_todos 核对；" +
                "批量修改逐条输出 [TOOL]，正文只写关键判断与结果；收尾用 3 条以内的短列表，" +
                "不要输出与行动无关的长推理。"
        ModelFamily.GENERIC ->
            "行为要求：结论先行、能落地成动作就调用工具；批量操作时逐条输出 [TOOL]，正文保持简洁。"
    }

    /** 标记/工具协议（静态，放在缓存前缀内） */
    private const val MARKER_PROTOCOL =
        "\n\n输出约定（务必遵守）：" +
            "1) 若建议用户添加新待办，在回复最后另起一行输出 [TODO]{\"title\":\"标题\",\"minutes\":25,\"date\":\"yyyy-MM-dd 或空\"}；" +
            "2) 若评估当前待办进度，另起一行输出 [PROGRESS]{\"progress\":0到100,\"note\":\"说明\"}；" +
            "不需要时不要输出这两类标记。"

    /**
     * 缓存友好的静态前缀：同一 (角色, 模型家族) 下逐字一致。
     * 顺序固定为 身份 → 权限 → 作答纪律 → 协议 → 模型策略。
     */
    fun staticPrefix(role: String, family: ModelFamily): String = buildString {
        append("你是「习刻」App 的智能管家，用中文、简洁、真诚地回复。场景：").append(role).append("。\n")
        append("分层权限：待办 AI 只使用当前待办与 todospace；学科 AI 可索引本学科全部待办与 subjectspace；")
        append("目标 AI 可索引该目标下全部内容；预算 AI 只使用预算记录、限额与消费分类数据；智能管家可索引全应用知识库。\n")
        append("只依据下面的数据与对话作答，不要编造不存在的数据；数字、日期、待办 id 必须来自上下文。\n")
        append("如用户在对话中提出新的待办，请按约定格式回复；需要进度评估时按约定 JSON 回复。")
        append(MARKER_PROTOCOL)
        append(ChatTools.PROMPT)
        append("\n\n【模型适配】").append(familyGuidance(family))
    }

    /** 动态部分：当前事实 + 历史压缩态（放在静态前缀之后，避免破坏缓存） */
    fun dynamicContext(facts: String, summaryStateJson: String? = null): String = buildString {
        append("\n\n—— 当前数据 ——\n").append(facts)
        if (!summaryStateJson.isNullOrBlank()) {
            append("\n【历史压缩态】").append(summaryStateJson.take(400))
        }
    }

    /** 完整 system prompt：静态前缀 + 动态数据 */
    fun compose(role: String, family: ModelFamily, facts: String, summaryStateJson: String? = null): String =
        staticPrefix(role, family) + dynamicContext(facts, summaryStateJson)
}
