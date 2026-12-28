package com.tomato.clock.data.repository

import com.tomato.clock.data.db.ChatDao
import com.tomato.clock.data.db.ChatMessageEntity
import com.tomato.clock.data.db.ChatSummaryDao
import com.tomato.clock.data.db.ChatSummaryEntity
import kotlinx.coroutines.flow.Flow

/** 021 §3.1：三层记忆 scope 常量（0=用户级总管家 1=目标级 2=待办级） */
object ChatScope {
    const val USER = 0
    const val GOAL = 1
    const val TODO = 2
    /** 融合升级：学科级 AI（scopeId = subjectId(subjectName)） */
    const val SUBJECT = 3
    /** 2026-12-27：健康 AI（scopeId 固定 0；上下文来自 Health Connect 快照与睡眠记录） */
    const val HEALTH = 4
    /** 0.4.6：预算 AI（独立对话；scopeId 固定 0） */
    const val BUDGET = 5

    fun subjectId(name: String): Long = name.trim().lowercase().hashCode().toLong()
}

/** 021 §3.1 ChatRepository：chat_messages / chat_summaries 读写（002 授权） */
interface ChatRepository {
    fun observeMessages(scopeType: Int, scopeId: Long, limit: Int): Flow<List<ChatMessageEntity>>
    suspend fun append(
        scopeType: Int, scopeId: Long, role: Int, content: String, now: Long,
        reasoning: String = "",
        completionTokens: Int = 0,
        reasoningTokens: Int = 0
    ): Long

    /** 对话回退：删除 [fromId] 起（含）的消息 */
    suspend fun deleteFrom(scopeType: Int, scopeId: Long, fromId: Long)
    /** 终端工具卡状态原地更新（默认 no-op，旧测试 fake 无需改签名） */
    suspend fun updateContent(id: Long, content: String) {}
    /** 0.2.17：assistant 消息的 Agent 工具调用轨迹（默认 no-op） */
    suspend fun updateToolTrace(id: Long, trace: String) {}
    /** 0.4.7：讲题/播客结果消息的再听一次快照（默认 no-op） */
    suspend fun updateReplay(id: Long, kind: String, payload: String) {}
    suspend fun getSummary(scopeKey: String): ChatSummaryEntity?
    suspend fun putSummary(scopeKey: String, stateJson: String, now: Long)
    suspend fun uncompressedCount(scopeType: Int, scopeId: Long): Int
    suspend fun markCompressed(scopeType: Int, scopeId: Long, beforeId: Long)
    /** "user:0" / "goal:{id}" / "todo:{id}" */
    fun scopeKey(scopeType: Int, scopeId: Long): String
}

class ChatRepositoryImpl(
    private val chatDao: ChatDao,
    private val chatSummaryDao: ChatSummaryDao
) : ChatRepository {

    override fun observeMessages(scopeType: Int, scopeId: Long, limit: Int): Flow<List<ChatMessageEntity>> =
        chatDao.observe(scopeType, scopeId, limit)

    override suspend fun append(
        scopeType: Int, scopeId: Long, role: Int, content: String, now: Long, reasoning: String,
        completionTokens: Int, reasoningTokens: Int
    ): Long = chatDao.insert(
        ChatMessageEntity(
            scopeType = scopeType, scopeId = scopeId, role = role,
            content = content, compressed = false, createdAt = now, reasoning = reasoning,
            completionTokens = completionTokens, reasoningTokens = reasoningTokens
        )
    )

    override suspend fun deleteFrom(scopeType: Int, scopeId: Long, fromId: Long) {
        chatDao.deleteFrom(scopeType, scopeId, fromId)
    }

    override suspend fun updateContent(id: Long, content: String) {
        chatDao.updateContent(id, content)
    }

    override suspend fun updateToolTrace(id: Long, trace: String) {
        chatDao.updateToolTrace(id, trace)
    }

    override suspend fun updateReplay(id: Long, kind: String, payload: String) {
        chatDao.updateReplay(id, kind, payload)
    }

    override suspend fun getSummary(scopeKey: String): ChatSummaryEntity? =
        chatSummaryDao.get(scopeKey)

    override suspend fun putSummary(scopeKey: String, stateJson: String, now: Long) {
        chatSummaryDao.upsert(ChatSummaryEntity(scopeKey = scopeKey, stateJson = stateJson, updatedAt = now))
    }

    override suspend fun uncompressedCount(scopeType: Int, scopeId: Long): Int =
        chatDao.countUncompressed(scopeType, scopeId)

    override suspend fun markCompressed(scopeType: Int, scopeId: Long, beforeId: Long) {
        chatDao.markCompressed(scopeType, scopeId, beforeId)
    }

    override fun scopeKey(scopeType: Int, scopeId: Long): String = when (scopeType) {
        ChatScope.USER -> "user:0"
        ChatScope.GOAL -> "goal:$scopeId"
        ChatScope.TODO -> "todo:$scopeId"
        ChatScope.HEALTH -> "health:0"
        ChatScope.BUDGET -> "budget:0"
        else -> "$scopeType:$scopeId"
    }
}