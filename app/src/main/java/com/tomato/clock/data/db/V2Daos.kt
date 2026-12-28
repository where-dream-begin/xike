package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** 宏观目标（020 A2 起使用） */
@Dao
interface GoalDao {
    @Query("SELECT * FROM goals ORDER BY status ASC, createdAt DESC")
    fun observeAll(): Flow<List<GoalEntity>>

    @Query("SELECT * FROM goals WHERE id = :id")
    suspend fun getById(id: Long): GoalEntity?

    @Insert
    suspend fun insert(goal: GoalEntity): Long

    @Update
    suspend fun update(goal: GoalEntity)

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 0.4.18：备份导出/恢复 */
    @Query("SELECT * FROM goals ORDER BY id ASC")
    suspend fun getAll(): List<GoalEntity>

    @Query("DELETE FROM goals")
    suspend fun clearAll()
}

/** 三层记忆消息（021 B1） */
@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages WHERE scopeType = :scopeType AND scopeId = :scopeId ORDER BY id ASC LIMIT :limit")
    fun observe(scopeType: Int, scopeId: Long, limit: Int): Flow<List<ChatMessageEntity>>

    @Insert
    suspend fun insert(message: ChatMessageEntity): Long

    @Query("SELECT COUNT(*) FROM chat_messages WHERE scopeType = :scopeType AND scopeId = :scopeId AND compressed = 0")
    suspend fun countUncompressed(scopeType: Int, scopeId: Long): Int

    @Query("UPDATE chat_messages SET compressed = 1 WHERE scopeType = :scopeType AND scopeId = :scopeId AND id < :beforeId")
    suspend fun markCompressed(scopeType: Int, scopeId: Long, beforeId: Long)

    /** 对话回退：删除 fromId 起（含本条）的全部消息 */
    @Query("DELETE FROM chat_messages WHERE scopeType = :scopeType AND scopeId = :scopeId AND id >= :fromId")
    suspend fun deleteFrom(scopeType: Int, scopeId: Long, fromId: Long)

    /** 终端工具卡状态流转（planning → running → 结果）原地更新 content JSON */
    @Query("UPDATE chat_messages SET content = :content WHERE id = :id")
    suspend fun updateContent(id: Long, content: String)

    /** 0.2.17：单气泡 Agent 轨迹——本条 assistant 消息触发的工具调用记录 */
    @Query("UPDATE chat_messages SET toolTrace = :trace WHERE id = :id")
    suspend fun updateToolTrace(id: Long, trace: String)

    /** 0.4.7：写入讲题/播客的「再听一次」动作与结果快照 JSON */
    @Query("UPDATE chat_messages SET replayKind = :kind, replayPayload = :payload WHERE id = :id")
    suspend fun updateReplay(id: Long, kind: String, payload: String)

    /** 0.4.18：备份导出/恢复 */
    @Query("SELECT * FROM chat_messages ORDER BY id ASC")
    suspend fun getAll(): List<ChatMessageEntity>

    @Query("DELETE FROM chat_messages")
    suspend fun clearAll()
}

/** 压缩态（同 scopeKey 覆盖） */
@Dao
interface ChatSummaryDao {
    @Query("SELECT * FROM chat_summaries WHERE scopeKey = :scopeKey")
    fun observe(scopeKey: String): Flow<ChatSummaryEntity?>

    @Query("SELECT * FROM chat_summaries WHERE scopeKey = :scopeKey")
    suspend fun get(scopeKey: String): ChatSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(summary: ChatSummaryEntity)

    /** 0.4.18：备份导出/恢复 */
    @Query("SELECT * FROM chat_summaries ORDER BY scopeKey ASC")
    suspend fun getAll(): List<ChatSummaryEntity>

    @Query("DELETE FROM chat_summaries")
    suspend fun clearAll()
}

/** 用户画像单行（022） */
@Dao
interface UserStateDao {
    @Query("SELECT * FROM user_state WHERE id = 1")
    fun observe(): Flow<UserStateEntity?>

    @Query("SELECT * FROM user_state WHERE id = 1")
    suspend fun get(): UserStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: UserStateEntity)

    /** 0.4.18：备份恢复前清空 */
    @Query("DELETE FROM user_state")
    suspend fun clearAll()
}

/** Termux 命令审计（024 F2） */
@Dao
interface CmdAuditDao {
    @Query("SELECT * FROM cmd_audit ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<CmdAuditEntity>>

    @Insert
    suspend fun insert(audit: CmdAuditEntity): Long
}