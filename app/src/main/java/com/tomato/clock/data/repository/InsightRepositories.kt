package com.tomato.clock.data.repository

import com.tomato.clock.ai.web.SearchHit
import com.tomato.clock.data.db.AiUsageDao
import com.tomato.clock.data.db.AiUsageEntity
import com.tomato.clock.data.db.SearchCacheDao
import com.tomato.clock.data.db.SearchCacheEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** 检索缓存默认 TTL：7 天 */
const val SEARCH_CACHE_TTL_MS = 7L * 86_400_000L

/**
 * 2026-12-27 v9 检索缓存仓储：
 * 同一知识点在不同目标间复用检索结果，默认 7 天过期，省 token 也省多源并行的等待。
 */
interface SearchCacheRepository {
    /** 命中且未过期时返回（hits, provider） */
    suspend fun get(query: String, now: Long, ttlMs: Long = SEARCH_CACHE_TTL_MS): Pair<List<SearchHit>, String>?
    suspend fun put(query: String, hits: List<SearchHit>, provider: String, now: Long)
    suspend fun prune(now: Long, ttlMs: Long = SEARCH_CACHE_TTL_MS)
    suspend fun clear()
}

class SearchCacheRepositoryImpl(private val dao: SearchCacheDao) : SearchCacheRepository {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun get(query: String, now: Long, ttlMs: Long): Pair<List<SearchHit>, String>? {
        val key = keyOf(query)
        val row = runCatching { dao.get(key) }.getOrNull() ?: return null
        if (row.hitsCount <= 0 || now - row.updatedAt > ttlMs) return null
        val hits = decode(row.payload)
        if (hits.isEmpty()) return null
        return hits to row.provider
    }

    override suspend fun put(query: String, hits: List<SearchHit>, provider: String, now: Long) {
        if (hits.isEmpty()) return
        runCatching {
            dao.put(
                SearchCacheEntity(
                    queryKey = keyOf(query),
                    payload = encode(hits),
                    provider = provider.take(120),
                    hitsCount = hits.size,
                    updatedAt = now
                )
            )
        }
    }

    override suspend fun prune(now: Long, ttlMs: Long) {
        runCatching { dao.deleteOlderThan(now - ttlMs) }
    }

    override suspend fun clear() = dao.clearAll()

    private fun keyOf(query: String): String =
        query.trim().lowercase().replace(Regex("""\s+"""), " ")

    private fun encode(hits: List<SearchHit>): String = buildJsonArray {
        hits.forEach { h ->
            add(buildJsonObject {
                put("title", h.title)
                put("url", h.url)
                put("snippet", h.snippet)
            })
        }
    }.toString()

    private fun decode(payload: String): List<SearchHit> = runCatching {
        json.parseToJsonElement(payload).jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            SearchHit(
                title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                url = o["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                snippet = o["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }
    }.getOrDefault(emptyList())
}

/** AI 用量汇总（纯数据，供面板直接展示） */
data class AiUsageSummary(
    val calls: Int,
    val promptTokens: Int,
    val completionTokens: Int
) {
    val totalTokens: Int get() = promptTokens + completionTokens
}

/** 2026-12-27 v9 AI 用量仓储：记录每次调用的 token，避免用户对 AI 依赖度无感知 */
interface AiUsageRepository {
    suspend fun record(model: String, promptTokens: Int, completionTokens: Int, ok: Boolean, now: Long)
    fun observeSince(since: Long): Flow<List<AiUsageEntity>>
    suspend fun getSince(since: Long): List<AiUsageEntity>
    suspend fun clear()
}

class AiUsageRepositoryImpl(private val dao: AiUsageDao) : AiUsageRepository {

    override suspend fun record(model: String, promptTokens: Int, completionTokens: Int, ok: Boolean, now: Long) {
        runCatching {
            dao.insert(
                AiUsageEntity(
                    at = now,
                    model = model.take(80),
                    promptTokens = promptTokens.coerceAtLeast(0),
                    completionTokens = completionTokens.coerceAtLeast(0),
                    ok = ok
                )
            )
        }
    }

    override fun observeSince(since: Long): Flow<List<AiUsageEntity>> = dao.observeSince(since)

    override suspend fun getSince(since: Long): List<AiUsageEntity> = dao.getSince(since)

    override suspend fun clear() = dao.clearAll()

    companion object {
        /** 纯函数汇总，便于单测 */
        fun summarize(list: List<AiUsageEntity>): AiUsageSummary = AiUsageSummary(
            calls = list.size,
            promptTokens = list.sumOf { it.promptTokens },
            completionTokens = list.sumOf { it.completionTokens }
        )
    }
}
