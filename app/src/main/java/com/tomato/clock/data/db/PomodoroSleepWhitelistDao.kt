package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PomodoroDao {
    @Query("SELECT * FROM pomodoro_sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<PomodoroSessionEntity>>

    @Query("SELECT * FROM pomodoro_sessions WHERE startedAt >= :dayStart AND startedAt < :dayEnd")
    fun observeByRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>>

    @Query("SELECT * FROM pomodoro_sessions WHERE id = :id")
    suspend fun getById(id: Long): PomodoroSessionEntity?

    /** 2026-12-27 v9：某待办下的番茄会话（用于「实际专注 vs 预估」客观校准） */
    @Query("SELECT * FROM pomodoro_sessions WHERE todoId = :todoId ORDER BY startedAt DESC")
    suspend fun getByTodo(todoId: Long): List<PomodoroSessionEntity>

    @Query("SELECT * FROM pomodoro_sessions WHERE endedAt IS NULL LIMIT 1")
    suspend fun getOngoing(): PomodoroSessionEntity?

    @Insert
    suspend fun insert(session: PomodoroSessionEntity): Long

    @Update
    suspend fun update(session: PomodoroSessionEntity)

    /** 进程被杀后的脏数据清理：endedAt 固定为 startedAt（真实专注截止点），杜绝误传当前时间导致统计失真 */
    @Query("UPDATE pomodoro_sessions SET completed = 0, endedAt = startedAt WHERE endedAt IS NULL")
    suspend fun closeStale()

    /** 0.4.37：专注不足 1 分钟提前结束——直接删除会话，不计入任何统计 */
    @Query("DELETE FROM pomodoro_sessions WHERE id = :id")
    suspend fun deleteById(id: Long)

    // 018 T2 契约扩展：备份导出/恢复
    @Query("SELECT * FROM pomodoro_sessions")
    suspend fun getAll(): List<PomodoroSessionEntity>

    @Query("DELETE FROM pomodoro_sessions")
    suspend fun clearAll()
}

@Dao
interface SleepDao {
    @Insert
    suspend fun insert(log: SleepLogEntity): Long

    @Update
    suspend fun update(log: SleepLogEntity)

    @Query("SELECT * FROM sleep_logs WHERE id = :id")
    suspend fun getById(id: Long): SleepLogEntity?

    @Query("SELECT * FROM sleep_logs WHERE wakeAt IS NULL ORDER BY sleepAt DESC LIMIT 1")
    suspend fun getOpen(): SleepLogEntity?

    @Query("SELECT * FROM sleep_logs ORDER BY sleepAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<SleepLogEntity>>

    // 018 T2 契约扩展：备份导出/恢复
    @Query("SELECT * FROM sleep_logs")
    suspend fun getAll(): List<SleepLogEntity>

    @Query("DELETE FROM sleep_logs")
    suspend fun clearAll()
}

@Dao
interface WhitelistDao {
    @Upsert
    suspend fun upsert(app: WhitelistAppEntity)

    @Query("SELECT * FROM whitelist_apps ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<WhitelistAppEntity>>

    @Query("SELECT * FROM whitelist_apps")
    suspend fun getAll(): List<WhitelistAppEntity>

    @Query("SELECT * FROM whitelist_apps WHERE packageName = :packageName")
    suspend fun getByPackage(packageName: String): WhitelistAppEntity?

    @Query("DELETE FROM whitelist_apps WHERE packageName = :packageName")
    suspend fun deleteByPackage(packageName: String)

    // 018 T2 契约扩展：恢复前清空
    @Query("DELETE FROM whitelist_apps")
    suspend fun clearAll()
}
