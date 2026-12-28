package com.tomato.clock.domain.chat.tools

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 2026-12-27 0.2.11 感知类工具：
 * - get_time：当前时间 / 星期 / 时区 / 时段（深夜等），让排程有依据；
 * - get_device_status：电量 / 充电 / 网络，电量过低时避免安排重任务；
 * - get_health_data：今日步数 / 最近睡眠 / 今日心率区间（Health Connect，未授权时给提示而不是报错）。
 *
 * 纯函数负责格式化，Android 侧只负责取数（见 service/chat/ChatToolBridges.kt）。
 */
data class DeviceStatus(
    val batteryPercent: Int?,
    val charging: Boolean,
    val network: String
)

interface DeviceStatusProvider {
    fun read(): DeviceStatus
}

data class HealthFacts(
    val steps: Long? = null,
    val sleepMinutes: Long? = null,
    val calories: Double? = null,
    val heartRateAverage: Int? = null,
    val heartRateLatest: Int? = null,
    val heartRateMax: Int? = null
)

interface HealthFactsProvider {
    /** 读取失败/未授权返回 null 字段，由 [formatHealthFacts] 给出可读提示 */
    suspend fun read(): HealthFacts
}

private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd EEEE HH:mm", Locale.CHINA)

/** 当前时间文本：2026-12-27 星期六 21:05，Asia/Shanghai；晚上 */
fun formatNow(millis: Long, zone: ZoneId = ZoneId.of("Asia/Shanghai")): String {
    val zoned = Instant.ofEpochMilli(millis).atZone(zone)
    return "现在：" + zoned.format(TIME_FORMAT) + "，" + zone.id + "；" + dayPart(zoned.hour)
}

/** 时段判断：深夜/清晨/上午/中午/下午/晚上/深夜 */
fun dayPart(hour: Int): String = when (hour) {
    in 0..4 -> "深夜"
    in 5..7 -> "清晨"
    in 8..11 -> "上午"
    in 12..13 -> "中午"
    in 14..17 -> "下午"
    in 18..22 -> "晚上"
    else -> "深夜"
}

fun isLateNight(hour: Int): Boolean = hour >= 23 || hour <= 4

fun formatDeviceStatus(status: DeviceStatus): String = buildString {
    append("电量 ")
    append(status.batteryPercent?.let { "$it%" } ?: "未知")
    append(if (status.charging) "（充电中）" else "（未充电）")
    append("；网络：").append(status.network.ifBlank { "未知" })
}

fun formatHealthFacts(facts: HealthFacts): String {
    if (facts.steps == null && facts.sleepMinutes == null &&
        facts.heartRateAverage == null && facts.calories == null
    ) {
        return "暂无可用的健康数据（可能未授权 Health Connect 或今天还没有记录）。"
    }
    val parts = mutableListOf<String>()
    facts.steps?.let { parts += "今日步数 $it" }
    facts.sleepMinutes?.let { parts += "最近睡眠 ${it / 60} 小时 ${it % 60} 分" }
    facts.calories?.let { parts += "今日活动消耗 ${it.toInt()} 千卡" }
    if (facts.heartRateAverage != null) {
        parts += "今日心率 平均 ${facts.heartRateAverage} bpm" +
            (facts.heartRateLatest?.let { " / 最新 $it" } ?: "") +
            (facts.heartRateMax?.let { " / 最高 $it" } ?: "")
    }
    return parts.joinToString("；")
}
