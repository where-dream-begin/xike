package com.tomato.clock.service.health

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 健康数据快照（2026-12-27）：Health Connect 轮询结果，供健康页卡片与健康 AI 使用 */
data class HealthSnapshot(
    val steps: Long? = null,
    val caloriesKcal: Double? = null,
    val heartAverage: Int? = null,
    val heartLatest: Int? = null,
    val heartMax: Int? = null,
    val sleepAt: Long? = null,
    val wakeAt: Long? = null,
    val updatedAt: Long = 0L
) {
    val hasAny: Boolean
        get() = steps != null || caloriesKcal != null || heartAverage != null || sleepAt != null

    fun sleepMinutes(): Long? = if (sleepAt != null && wakeAt != null) (wakeAt - sleepAt) / 60_000L else null
}

internal val Context.healthSnapshotDataStore: DataStore<Preferences>
    by preferencesDataStore(name = "tomato_health_snapshot")

/**
 * 快照存储：单独一个 DataStore 文件，避免与设置（含 API Key）混写；
 * 清理数据时也不影响已授权状态与 AI 配置。
 */
class HealthSnapshotStore(private val context: Context) {

    val snapshot: Flow<HealthSnapshot> = context.healthSnapshotDataStore.data.map { p ->
        HealthSnapshot(
            steps = p[STEPS],
            caloriesKcal = p[CALORIES],
            heartAverage = p[HEART_AVG],
            heartLatest = p[HEART_LATEST],
            heartMax = p[HEART_MAX],
            sleepAt = p[SLEEP_AT],
            wakeAt = p[WAKE_AT],
            updatedAt = p[UPDATED_AT] ?: 0L
        )
    }

    suspend fun save(snapshot: HealthSnapshot) {
        context.healthSnapshotDataStore.edit { p ->
            snapshot.steps?.let { p[STEPS] = it }
            snapshot.caloriesKcal?.let { p[CALORIES] = it }
            snapshot.heartAverage?.let { p[HEART_AVG] = it }
            snapshot.heartLatest?.let { p[HEART_LATEST] = it }
            snapshot.heartMax?.let { p[HEART_MAX] = it }
            snapshot.sleepAt?.let { p[SLEEP_AT] = it }
            snapshot.wakeAt?.let { p[WAKE_AT] = it }
            p[UPDATED_AT] = snapshot.updatedAt
        }
    }

    suspend fun clear() {
        context.healthSnapshotDataStore.edit { it.clear() }
    }

    private companion object {
        val STEPS = longPreferencesKey("steps")
        val CALORIES = doublePreferencesKey("calories")
        val HEART_AVG = intPreferencesKey("heart_avg")
        val HEART_LATEST = intPreferencesKey("heart_latest")
        val HEART_MAX = intPreferencesKey("heart_max")
        val SLEEP_AT = longPreferencesKey("sleep_at")
        val WAKE_AT = longPreferencesKey("wake_at")
        val UPDATED_AT = longPreferencesKey("updated_at")
    }
}
