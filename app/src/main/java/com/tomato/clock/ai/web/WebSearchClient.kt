package com.tomato.clock.ai.web

import android.util.Log
import com.tomato.clock.data.datastore.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** 一条检索结果（标题 / 链接 / 摘要） */
data class SearchHit(val title: String, val url: String, val snippet: String)

sealed interface SearchOutcome {
    data class Ok(val hits: List<SearchHit>, val provider: String) : SearchOutcome
    /** 未配置服务商或 Key */
    data object Disabled : SearchOutcome
    data class Failed(val reason: String) : SearchOutcome
}

/**
 * 2026-12-27 目标分解联网检索：
 * - provider = auto：默认模式，并行请求 9 个免 Key 源（Bing 国内/国际 / Jina / DuckDuckGo / 维基中英文 /
 *   Mojeek / Stack Exchange 数学站 / 360），任一源成功即合并排序，
 *   任一源成功即返回结果（E-111：避免单点 Jina 超时导致整体失败）；
 * - provider = jina / tavily / bocha：单一指定源；off：关闭。
 */
interface WebSearchClient {
    suspend fun isConfigured(): Boolean
    suspend fun search(query: String, maxResults: Int = 5): SearchOutcome
}

class WebSearchClientImpl(
    private val settingsRepository: SettingsRepository
) : WebSearchClient {

    private val json = Json { ignoreUnknownKeys = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** 多源并行时单源限时 8 秒，超时直接取消该源请求 */
    private val quickClient = client.newBuilder()
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    override suspend fun isConfigured(): Boolean {
        val s = settingsRepository.currentSnapshot()
        // auto / jina 均为免 Key，可直接用
        if (s.webSearchProvider == "auto" || s.webSearchProvider == "jina") return true
        if (s.webSearchProvider != "tavily" && s.webSearchProvider != "bocha") return false
        return settingsRepository.webSearchApiKey.first() != null
    }

    override suspend fun search(query: String, maxResults: Int): SearchOutcome {
        val s = settingsRepository.currentSnapshot()
        val key = settingsRepository.webSearchApiKey.first()
        val limit = maxResults.coerceIn(1, 8)
        return when (s.webSearchProvider) {
            "auto" -> parallelSearch(query, limit)
            "jina" -> withContext(Dispatchers.IO) {
                runCatching { jina(query, limit) }
                    .getOrElse { SearchOutcome.Failed(it.message ?: "jina 请求失败") }
            }
            "tavily", "bocha" -> {
                if (key.isNullOrBlank()) SearchOutcome.Disabled
                else withContext(Dispatchers.IO) {
                    runCatching {
                        if (s.webSearchProvider == "tavily") tavily(query, limit, key)
                        else bocha(query, limit, key)
                    }.getOrElse {
                        SearchOutcome.Failed(it.message ?: "${s.webSearchProvider} 请求失败")
                    }
                }
            }
            else -> SearchOutcome.Disabled
        }
    }

    /**
     * 多免 Key 源并行：每源独立限时，部分成功即合并。
     * 结果按 URL 去重后取前 [limit] 条；全部失败才返回 Failed。
     */
    private suspend fun parallelSearch(query: String, limit: Int): SearchOutcome {
        val results = coroutineScope {
            val jobs = listOf(
                "Bing" to async(Dispatchers.IO) { fetch("Bing") { bingHits(query, limit) } },
                "Jina" to async(Dispatchers.IO) { fetch("Jina") { jinaHits(query, limit) } },
                "DuckDuckGo" to async(Dispatchers.IO) { fetch("DuckDuckGo") { duckDuckGoHits(query, limit) } },
                "Wikipedia" to async(Dispatchers.IO) { fetch("Wikipedia") { wikipediaHits(query, limit, "zh") } },
                "Mojeek" to async(Dispatchers.IO) { fetch("Mojeek") { mojeekHits(query, limit) } },
                "WikipediaEN" to async(Dispatchers.IO) { fetch("WikipediaEN") { wikipediaHits(query, limit, "en") } },
                "StackExchange" to async(Dispatchers.IO) { fetch("StackExchange") { stackExchangeHits(query, limit) } },
                "Bing国际" to async(Dispatchers.IO) { fetch("Bing国际") { bingHits(query, limit, intl = true) } },
                "360" to async(Dispatchers.IO) { fetch("360") { so360Hits(query, limit) } }
            )
            jobs.map { (name, deferred) -> name to deferred.await() }
        }
        val providers = results.filter { it.second.isNotEmpty() }.map { it.first }
        if (providers.isEmpty()) return SearchOutcome.Failed("多源检索均失败")
        val merged = results.flatMap { it.second }
            .filter { it.title.isNotBlank() || it.snippet.isNotBlank() }
            .let { SearchRanking.rank(it, limit) }
        if (merged.isEmpty()) return SearchOutcome.Failed("多源检索无结果")
        Log.i("WebSearchClient", "auto search ok: ${providers.joinToString("/")} · ${merged.size} hits")
        return SearchOutcome.Ok(merged, "自动多源（${providers.joinToString("/")}）")
    }

    /** 单源容错：失败/空结果只记日志，不影响其他源 */
    private fun fetch(name: String, block: () -> List<SearchHit>): List<SearchHit> =
        runCatching { block() }
            .onFailure { Log.w("WebSearchClient", "$name failed: ${it.message}") }
            .onSuccess { if (it.isEmpty()) Log.w("WebSearchClient", "$name empty") }
            .getOrDefault(emptyList())

    // —— 免 Key 源 ——

    /**
     * 必应中国（免 Key，国内可直连）：解析 b_algo 结果块。
     * 作为「自动」模式的主源，解决 Jina / DuckDuckGo 在国内不可达的问题。
     */
    private fun bingHits(query: String, maxResults: Int, intl: Boolean = false): List<SearchHit> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = if (intl) {
            "https://www.bing.com/search?q=$encoded&ensearch=1&setlang=en"
        } else {
            "https://cn.bing.com/search?q=$encoded&setlang=zh-CN&ensearch=0"
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", if (intl) "en-US,en;q=0.9" else "zh-CN,zh;q=0.9")
            .get()
            .build()
        val html = execute(quickClient, request)
        return BING_ITEM.findAll(html).mapNotNull { item ->
            val block = item.value
            val link = BING_LINK.find(block) ?: return@mapNotNull null
            val url = link.groupValues[1]
            val title = stripTags(link.groupValues[2])
            val snippet = BING_SNIPPET.find(block)?.let { stripTags(it.groupValues[1]) }.orEmpty()
            if (title.isBlank() && snippet.isBlank()) null
            else SearchHit(title, url, snippet.take(600))
        }.take(maxResults).toList()
    }

    /** Jina Search（免 Key）：优先按 JSON 解析，失败则按返回的 Markdown 文本块解析 */
    private fun jinaHits(query: String, maxResults: Int): List<SearchHit> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://s.jina.ai/$encoded")
            .header("Accept", "application/json")
            .get()
            .build()
        val text = execute(quickClient, request)
        return parseJinaJson(text)
            .ifEmpty { parseJinaMarkdown(text) }
            .take(maxResults)
    }

    private fun jina(query: String, maxResults: Int): SearchOutcome {
        val hits = jinaHits(query, maxResults)
        return if (hits.isEmpty()) SearchOutcome.Failed("jina 无结果") else SearchOutcome.Ok(hits, "Jina")
    }

    /** DuckDuckGo HTML 版（免 Key）：解析 result__a / result__snippet */
    private fun duckDuckGoHits(query: String, maxResults: Int): List<SearchHit> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://html.duckduckgo.com/html/?q=$encoded")
            .header("User-Agent", UA)
            .get()
            .build()
        val html = execute(quickClient, request)
        val titles = LINK_A.findAll(html).toList()
        val snippets = SNIPPET_A.findAll(html).map { stripTags(it.groupValues[1]) }.toList()
        return titles.mapIndexedNotNull { i, m ->
            val url = decodeDuckUrl(m.groupValues[1])
            val title = stripTags(m.groupValues[2])
            val snippet = snippets.getOrElse(i) { "" }
            if (title.isBlank() && snippet.isBlank()) null
            else SearchHit(title, url, snippet.take(600))
        }.take(maxResults)
    }

    /** 中文/英文维基百科 API（免 Key）：query.search */
    private fun wikipediaHits(query: String, maxResults: Int, lang: String = "zh"): List<SearchHit> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val host = if (lang == "en") "en.wikipedia.org" else "zh.wikipedia.org"
        val request = Request.Builder()
            .url("https://$host/w/api.php?action=query&list=search&srsearch=$encoded&format=json&utf8=1&srlimit=$maxResults")
            .header("User-Agent", UA)
            .get()
            .build()
        val text = execute(quickClient, request)
        val root = json.parseToJsonElement(text).jsonObject
        val arr = root["query"]?.jsonObject?.get("search")?.jsonArray ?: return emptyList()
        return arr.mapNotNull { e ->
            val o = e.jsonObject
            val title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val snippet = stripTags(o["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty())
            if (title.isBlank() && snippet.isBlank()) null
            else SearchHit(title, "https://$host/wiki/" + URLEncoder.encode(title, "UTF-8"), snippet.take(600))
        }.take(maxResults)
    }

    /** Stack Exchange 数学站（免 Key，JSON，filter=withbody 才带正文摘要） */
    private fun stackExchangeHits(query: String, maxResults: Int): List<SearchHit> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url(
                "https://api.stackexchange.com/2.3/search/advanced?order=desc&sort=relevance" +
                    "&q=$encoded&site=math&pagesize=$maxResults&filter=withbody"
            )
            .header("User-Agent", UA)
            .get()
            .build()
        return FreeSearchParsers.stackExchange(execute(quickClient, request), maxResults)
    }

    /** 360 搜索（免 Key，国内直连） */
    private fun so360Hits(query: String, maxResults: Int): List<SearchHit> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://www.so.com/s?q=$encoded")
            .header("User-Agent", UA)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .get()
            .build()
        return FreeSearchParsers.so360(execute(quickClient, request), maxResults)
    }

    /** Mojeek（免 Key）：解析 class="ob" 链接与 class="s" 摘要 */
    private fun mojeekHits(query: String, maxResults: Int): List<SearchHit> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://www.mojeek.com/search?q=$encoded")
            .header("User-Agent", UA)
            .get()
            .build()
        val html = execute(quickClient, request)
        val titles = MOJEEK_LINK.findAll(html).toList()
        val snippets = MOJEEK_SNIPPET.findAll(html).map { stripTags(it.groupValues[1]) }.toList()
        return titles.mapIndexedNotNull { i, m ->
            val url = m.groupValues[1]
            val title = stripTags(m.groupValues[2])
            val snippet = snippets.getOrElse(i) { "" }
            if (title.isBlank() && snippet.isBlank()) null
            else SearchHit(title, url, snippet.take(600))
        }.take(maxResults)
    }

    // —— 付费源 ——

    private fun tavily(query: String, maxResults: Int, key: String): SearchOutcome {
        val body = buildJsonObject {
            put("query", query)
            put("max_results", maxResults)
            put("search_depth", "basic")
        }.toString()
        val text = post("https://api.tavily.com/search", body, key)
        val root = json.parseToJsonElement(text).jsonObject
        val hits = root["results"]?.jsonArray?.mapNotNull { e ->
            val o = e.jsonObject
            val title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val url = o["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val snippet = o["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (title.isBlank() && snippet.isBlank()) null else SearchHit(title, url, snippet.take(600))
        } ?: emptyList()
        return if (hits.isEmpty()) SearchOutcome.Failed("tavily 无结果") else SearchOutcome.Ok(hits, "Tavily")
    }

    private fun bocha(query: String, maxResults: Int, key: String): SearchOutcome {
        val body = buildJsonObject {
            put("query", query)
            put("summary", true)
            put("count", maxResults)
        }.toString()
        val text = post("https://api.bochaai.com/v1/web-search", body, key)
        val root = json.parseToJsonElement(text).jsonObject
        val value = root["data"]?.jsonObject?.get("webPages")?.jsonObject?.get("value")?.jsonArray
            ?: return SearchOutcome.Failed("bocha 返回结构异常")
        val hits = value.mapNotNull { e ->
            val o = e.jsonObject
            val title = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val url = o["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val snippet = o["summary"]?.jsonPrimitive?.contentOrNull
                ?: o["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (title.isBlank() && snippet.isBlank()) null else SearchHit(title, url, snippet.take(600))
        }
        return if (hits.isEmpty()) SearchOutcome.Failed("bocha 无结果") else SearchOutcome.Ok(hits, "博查")
    }

    // —— 解析与网络工具 ——

    private fun parseJinaJson(text: String): List<SearchHit> = runCatching {
        val root = json.parseToJsonElement(text).jsonObject
        val arr = root["data"]?.jsonArray ?: return@runCatching emptyList<SearchHit>()
        arr.mapNotNull { e ->
            val o = e.jsonObject
            val title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val url = o["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val snippet = o["content"]?.jsonPrimitive?.contentOrNull
                ?: o["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (title.isBlank() && snippet.isBlank()) null else SearchHit(title, url, snippet.take(600))
        }
    }.getOrDefault(emptyList())

    private fun parseJinaMarkdown(text: String): List<SearchHit> = text
        .split("\n\n")
        .mapNotNull { block ->
            val title = block.lineSequence().firstOrNull { it.trim().startsWith("Title:") }
                ?.substringAfter("Title:")?.trim().orEmpty()
            val url = block.lineSequence().firstOrNull {
                it.trim().startsWith("URL Source:") || it.trim().startsWith("URL:")
            }?.substringAfter(':')?.trim().orEmpty()
            if (title.isBlank() && url.isBlank()) return@mapNotNull null
            val body = block.substringAfter("Markdown Content:", "").trim().take(600)
            SearchHit(title, url, body)
        }

    private fun execute(http: OkHttpClient, request: Request): String =
        http.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} ${body.take(120)}")
            body
        }

    /** 统一 POST；非 2xx 抛 IOException，调用方 runCatching 转 Failed */
    private fun post(url: String, body: String, key: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $key")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return try {
            execute(client, request)
        } catch (e: IOException) {
            Log.w("WebSearchClient", "search failed: ${e.message}")
            throw e
        }
    }

    private fun stripTags(html: String): String =
        decodeSearchEntities(html.replace(Regex("<[^>]+>"), "")).trim()

    /** DuckDuckGo 跳转链接还原：//duckduckgo.com/l/?uddg=<真实地址> */
    private fun decodeDuckUrl(raw: String): String {
        val encoded = raw.substringAfter("uddg=", "").substringBefore('&')
        if (encoded.isBlank()) return if (raw.startsWith("//")) "https:$raw" else raw
        return runCatching { java.net.URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(raw)
    }

    private companion object {
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
        val LINK_A = Regex("<a[^>]*class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
        val SNIPPET_A = Regex("<a[^>]*class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
        val MOJEEK_LINK = Regex("<a[^>]*class=\"ob\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
        val MOJEEK_SNIPPET = Regex("<p[^>]*class=\"s\"[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
        val BING_ITEM = Regex("<li class=\"b_algo\"[\\s\\S]*?</li>")
        val BING_LINK = Regex("<h2><a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
        val BING_SNIPPET = Regex("<p[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
    }
}

private val SEARCH_HTML_ENTITY = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z][a-zA-Z0-9]+);")

private val SEARCH_NAMED_ENTITIES = mapOf(
    "nbsp" to " ", "ensp" to " ", "emsp" to " ", "thinsp" to " ",
    "amp" to "&", "quot" to "\"", "lt" to "<", "gt" to ">", "apos" to "'",
    "mdash" to "—", "ndash" to "–", "hellip" to "…",
    "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’",
    "middot" to "·", "times" to "×", "divide" to "÷", "deg" to "°",
    "laquo" to "«", "raquo" to "»", "copy" to "©", "reg" to "®", "trade" to "™"
)

/** 0.3.0 真机：Bing 摘要带 `&ensp;` / `&#0183;` / `&amp;`；展示和喂给备课 AI 前统一解码。 */
internal fun decodeSearchEntities(raw: String): String = SEARCH_HTML_ENTITY.replace(raw) { m ->
    val body = m.groupValues[1]
    val codePoint = when {
        body.startsWith("#x", ignoreCase = true) -> body.substring(2).toIntOrNull(16)
        body.startsWith("#") -> body.substring(1).toIntOrNull()
        else -> null
    }
    when {
        codePoint != null && Character.isValidCodePoint(codePoint) ->
            if (Character.isBmpCodePoint(codePoint)) codePoint.toChar().toString()
            else String(Character.toChars(codePoint))
        codePoint != null -> m.value
        else -> SEARCH_NAMED_ENTITIES[body.lowercase()] ?: m.value
    }
}

/** 把检索结果压成提示词片段（去重 + 按权威度排序 + 标注来源等级，限长避免超 token） */
fun List<SearchHit>.toPromptContext(limit: Int = 5): String =
    SearchRanking.rank(this, limit).mapIndexed { i, h ->
        val level = SearchRanking.authorityLabel(SearchRanking.authorityScore(h.url, h.title))
        "${i + 1}. [$level] ${h.title}｜${h.snippet.replace("\n", " ").take(300)}｜${h.url}"
    }.joinToString("\n")
