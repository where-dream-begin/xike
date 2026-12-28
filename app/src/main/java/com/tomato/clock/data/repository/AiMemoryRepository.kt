package com.tomato.clock.data.repository

import com.tomato.clock.data.db.AiMemoryDao
import com.tomato.clock.data.db.AiMemoryEntity

/**
 * 2026-12-27 0.2.11 长期记忆仓储：
 * - save：同 key 覆盖（用户偏好会更新，不做追加堆积）；
 * - search：key 或 content 关键词模糊匹配，供 AI 规划前检索。
 */
interface AiMemoryRepository {
    /** 返回 true 表示覆盖了已有 key */
    suspend fun save(scopeType: Int, scopeId: Long, key: String, content: String, now: Long): Boolean

    suspend fun search(scopeType: Int, scopeId: Long, query: String, limit: Int = 5): List<AiMemoryEntity>

    suspend fun recent(scopeType: Int, scopeId: Long, limit: Int = 10): List<AiMemoryEntity>

    /** 0.4.12：跨全部 scope 的长期记忆（供用户画像统计 / 回忆建模；默认空实现兼容旧测试替身） */
    suspend fun all(limit: Int = 500): List<AiMemoryEntity> = emptyList()

    suspend fun clear()
}

class AiMemoryRepositoryImpl(private val dao: AiMemoryDao) : AiMemoryRepository {

    override suspend fun save(scopeType: Int, scopeId: Long, key: String, content: String, now: Long): Boolean {
        val safeKey = normalizeKey(key, content)
        val safeContent = content.trim().take(1000)
        val existing = dao.find(scopeType, scopeId, safeKey)
        return if (existing != null) {
            dao.update(existing.copy(content = safeContent, updatedAt = now))
            true
        } else {
            dao.insert(
                AiMemoryEntity(
                    scopeType = scopeType,
                    scopeId = scopeId,
                    key = safeKey,
                    content = safeContent,
                    createdAt = now,
                    updatedAt = now
                )
            )
            false
        }
    }

    override suspend fun search(scopeType: Int, scopeId: Long, query: String, limit: Int): List<AiMemoryEntity> {
        val q = query.trim()
        return if (q.isEmpty()) dao.recent(scopeType, scopeId, limit)
        else dao.search(scopeType, scopeId, q, limit)
    }

    override suspend fun recent(scopeType: Int, scopeId: Long, limit: Int): List<AiMemoryEntity> =
        dao.recent(scopeType, scopeId, limit)

    override suspend fun all(limit: Int): List<AiMemoryEntity> = dao.recentAll(limit)

    override suspend fun clear() = dao.clearAll()

    companion object {
        /** key 归一化：去空白、限长；空 key 用正文前 20 字兜底 */
        fun normalizeKey(key: String, content: String): String {
            val trimmed = key.trim()
            if (trimmed.isNotEmpty()) return trimmed.take(80)
            return content.trim().take(20).ifBlank { "记忆" }
        }
    }
}
