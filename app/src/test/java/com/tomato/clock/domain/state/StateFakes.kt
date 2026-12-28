package com.tomato.clock.domain.state

import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.UserStateEntity
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.UserStateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** 022 T6 测试夹具：内存版 UserStateRepository */
class FakeUserStateRepository : UserStateRepository {
    var saved: UserStateEntity? = null
    val saves = mutableListOf<Pair<String, Long>>()

    override fun observe(): Flow<UserStateEntity?> = flowOf(saved)

    override suspend fun get(): UserStateEntity? = saved

    override suspend fun save(stateJson: String, now: Long) {
        saved = UserStateEntity(id = 1, stateJson = stateJson, updatedAt = now)
        saves.add(stateJson to now)
    }

    fun parsed(): UserStateJson = UserStateJson.parseOrNull(saved!!.stateJson)!!
}

/** 022 T6 测试夹具：内存版 PomodoroRepository（仅状态更新用到的范围查询） */
class FakeStatePomodoroRepository : PomodoroRepository {
    private val store = MutableStateFlow<List<PomodoroSessionEntity>>(emptyList())
    private var nextId = 1L

    fun seed(sessions: List<PomodoroSessionEntity>) { store.value = sessions }

    override fun observeSessions(): Flow<List<PomodoroSessionEntity>> = store

    override fun observeSessionsInRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>> =
        store.map { list -> list.filter { it.startedAt in dayStart until dayEnd } }

    override suspend fun get(id: Long): PomodoroSessionEntity? = store.value.firstOrNull { it.id == id }

    override suspend fun getOngoing(): PomodoroSessionEntity? = store.value.firstOrNull { it.endedAt == null }

    override suspend fun start(todoId: Long?, plannedMinutes: Int, startedAt: Long): Long = nextId++

    override suspend fun finish(id: Long, endedAt: Long, completed: Boolean) = Unit

    override suspend fun closeStaleSessions() = Unit
}
