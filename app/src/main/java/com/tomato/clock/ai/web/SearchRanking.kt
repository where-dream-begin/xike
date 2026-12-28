package com.tomato.clock.ai.web

/**
 * 2026-12-27 v9 检索结果质量层（纯函数，可单测）：
 * 多源并行解决了「可用」，但同一知识点可能返回大量重复/低质来源。
 * 这里做两件事：按 URL / 标题模糊去重；按来源权威度排序并标注等级。
 */
object SearchRanking {

    /** 权威度：3=官方/权威，2=教程，1=博客/社区/其他 */
    fun authorityScore(url: String, title: String = ""): Int {
        val u = url.lowercase()
        return when {
            OFFICIAL.any { u.contains(it) } -> 3
            TUTORIAL.any { u.contains(it) } -> 2
            else -> 1
        }
    }

    fun authorityLabel(score: Int): String = when {
        score >= 3 -> "官方"
        score == 2 -> "教程"
        else -> "资料"
    }

    /** 归一化：小写 + 去标点/空白 + 去协议与 www，用于模糊比对 */
    fun normalize(text: String): String = text.lowercase()
        .removePrefix("https://").removePrefix("http://")
        .removePrefix("www.")
        .replace(Regex("""[\p{P}\p{S}\s_]+"""), "")

    /** 双字组 Jaccard 相似度（0..1），用于标题模糊去重 */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.length < 2 || b.length < 2) return 0.0
        val sa = a.windowed(2).toSet()
        val sb = b.windowed(2).toSet()
        val inter = sa.count { it in sb }
        val union = sa.size + sb.size - inter
        return if (union <= 0) 0.0 else inter.toDouble() / union
    }

    /**
     * 去重：URL 归一化相同或标题相似度 ≥ [threshold] 视为重复，保留先出现的（多源并行时先到先得）。
     */
    fun dedupe(hits: List<SearchHit>, threshold: Double = 0.7): List<SearchHit> {
        val kept = mutableListOf<SearchHit>()
        hits.forEach { hit ->
            val urlKey = normalize(hit.url)
            val titleKey = normalize(hit.title)
            val dup = kept.any { k ->
                (urlKey.isNotBlank() && urlKey == normalize(k.url)) ||
                    (titleKey.length >= 4 && similarity(titleKey, normalize(k.title)) >= threshold)
            }
            if (!dup) kept += hit
        }
        return kept
    }

    /** 去重 + 按权威度稳定排序 + 截断 */
    fun rank(hits: List<SearchHit>, limit: Int): List<SearchHit> =
        dedupe(hits)
            .sortedByDescending { authorityScore(it.url, it.title) }
            .take(limit.coerceAtLeast(1))

    private val OFFICIAL = listOf(
        "wikipedia.org", "gov.cn", "edu.cn", "developer.android.com", "docs.oracle.com",
        "python.org", "kotlinlang.org", "developer.mozilla.org", "github.com", "arxiv.org",
        "openai.com", "jetbrains.com", "android.com", "w3.org", "ietf.org",
        "stackexchange.com", "stackoverflow.com", "mathworld.wolfram.com", "encyclopediaofmath.org"
    )
    private val TUTORIAL = listOf(
        "runoob.com", "w3school", "juejin.cn", "csdn.net", "zhihu.com", "bilibili.com",
        "segmentfault.com", "tutorialspoint", "geeksforgeeks", "cnblogs.com", "51cto.com",
        "so.com"
    )
}
