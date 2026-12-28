package com.tomato.clock.ai

/**
 * 2026-12-27 v10.3 模型列表与自动切换（纯函数，可单测）：
 * 同一个中转站下可能配了多个模型，某个模型额度用尽 / 上游不可用时自动换下一个，
 * 全部失败才把最后一个错误返回给上层（上层仍有本地兜底）。
 */
object ModelPool {

    const val MAX_MODELS = 8

    /** 解析设置里的模型清单：支持逗号 / 中文逗号 / 分号 / 换行分隔，去重并限长 */
    fun parse(raw: String): List<String> =
        raw.split(',', '，', ';', '\n', '\r')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= 120 }
            .distinct()
            .take(MAX_MODELS)

    fun encode(models: List<String>): String =
        models.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_MODELS)
            .joinToString("\n")

    /** 实际尝试顺序：主模型优先，其后为备用模型（去重） */
    fun candidates(primary: String, pool: List<String>): List<String> =
        (listOf(primary.trim()) + pool.map { it.trim() })
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_MODELS)

    /**
     * 2026-12-27 v10.4 最终候选：
     * - [auto] = false 时只用第一个模型（不自动切换）；
     * - [override] 非空（对话里手动指定）时优先它，auto 打开才继续带备用模型。
     */
    fun resolveModels(
        primary: String,
        pool: List<String>,
        override: String?,
        auto: Boolean
    ): List<String> {
        val all = candidates(primary, pool)
        val picked = override?.trim().orEmpty()
        return when {
            picked.isEmpty() -> if (auto) all else all.take(1)
            auto -> candidates(picked, all)
            else -> listOf(picked)
        }
    }

    /** 下一台候选；已是最后一个返回 null */
    fun nextAfter(current: String, candidates: List<String>): String? {
        val index = candidates.indexOfFirst { it == current }
        if (index < 0) return candidates.firstOrNull()
        return candidates.getOrNull(index + 1)
    }

    /** 该失败类型是否值得换模型重试（额度 / 网关错误；Key 错误与解析错误换模型也没用） */
    fun isModelSwitchable(failure: AiResult.Failure): Boolean = when (failure) {
        is AiResult.Failure.Quota -> true
        is AiResult.Failure.Network -> true
        else -> false
    }
}
