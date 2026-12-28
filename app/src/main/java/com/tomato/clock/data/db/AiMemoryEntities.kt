package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update

/**
 * 2026-12-27 0.2.11 长期记忆：
 * AI 管家把用户偏好、复盘结论等写入本表，下次对话可按关键词检索，
 * 避免每次都从零理解用户。scopeType/scopeId 与对话层级一致（全管家 / 目标 / 待办）。
 */
@Entity(
    tableName = "ai_memories",
    indices = [
        Index("scopeType", "scopeId"),
        Index("key"),
        Index("updatedAt")
    ]
)
data class AiMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scopeType: Int,
    val scopeId: Long,
    val key: String,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Dao
interface AiMemoryDao {

    @Query("SELECT * FROM ai_memories WHERE scopeType = :scopeType AND scopeId = :scopeId AND `key` = :key LIMIT 1")
    suspend fun find(scopeType: Int, scopeId: Long, key: String): AiMemoryEntity?

    @Insert
    suspend fun insert(entity: AiMemoryEntity): Long

    @Update
    suspend fun update(entity: AiMemoryEntity)

    @Query(
        "SELECT * FROM ai_memories WHERE scopeType = :scopeType AND scopeId = :scopeId " +
            "AND (`key` LIKE '%' || :query || '%' OR content LIKE '%' || :query || '%') " +
            "ORDER BY updatedAt DESC LIMIT :limit"
    )
    suspend fun search(scopeType: Int, scopeId: Long, query: String, limit: Int): List<AiMemoryEntity>

    @Query(
        "SELECT * FROM ai_memories WHERE scopeType = :scopeType AND scopeId = :scopeId " +
            "ORDER BY updatedAt DESC LIMIT :limit"
    )
    suspend fun recent(scopeType: Int, scopeId: Long, limit: Int): List<AiMemoryEntity>

    @Query("SELECT * FROM ai_memories ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun recentAll(limit: Int): List<AiMemoryEntity>

    /** 0.4.18：备份导出（全量，不受 recent 条数限制） */
    @Query("SELECT * FROM ai_memories ORDER BY id ASC")
    suspend fun getAll(): List<AiMemoryEntity>

    @Query("DELETE FROM ai_memories")
    suspend fun clearAll()
}
