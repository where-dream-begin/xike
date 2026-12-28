package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 2026-12-27 v9 检索缓存：
 * 同一知识点跨目标复用时直接命中缓存，省 token 也省多源并行的等待（8s 超时）。
 * queryKey = 归一化后的 query；TTL 由调用方判断（默认 7 天）。
 */
@Entity(tableName = "search_cache")
data class SearchCacheEntity(
    @PrimaryKey val queryKey: String,
    val payload: String,
    val provider: String,
    val hitsCount: Int,
    val updatedAt: Long
)

/** 2026-12-27 v9 AI 用量：每次调用记录 token，供成本面板展示 */
@Entity(tableName = "ai_usage", indices = [Index("at")])
data class AiUsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val model: String,
    val promptTokens: Int,
    val completionTokens: Int,
    val ok: Boolean
)

@Dao
interface SearchCacheDao {

    @Query("SELECT * FROM search_cache WHERE queryKey = :queryKey")
    suspend fun get(queryKey: String): SearchCacheEntity?

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun put(entry: SearchCacheEntity)

    @Query("DELETE FROM search_cache WHERE updatedAt < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)

    @Query("DELETE FROM search_cache")
    suspend fun clearAll()
}

@Dao
interface AiUsageDao {

    @Insert
    suspend fun insert(usage: AiUsageEntity)

    @Query("SELECT * FROM ai_usage WHERE at >= :since ORDER BY at DESC LIMIT 2000")
    fun observeSince(since: Long): Flow<List<AiUsageEntity>>

    @Query("SELECT * FROM ai_usage WHERE at >= :since ORDER BY at DESC LIMIT 2000")
    suspend fun getSince(since: Long): List<AiUsageEntity>

    @Query("DELETE FROM ai_usage")
    suspend fun clearAll()
}
