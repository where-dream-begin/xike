package com.tomato.clock.domain.dashboard

/** 0.4.48：单个应用在某区间内的前台使用时长 */
data class AppUsageItem(
    val packageName: String,
    val label: String,
    val foregroundMillis: Long
)

/** 0.4.48：数据看板「前台应用使用时长」三档快照（今天 / 本周 / 本月） */
data class AppUsageSnapshot(
    val hasPermission: Boolean = false,
    val today: List<AppUsageItem> = emptyList(),
    val week: List<AppUsageItem> = emptyList(),
    val month: List<AppUsageItem> = emptyList()
) {
    fun listFor(range: AppUsageRange): List<AppUsageItem> = when (range) {
        AppUsageRange.TODAY -> today
        AppUsageRange.WEEK -> week
        AppUsageRange.MONTH -> month
    }

    fun totalMillis(range: AppUsageRange): Long = listFor(range).sumOf { it.foregroundMillis }
}

enum class AppUsageRange(val label: String) {
    TODAY("今天"),
    WEEK("本周"),
    MONTH("本月")
}

/** 0.4.48：前台应用使用时长数据源（Android 实现基于 UsageStatsManager，测试可注入假实现） */
interface AppUsageProvider {
    fun load(nowMillis: Long): AppUsageSnapshot
}
