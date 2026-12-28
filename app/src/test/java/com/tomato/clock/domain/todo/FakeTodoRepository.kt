package com.tomato.clock.domain.todo

import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.TodoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** 内存版 TodoRepository 测试夹具（005 T7；记录写调用供断言） */
class FakeTodoRepository : TodoRepository {

    private val store = MutableStateFlow<List<TodoEntity>>(emptyList())
    private var nextId = 1L

    /** 记录 add 调用的 aiGenerated 标志，按顺序 */
    val addedAiFlags = mutableListOf<Boolean>()

    /** 记录 add 调用的 sortWeight，按顺序 */
    val addedSortWeights = mutableListOf<Double>()

    /** 记录 setSortWeight 调用次数 */
    var setSortWeightCount = 0
        private set

    /** 模拟 002 §3.1 observeAll 的 ORDER BY：sortWeight DESC → priority ASC → startTime 非空在前 → startTime ASC */
    override fun observeTodos(): Flow<List<TodoEntity>> = store.map { list ->
        list.sortedWith(
            compareByDescending<TodoEntity> { it.sortWeight }
                .thenBy { it.priority }
                .thenBy { it.startTime == null }
                .thenBy { it.startTime ?: 0L }
        )
    }

    override suspend fun get(id: Long): TodoEntity? = store.value.firstOrNull { it.id == id }

    override suspend fun getByStatus(status: Int): List<TodoEntity> =
        store.value.filter { it.status == status }

    override suspend fun getByGoal(goalId: Long): List<TodoEntity> =
        store.value.filter { it.goalId == goalId }.sortedBy { it.id }

    override suspend fun addFromChat(
        title: String, estimatedMinutes: Int, startTime: Long?, goalId: Long?, now: Long
    ): Long {
        val id = nextId++
        store.value = store.value + TodoEntity(
            id = id, title = title, subject = "", detail = "", priority = 2,
            estimatedMinutes = estimatedMinutes, startTime = startTime, status = 0,
            aiGenerated = false, sortWeight = 0.0, createdAt = now, updatedAt = now,
            completedAt = null, goalId = goalId, parentId = null, progressPercent = 0
        )
        return id
    }

    override suspend fun setProgress(id: Long, percent: Int, now: Long) {
        store.value = store.value.map {
            if (it.id == id) it.copy(progressPercent = percent.coerceIn(0, 100), updatedAt = now) else it
        }
    }

    override suspend fun getByCompletedRange(dayStart: Long, dayEnd: Long): List<TodoEntity> =
        store.value.filter { it.completedAt != null && it.completedAt in dayStart until dayEnd }

    override suspend fun addSubTodo(parentId: Long, goalId: Long?, title: String, estimatedMinutes: Int, now: Long): Long {
        val id = nextId++
        store.value = store.value + TodoEntity(
            id = id, title = title, subject = "", detail = "", priority = 2,
            estimatedMinutes = estimatedMinutes, startTime = null, status = 0,
            aiGenerated = false, sortWeight = 0.0, createdAt = now, updatedAt = now,
            completedAt = null, goalId = goalId, parentId = parentId, progressPercent = 0
        )
        return id
    }

    override suspend fun add(
        title: String, subject: String, detail: String, priority: Int,
        estimatedMinutes: Int, startTime: Long?, aiGenerated: Boolean,
        sortWeight: Double, now: Long
    ): Long {
        val id = nextId++
        val entity = TodoEntity(
            id = id, title = title, subject = subject, detail = detail,
            priority = priority, estimatedMinutes = estimatedMinutes, startTime = startTime,
            status = 0, aiGenerated = aiGenerated, sortWeight = sortWeight,
            createdAt = now, updatedAt = now, completedAt = null
        )
        store.value = store.value + entity
        addedAiFlags.add(aiGenerated)
        addedSortWeights.add(sortWeight)
        return id
    }

    override suspend fun changeStatus(id: Long, status: Int, now: Long) {
        store.value = store.value.map {
            if (it.id == id) it.copy(
                status = status,
                completedAt = if (status == 2) now else null,
                updatedAt = now
            ) else it
        }
    }

    override suspend fun adjustMinutes(id: Long, minutes: Int, now: Long) {
        store.value = store.value.map {
            if (it.id == id) it.copy(estimatedMinutes = minutes.coerceIn(5, 480), updatedAt = now) else it
        }
    }

    override suspend fun reschedule(id: Long, newStartTime: Long, now: Long) {
        store.value = store.value.map {
            if (it.id == id) it.copy(startTime = newStartTime, updatedAt = now) else it
        }
    }

    override suspend fun setSortWeight(id: Long, sortWeight: Double, now: Long) {
        setSortWeightCount++
        store.value = store.value.map {
            if (it.id == id) it.copy(sortWeight = sortWeight, updatedAt = now) else it
        }
    }

    override suspend fun remove(id: Long) {
        store.value = store.value.filterNot { it.id == id }
    }

    override suspend fun rename(id: Long, title: String, now: Long) {
        store.value = store.value.map {
            if (it.id == id) it.copy(title = title.trim(), updatedAt = now) else it
        }
    }

    override suspend fun expireOverdue(now: Long): Int {
        val before = store.value
        store.value = before.map {
            if (it.status == 0 && it.startTime != null && it.startTime + it.estimatedMinutes * 60000 <= now)
                it.copy(status = 4, updatedAt = now)
            else it
        }
        return store.value.count { it.status == 4 } - before.count { it.status == 4 }
    }

    /** 测试直接注入数据 */
    fun seed(entities: List<TodoEntity>) {
        store.value = entities
        nextId = (entities.maxOfOrNull { it.id } ?: 0L) + 1
    }
}

/** 内存版 SettingsRepository 测试夹具（005 T7） */
class FakeSettingsRepository : SettingsRepository {

    var snapshot = AppSettings()
        private set

    override val settings: Flow<AppSettings> = MutableStateFlow(snapshot).map { it }

    override val aiApiKey: Flow<String?> = MutableStateFlow(null)

    override suspend fun currentSnapshot(): AppSettings = snapshot

    override suspend fun saveAiConfig(baseUrl: String, modelName: String, apiKey: String) {
        snapshot = snapshot.copy(aiBaseUrl = baseUrl, aiModelName = modelName)
    }

    override suspend fun updateApiKey(apiKey: String) = Unit

    override suspend fun clearAiConfig() {
        snapshot = snapshot.copy(aiBaseUrl = "", aiModelName = "", aiEnabled = false)
    }

    override suspend fun setAiEnabled(enabled: Boolean) {
        snapshot = snapshot.copy(aiEnabled = enabled)
    }

    override suspend fun setPomodoroDurations(focusMinutes: Int, breakMinutes: Int) {
        snapshot = snapshot.copy(pomodoroFocusMinutes = focusMinutes, pomodoroBreakMinutes = breakMinutes)
    }

    override suspend fun setDailySummary(auto: Boolean, time: String, fallbackTime: String) {
        snapshot = snapshot.copy(dailySummaryAuto = auto, dailySummaryTime = time, dailySummaryFallbackTime = fallbackTime)
    }

    override suspend fun setReminderEnabled(enabled: Boolean) {
        snapshot = snapshot.copy(reminderEnabled = enabled)
    }

    override suspend fun setFocusOptions(confirmSeconds: Int, capsuleEnabled: Boolean) {
        snapshot = snapshot.copy(focusConfirmSeconds = confirmSeconds, focusCapsuleEnabled = capsuleEnabled)
    }

    override suspend fun markOnboardingDone() {
        snapshot = snapshot.copy(onboardingDone = true)
    }

    override suspend fun markBackupExported(atMillis: Long) {
        snapshot = snapshot.copy(backupLastExportAt = atMillis)
    }

    override suspend fun setTodoSortMode(mode: Int) {
        snapshot = snapshot.copy(todoSortMode = mode.coerceIn(0, 1))
    }

    override suspend fun setFocusAutoCompleteTodo(enabled: Boolean) {
        snapshot = snapshot.copy(focusAutoCompleteTodo = enabled)
    }

    override suspend fun setBudgetAlertDate(date: String) {
        snapshot = snapshot.copy(budgetAlertDate = date)
    }

    override suspend fun setHealthConnectEnabled(enabled: Boolean) {
        snapshot = snapshot.copy(healthConnectEnabled = enabled)
    }

    override suspend fun setHealthAutoAnalyze(enabled: Boolean) {
        snapshot = snapshot.copy(healthAutoAnalyze = enabled)
    }

    override suspend fun setHealthLastAnalyzedDate(date: String) {
        snapshot = snapshot.copy(healthLastAnalyzedDate = date)
    }

    override suspend fun setHealthLastWakeCheck(atMillis: Long) {
        snapshot = snapshot.copy(healthLastWakeCheck = atMillis)
    }

    override val webSearchApiKey: Flow<String?> = MutableStateFlow(null)

    override suspend fun saveWebSearchConfig(provider: String, apiKey: String) {
        snapshot = snapshot.copy(webSearchProvider = provider)
    }

    private val ocrKey = MutableStateFlow<String?>(null)
    override val ocrApiKey: Flow<String?> = ocrKey

    override suspend fun saveOcrConfig(baseUrl: String, model: String, apiKey: String) {
        snapshot = snapshot.copy(ocrBaseUrl = baseUrl.trim(), ocrModel = model.trim())
        ocrKey.value = apiKey.trim().takeIf { it.isNotEmpty() }
    }

    override suspend fun clearOcrConfig() {
        snapshot = snapshot.copy(ocrBaseUrl = "", ocrModel = "")
        ocrKey.value = null
    }

    /** 测试直接预置 */
    fun preset(settings: AppSettings) {
        snapshot = settings
    }
}
