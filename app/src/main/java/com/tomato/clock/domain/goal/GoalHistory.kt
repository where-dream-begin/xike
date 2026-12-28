package com.tomato.clock.domain.goal

/**
 * 2026-12-27 历史能力记录摘要：
 * 近 30 项已完成待办按时间衰减加权（7 天内 1.0 / 30 天内 0.7 / 更早 0.3），
 * 并按目标关键词判断学科相关性，避免半年前的旧数据影响新目标评估。
 */
object GoalHistory {

    const val DAY_MS = 86_400_000L

    data class Item(
        val title: String,
        val subject: String,
        val minutes: Int,
        val completedAt: Long
    )

    data class Summary(
        val text: String,
        /** 加权后的有效条数 */
        val weight: Double,
        /** 与目标相关的条数 */
        val relevantCount: Int,
        /** true = 数据整体偏旧，参考价值已下调 */
        val stale: Boolean
    )

    fun recencyWeight(days: Long): Double = when {
        days <= 7 -> 1.0
        days <= 30 -> 0.7
        else -> 0.3
    }

    fun summarize(goalTitle: String, description: String, items: List<Item>, now: Long): Summary {
        if (items.isEmpty()) return Summary("暂无历史完成记录", 0.0, 0, false)
        val terms = termsOf("$goalTitle $description")
        var weight = 0.0
        var relevant = 0
        var recentRelevant = 0
        var minutes = 0
        val subjectCount = mutableMapOf<String, Int>()
        items.forEach { item ->
            val days = ((now - item.completedAt) / DAY_MS).coerceAtLeast(0)
            val w = recencyWeight(days)
            weight += w
            minutes += item.minutes
            if (item.subject.isNotBlank()) {
                subjectCount[item.subject] = (subjectCount[item.subject] ?: 0) + 1
            }
            if (isRelevant(terms, item)) {
                relevant++
                if (days <= 30) recentRelevant++
            }
        }
        val stale = items.all { (now - it.completedAt) / DAY_MS > 30 }
        val subjects = subjectCount.entries.sortedByDescending { it.value }.take(3)
            .joinToString("、") { "${it.key}×${it.value}" }
        val text = buildString {
            append("近 ${items.size} 项已完成待办，加权有效 ${"%.1f".format(weight)} 项；")
            append("与目标相关 $relevant 项（其中近 30 天 $recentRelevant 项）；")
            append("累计约 $minutes 分钟；学科分布：${subjects.ifBlank { "未标注" }}")
            if (stale) append("；历史记录超过 30 天，参考权重已下调")
            else if (relevant == 0) append("；未找到与当前目标明显相关的记录，按通用水平估计")
        }
        return Summary(text, weight, relevant, stale)
    }

    /** 目标关键词：切词 + 中文二元滑窗（无需分词即可匹配「英语六级 → 英语」） */
    fun termsOf(text: String): List<String> {
        val raw = text
            .split(Regex("[\\s,，、.。;；:：()（）/·+\\-—_|\\[\\]【】\"'!?！？]+"))
            .map { it.trim() }
            .filter { it.length >= 2 }
        val expanded = raw.flatMap { term ->
            if (term.any { it.code in 0x4E00..0x9FFF } && term.length > 3) {
                val grams = (0..term.length - 2).map { term.substring(it, it + 2) }
                grams + term
            } else listOf(term)
        }
        return expanded.distinct().take(16)
    }

    private fun isRelevant(terms: List<String>, item: Item): Boolean {
        if (terms.isEmpty()) return false
        val haystack = item.subject + " " + item.title
        return terms.any { haystack.contains(it, ignoreCase = true) }
    }
}
