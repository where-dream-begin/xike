package com.tomato.clock.data.repository

import com.tomato.clock.data.db.*
import kotlinx.coroutines.flow.Flow

interface PomodoroRepository {
    fun observeSessions(): Flow<List<PomodoroSessionEntity>>
    fun observeSessionsInRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>>
    suspend fun get(id: Long): PomodoroSessionEntity?
    suspend fun getOngoing(): PomodoroSessionEntity?
    /** 2026-12-27 v9：某待办的番茄会话（客观时长校准用）；默认空实现便于既有测试替身 */
    suspend fun sessionsForTodo(todoId: Long): List<PomodoroSessionEntity> = emptyList()
    suspend fun start(todoId: Long?, plannedMinutes: Int, startedAt: Long): Long
    suspend fun finish(id: Long, endedAt: Long, completed: Boolean)
    /** 0.4.4：本轮专注中途修改时长后，同步会话行里的计划分钟 */
    suspend fun updatePlannedMinutes(id: Long, minutes: Int) {}
    suspend fun closeStaleSessions()
    /** 0.4.37：丢弃一条会话（专注不足 1 分钟提前结束，不计入计时与统计） */
    suspend fun discard(id: Long) {}
}

class PomodoroRepositoryImpl(private val dao: PomodoroDao) : PomodoroRepository {

    override fun observeSessions(): Flow<List<PomodoroSessionEntity>> = dao.observeAll()

    override fun observeSessionsInRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>> =
        dao.observeByRange(dayStart, dayEnd)

    override suspend fun get(id: Long): PomodoroSessionEntity? = dao.getById(id)

    override suspend fun getOngoing(): PomodoroSessionEntity? = dao.getOngoing()

    override suspend fun sessionsForTodo(todoId: Long): List<PomodoroSessionEntity> = dao.getByTodo(todoId)

    override suspend fun start(todoId: Long?, plannedMinutes: Int, startedAt: Long): Long =
        dao.insert(
            PomodoroSessionEntity(
                todoId = todoId, startedAt = startedAt, endedAt = null,
                plannedMinutes = plannedMinutes, completed = false
            )
        )

    override suspend fun finish(id: Long, endedAt: Long, completed: Boolean) {
        val entity = dao.getById(id) ?: return
        dao.update(entity.copy(endedAt = endedAt, completed = completed))
    }

    override suspend fun updatePlannedMinutes(id: Long, minutes: Int) {
        val entity = dao.getById(id) ?: return
        dao.update(entity.copy(plannedMinutes = minutes.coerceIn(1, 480)))
    }

    override suspend fun closeStaleSessions() = dao.closeStale()

    override suspend fun discard(id: Long) = dao.deleteById(id)
}

interface SleepRepository {
    suspend fun punchSleep(sleepAt: Long): Long
    /** 返回 false = 当前无未闭合的入睡记录 */
    suspend fun punchWake(wakeAt: Long, quality: Int): Boolean
    suspend fun getOpenLog(): SleepLogEntity?
    fun observeRecent(limit: Int): Flow<List<SleepLogEntity>>

    /**
     * 外部数据源（Health Connect / Gadgetbridge）写入一条已闭合睡眠记录。
     * 若同一天已有相近入睡时刻的记录则跳过，返回 false（幂等，避免重复导入）。
     */
    suspend fun upsertExternal(sleepAt: Long, wakeAt: Long, quality: Int): Boolean
}

class SleepRepositoryImpl(private val dao: SleepDao) : SleepRepository {

    override suspend fun punchSleep(sleepAt: Long): Long =
        dao.insert(SleepLogEntity(sleepAt = sleepAt, wakeAt = null, quality = 3))

    override suspend fun punchWake(wakeAt: Long, quality: Int): Boolean {
        val log = dao.getOpen() ?: return false
        dao.update(log.copy(wakeAt = wakeAt, quality = quality))
        return true
    }

    override suspend fun getOpenLog(): SleepLogEntity? = dao.getOpen()

    override suspend fun upsertExternal(sleepAt: Long, wakeAt: Long, quality: Int): Boolean {
        if (wakeAt <= sleepAt) return false
        val duplicate = dao.getAll().any { existing ->
            existing.wakeAt != null && kotlin.math.abs(existing.sleepAt - sleepAt) < 6 * 3_600_000L
        }
        if (duplicate) return false
        dao.insert(SleepLogEntity(sleepAt = sleepAt, wakeAt = wakeAt, quality = quality.coerceIn(1, 5)))
        return true
    }

    override fun observeRecent(limit: Int): Flow<List<SleepLogEntity>> = dao.observeRecent(limit)
}

interface WhitelistRepository {
    fun observeAll(): Flow<List<WhitelistAppEntity>>
    suspend fun getAll(): List<WhitelistAppEntity>
    suspend fun getByPackage(packageName: String): WhitelistAppEntity?
    suspend fun addOrMoveToTop(packageName: String, label: String, taskTypeHint: String,
                               autoAdded: Boolean, now: Long)
    suspend fun remove(packageName: String)
}

class WhitelistRepositoryImpl(private val dao: WhitelistDao) : WhitelistRepository {

    override fun observeAll(): Flow<List<WhitelistAppEntity>> = dao.observeAll()

    override suspend fun getAll(): List<WhitelistAppEntity> = dao.getAll()

    override suspend fun getByPackage(packageName: String): WhitelistAppEntity? =
        dao.getByPackage(packageName)

    override suspend fun addOrMoveToTop(packageName: String, label: String, taskTypeHint: String,
                                        autoAdded: Boolean, now: Long) {
        dao.upsert(WhitelistAppEntity(packageName, label, taskTypeHint, autoAdded, now))
    }

    override suspend fun remove(packageName: String) = dao.deleteByPackage(packageName)
}
