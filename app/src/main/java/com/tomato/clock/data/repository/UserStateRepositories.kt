package com.tomato.clock.data.repository

import com.tomato.clock.data.db.UserStateDao
import com.tomato.clock.data.db.UserStateEntity
import kotlinx.coroutines.flow.Flow

/** 022 §3.2：用户画像单行存取（id 恒 1） */
interface UserStateRepository {
    fun observe(): Flow<UserStateEntity?>
    /** null=从未写过（首次由 StateUpdater 建空画像） */
    suspend fun get(): UserStateEntity?
    suspend fun save(stateJson: String, now: Long)
}

class UserStateRepositoryImpl(private val dao: UserStateDao) : UserStateRepository {
    override fun observe(): Flow<UserStateEntity?> = dao.observe()
    override suspend fun get(): UserStateEntity? = dao.get()
    override suspend fun save(stateJson: String, now: Long) {
        dao.upsert(UserStateEntity(id = 1, stateJson = stateJson, updatedAt = now))
    }
}
