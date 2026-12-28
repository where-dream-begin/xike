package com.tomato.clock.ai.web

import com.tomato.clock.data.repository.SearchCacheRepository

/**
 * 2026-12-27 v9 检索缓存装饰器：
 * 同一知识点跨目标复用时直接命中缓存（默认 7 天），省 token 也省多源并行的 8 秒等待。
 */
class CachedWebSearchClient(
    private val delegate: WebSearchClient,
    private val cache: SearchCacheRepository,
    private val now: () -> Long = { System.currentTimeMillis() }
) : WebSearchClient {

    override suspend fun isConfigured(): Boolean = delegate.isConfigured()

    override suspend fun search(query: String, maxResults: Int): SearchOutcome {
        val nowMs = now()
        runCatching { cache.prune(nowMs) }
        cache.get(query, nowMs)?.let { (hits, provider) ->
            if (hits.isNotEmpty()) return SearchOutcome.Ok(hits, "$provider · 缓存命中")
        }
        val result = delegate.search(query, maxResults)
        if (result is SearchOutcome.Ok && result.hits.isNotEmpty()) {
            runCatching { cache.put(query, result.hits, result.provider, nowMs) }
        }
        return result
    }
}
