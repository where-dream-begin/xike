package com.tomato.clock.ai.web

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 0.4.1 新增的免 Key 搜索源解析（纯函数，可直接单测）。
 *
 * 多源并行的原则不变：任一源失败/空结果都不影响整体，解析函数遇到非预期 HTML/JSON 一律返回空表。
 */
internal object FreeSearchParsers {

    private val json = Json { ignoreUnknownKeys = true }
    private val TAG = Regex("<[^>]+>")

    /**
     * Stack Exchange（数学站）：JSON API，免 Key。
     * 中文数学题在 math.stackexchange 上的命中率很高，适合作为「题目解析/定理证明」类补充。
     */
    fun stackExchange(text: String, maxResults: Int): List<SearchHit> {
        val items = runCatching {
            json.parseToJsonElement(text).jsonObject["items"]?.jsonArray
        }.getOrNull() ?: return emptyList()
        return items.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val link = o["link"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (link.isBlank()) return@mapNotNull null
            val title = decodeSearchEntities(o["title"]?.jsonPrimitive?.contentOrNull.orEmpty()).trim()
            val raw = o["excerpt"]?.jsonPrimitive?.contentOrNull
                ?: o["body"]?.jsonPrimitive?.contentOrNull
                ?: ""
            // SE 的 excerpt 是「被转义的 HTML」，要先解实体再剥标签
            val snippet = decodeSearchEntities(raw).replace(TAG, " ").replace(Regex("\\s+"), " ").trim()
            SearchHit(title.ifBlank { link }, link, snippet.take(600))
        }.take(maxResults)
    }

    /** 360 搜索：res-title / res-desc */
    fun so360(html: String, maxResults: Int): List<SearchHit> {
        val titles = SO360_TITLE.findAll(html).toList()
        val snippets = SO360_SNIPPET.findAll(html).map { clean(it.groupValues[1]) }.toList()
        return titles.mapIndexedNotNull { i, m ->
            val url = m.groupValues[1]
            val title = clean(m.groupValues[2])
            if (title.isBlank() || url.isBlank()) return@mapIndexedNotNull null
            SearchHit(title, url, snippets.getOrElse(i) { "" }.take(600))
        }.take(maxResults)
    }

    private fun clean(raw: String): String =
        decodeSearchEntities(raw.replace(TAG, " ")).replace(Regex("\\s+"), " ").trim()

    private val SO360_TITLE = Regex(
        "<h3[^>]*class=\"[^\"]*res-title[^\"]*\"[^>]*>[\\s\\S]*?<a[^>]*href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>",
        RegexOption.DOT_MATCHES_ALL
    )
    private val SO360_SNIPPET = Regex(
        "<p[^>]*class=\"[^\"]*res-desc[^\"]*\"[^>]*>([\\s\\S]*?)</p>",
        RegexOption.DOT_MATCHES_ALL
    )
}
