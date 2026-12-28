package com.tomato.clock.data.repository

import com.tomato.clock.data.db.CmdAuditDao
import com.tomato.clock.data.db.CmdAuditEntity
import kotlinx.coroutines.flow.Flow

/** 024 §3.1：Termux 命令审计读写（cmd_audit 不入备份） */
interface CmdAuditRepository {
    fun observeRecent(limit: Int): Flow<List<CmdAuditEntity>>
    suspend fun record(
        command: String, riskLevel: Int, executed: Boolean,
        success: Boolean?, durationMs: Long?, now: Long
    ): Long
}

class CmdAuditRepositoryImpl(private val dao: CmdAuditDao) : CmdAuditRepository {
    override fun observeRecent(limit: Int): Flow<List<CmdAuditEntity>> = dao.observeRecent(limit)
    override suspend fun record(
        command: String, riskLevel: Int, executed: Boolean,
        success: Boolean?, durationMs: Long?, now: Long
    ): Long = dao.insert(
        CmdAuditEntity(
            command = command, riskLevel = riskLevel, executed = executed,
            success = success, durationMs = durationMs, createdAt = now
        )
    )
}
