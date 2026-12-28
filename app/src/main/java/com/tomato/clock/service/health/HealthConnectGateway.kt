package com.tomato.clock.service.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant

/**
 * Health Connect 网关：可用性判断 / 权限 / 读取睡眠、步数、心率、活动消耗。
 * Gadgetbridge 通过自身的「同步到 Health Connect」写入设备数据，本应用统一从 Health Connect 读取。
 * 不在此层做 AI 分析与通知（见 WakeAnalyzeReceiver / HealthSyncRunner）。
 */
class HealthConnectGateway(private val context: Context) {

    enum class Availability { Available, UpdateRequired, Unavailable }

    fun availability(): Availability = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> Availability.Available
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Availability.UpdateRequired
        else -> Availability.Unavailable
    }

    private fun clientOrNull(): HealthConnectClient? =
        if (availability() == Availability.Available) HealthConnectClient.getOrCreate(context) else null

    /** 该 ActivityResultContract 用于设置页 / 健康页申请读取权限 */
    fun permissionContract() = PermissionController.createRequestPermissionResultContract()

    /** 2026-12-27：健康页要展示睡眠 + 步数 + 心率 + 卡路里，四类读取权限一并申请 */
    val requiredPermissions: Set<String>
        get() = setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(HeartRateRecord::class),
            HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
        )

    suspend fun grantedPermissions(): Set<String> {
        val client = clientOrNull() ?: return emptySet()
        return runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
    }

    suspend fun hasSleepPermission(): Boolean = grantedPermissions().containsAll(requiredPermissions)

    suspend fun hasAllPermissions(): Boolean = hasSleepPermission()

    /**
     * 读取最近一晚已结束的睡眠段：取结束时间落在 [now-12h, now] 的最新一条。
     * 无权限 / 不可用 / 无记录时返回 null。
     */
    suspend fun readLatestSleep(now: Long): ExternalSleep? {
        val client = clientOrNull() ?: return null
        if (!hasSleepPermission()) return null
        return runCatching {
            val start = Instant.ofEpochMilli(now - 36 * 3_600_000L)
            val end = Instant.ofEpochMilli(now)
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = SleepSessionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(start, end)
                )
            )
            response.records
                .mapNotNull { record ->
                    val wakeAt = record.endTime.toEpochMilli()
                    val sleepAt = record.startTime.toEpochMilli()
                    if (wakeAt in (now - 12 * 3_600_000L)..now && wakeAt > sleepAt) {
                        ExternalSleep(sleepAt = sleepAt, wakeAt = wakeAt)
                    } else null
                }
                .maxByOrNull { it.wakeAt }
        }.getOrNull()
    }

    /** 今日步数合计（无权限/不可用返回 null，与「0 步」区分） */
    suspend fun readTodaySteps(dayStart: Long, now: Long): Long? {
        val client = clientOrNull() ?: return null
        if (HealthPermission.getReadPermission(StepsRecord::class) !in grantedPermissions()) return null
        return runCatching {
            val response = client.aggregate(
                AggregateRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(
                        Instant.ofEpochMilli(dayStart), Instant.ofEpochMilli(now)
                    )
                )
            )
            response[StepsRecord.COUNT_TOTAL]
        }.getOrNull()
    }

    /** 今日活动消耗（千卡；无权限/不可用返回 null） */
    suspend fun readTodayCalories(dayStart: Long, now: Long): Double? {
        val client = clientOrNull() ?: return null
        if (HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) !in grantedPermissions()) return null
        return runCatching {
            val response = client.aggregate(
                AggregateRequest(
                    metrics = setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(
                        Instant.ofEpochMilli(dayStart), Instant.ofEpochMilli(now)
                    )
                )
            )
            response[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories
        }.getOrNull()
    }

    /** 今日心率区间：平均 / 最新 / 最高（无数据返回 null） */
    suspend fun readTodayHeartRate(dayStart: Long, now: Long): HeartRateSummary? {
        val client = clientOrNull() ?: return null
        if (HealthPermission.getReadPermission(HeartRateRecord::class) !in grantedPermissions()) return null
        return runCatching {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = HeartRateRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(
                        Instant.ofEpochMilli(dayStart), Instant.ofEpochMilli(now)
                    )
                )
            )
            val samples = response.records.flatMap { it.samples }
            if (samples.isEmpty()) return@runCatching null
            val values = samples.map { it.beatsPerMinute }
            HeartRateSummary(
                average = values.average().toInt(),
                latest = samples.maxByOrNull { it.time }?.beatsPerMinute?.toInt() ?: values.last().toInt(),
                max = values.max().toInt()
            )
        }.getOrNull()
    }
    /**
     * 0.4.11 详情页：今日睡眠=结束于今天的全部睡眠段（含昨夜跨零点的一段）。
     * 每段带上 Health Connect 的睡眠分期（stages）；数据源没写分期时 stages 为空。
     */
    suspend fun readSleepSessionsToday(dayStart: Long, now: Long): List<SleepSessionDetail> {
        val client = clientOrNull() ?: return emptyList()
        if (!hasSleepPermission()) return emptyList()
        return runCatching {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = SleepSessionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(
                        Instant.ofEpochMilli(dayStart - 24 * 3_600_000L), Instant.ofEpochMilli(now)
                    )
                )
            )
            response.records.mapNotNull { record ->
                val wakeAt = record.endTime.toEpochMilli()
                val sleepAt = record.startTime.toEpochMilli()
                if (wakeAt >= dayStart && wakeAt > sleepAt) {
                    SleepSessionDetail(
                        sleepAt = sleepAt, wakeAt = wakeAt,
                        stages = record.stages.map { st ->
                            SleepStageSpan(st.startTime.toEpochMilli(), st.endTime.toEpochMilli(), st.stage)
                        }.filter { it.endMs > it.startMs }.sortedBy { it.startMs }
                    )
                } else null
            }.sortedBy { it.sleepAt }
        }.getOrDefault(emptyList())
    }

    /** 今日每小时步数（24 桶，下标=小时；无数据的小时为 0） */
    suspend fun readTodayStepsByHour(dayStart: Long, now: Long): LongArray {
        val out = LongArray(24)
        val client = clientOrNull() ?: return out
        if (HealthPermission.getReadPermission(StepsRecord::class) !in grantedPermissions()) return out
        val zone = java.time.ZoneId.systemDefault()
        runCatching {
            var token: String? = null
            do {
                val page = client.readRecords(
                    ReadRecordsRequest(
                        recordType = StepsRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(
                            Instant.ofEpochMilli(dayStart), Instant.ofEpochMilli(now)
                        ),
                        pageToken = token
                    )
                )
                page.records.forEach { r ->
                    val hour = r.startTime.atZone(zone).hour.coerceIn(0, 23)
                    out[hour] += r.count
                }
                token = page.pageToken
            } while (token != null)
        }
        return out
    }

    /** 今日心率样本（折线图用；按时间升序） */
    suspend fun readTodayHeartRateSamples(dayStart: Long, now: Long): List<HeartRatePoint> {
        val client = clientOrNull() ?: return emptyList()
        if (HealthPermission.getReadPermission(HeartRateRecord::class) !in grantedPermissions()) return emptyList()
        return runCatching {
            val all = ArrayList<HeartRatePoint>()
            var token: String? = null
            do {
                val page = client.readRecords(
                    ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(
                            Instant.ofEpochMilli(dayStart), Instant.ofEpochMilli(now)
                        ),
                        pageToken = token
                    )
                )
                page.records.forEach { rec ->
                    rec.samples.forEach { s ->
                        all += HeartRatePoint(s.time.toEpochMilli(), s.beatsPerMinute.toInt())
                    }
                }
                token = page.pageToken
            } while (token != null)
            all.sortedBy { it.timeMs }
        }.getOrDefault(emptyList())
    }

    /** 今日每小时活动消耗（千卡，24 桶；逐小时用 aggregate 读，与今日总消耗同一口径） */
    suspend fun readTodayCaloriesByHour(dayStart: Long, now: Long): DoubleArray {
        val out = DoubleArray(24)
        val client = clientOrNull() ?: return out
        if (HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) !in grantedPermissions()) return out
        runCatching {
            for (hour in 0 until 24) {
                val hs = dayStart + hour * 3_600_000L
                if (hs >= now) break
                val he = minOf(hs + 3_600_000L, now)
                val response = client.aggregate(
                    AggregateRequest(
                        metrics = setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(
                            Instant.ofEpochMilli(hs), Instant.ofEpochMilli(he)
                        )
                    )
                )
                out[hour] = response[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0
            }
        }
        return out
    }
}

/** 外部数据源读到的一晚睡眠（时间戳毫秒） */
data class ExternalSleep(
    val sleepAt: Long,
    val wakeAt: Long
) {
    val durationMinutes: Long get() = (wakeAt - sleepAt) / 60_000L

}


/** 0.4.11：Health Connect 睡眠分期片段（stage 值见 SleepSessionRecord.STAGE_TYPE_*） */
data class SleepStageSpan(val startMs: Long, val endMs: Long, val stage: Int)

/** 0.4.11：一段睡眠（含分期） */
data class SleepSessionDetail(val sleepAt: Long, val wakeAt: Long, val stages: List<SleepStageSpan> = emptyList()) {
    val durationMinutes: Long get() = (wakeAt - sleepAt) / 60_000L
}

/** 0.4.11：心率样本点 */
data class HeartRatePoint(val timeMs: Long, val bpm: Int)

/** 今日心率摘要（bpm） */
data class HeartRateSummary(
    val average: Int,
    val latest: Int,
    val max: Int
)
