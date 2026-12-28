package com.tomato.clock.domain.recommend

/** 023 §3.1 推荐候选：score 越大越优先，reason 为中文一句话理由（引用截止/薄弱点等画像数据） */
data class Recommendation(
    val todoId: Long,
    val title: String,
    val estimatedMinutes: Int,
    val reason: String,
    val score: Int
)
