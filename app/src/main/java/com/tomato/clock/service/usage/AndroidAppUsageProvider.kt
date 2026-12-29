package com.tomato.clock.service.usage

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import com.tomato.clock.domain.dashboard.AppUsageItem
import com.tomato.clock.domain.dashboard.AppUsageProvider
import com.tomato.clock.domain.dashboard.AppUsageSnapshot
import java.util.Calendar

/**
 * 0.4.48：数据看板「今天 / 本周 / 本月 前台应用使用时长」。
 *
 * 数据来源：UsageStatsManager.queryEvents 按 ACTIVITY_RESUMED / ACTIVITY_PAUSED 事件累加前台会话，
 * 比 queryUsageStats 的聚合桶更准确（不受设备分桶影响）；事件缺失时退回 queryUsageStats。
 * 只读包名与时长，不读界面内容；需要用户在系统里授予「使用情况访问权限」。
 */
class AndroidAppUsageProvider(private val context: Context) : AppUsageProvider {

    override fun load(nowMillis: Long): AppUsageSnapshot {
        if (!hasUsageAccess()) return AppUsageSnapshot(hasPermission = false)

        val todayStart = startOfDay(nowMillis)
        val weekStart = startOfWeek(todayStart)
        val monthStart = startOfMonth(nowMillis)

        val today = buildList(todayStart, nowMillis)
        val week = buildList(weekStart, nowMillis)
        val month = buildList(monthStart, nowMillis)
        return AppUsageSnapshot(
            hasPermission = true,
            today = today,
            week = week,
            month = month
        )
    }

    private fun buildList(begin: Long, nowMillis: Long): List<AppUsageItem> {
        val durations = queryEventsDurations(begin, nowMillis)
            .ifEmpty { queryAggregatedDurations(begin, nowMillis) }
        val pm = context.packageManager
        return durations.entries.asSequence()
            .filter { it.key != context.packageName && it.value >= MIN_DURATION_MS }
            // 只保留有桌面启动入口的普通应用，避免把桌面 / SystemUI 算进「应用使用」
            .filter { (pkg, _) -> runCatching { pm.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false) }
            .mapNotNull { (pkg, millis) ->
                val label = resolveLabel(pm, pkg) ?: return@mapNotNull null
                AppUsageItem(pkg, label, millis)
            }
            .sortedByDescending { it.foregroundMillis }
            .take(MAX_APPS)
            .toList()
    }

    private fun resolveLabel(pm: PackageManager, pkg: String): String? = runCatching {
        val info = pm.getApplicationInfo(pkg, 0)
        pm.getApplicationLabel(info).toString().trim().ifBlank { pkg }
    }.getOrNull()

    /** 按事件累加前台会话时长 */
    private fun queryEventsDurations(begin: Long, end: Long): Map<String, Long> {
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val events = runCatching { manager.queryEvents(begin, end) }.getOrNull() ?: return emptyMap()
        val durations = HashMap<String, Long>()
        var currentPkg: String? = null
        var currentStart = 0L

        fun close(until: Long) {
            val pkg = currentPkg ?: return
            val start = currentStart.coerceIn(begin, end)
            val stop = until.coerceIn(begin, end)
            if (stop > start) durations.merge(pkg, stop - start, Long::plus)
            currentPkg = null
        }

        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val ts = event.timeStamp.coerceIn(begin, end)
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    val pkg = event.packageName ?: continue
                    if (currentPkg != null && currentPkg != pkg) close(ts)
                    if (currentPkg == null) {
                        currentPkg = pkg
                        currentStart = ts
                    }
                }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    if (currentPkg != null && currentPkg == event.packageName) close(ts)
                }
                // 熄屏 / 锁屏时若没有收到 pause 事件，也要结束当前前台会话，避免跨夜虚高
                EVENT_SCREEN_NON_INTERACTIVE, EVENT_KEYGUARD_SHOWN -> close(ts)
            }
        }
        close(end)
        return durations
    }

    /** 事件接口无数据时的兜底：直接读 queryUsageStats 聚合 */
    private fun queryAggregatedDurations(begin: Long, end: Long): Map<String, Long> {
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val stats = runCatching { manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, begin, end) }
            .getOrNull().orEmpty()
        val durations = HashMap<String, Long>()
        for (s in stats) {
            if (s == null || s.totalTimeInForeground <= 0L) continue
            val pkg = s.packageName ?: continue
            durations.merge(pkg, s.totalTimeInForeground, Long::plus)
        }
        return durations
    }

    private fun hasUsageAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            } else {
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            }
        }.getOrDefault(AppOpsManager.MODE_DEFAULT)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /** 自然周：周一 00:00 为起点（与看板「本周」口径一致） */
    private fun startOfWeek(dayStart: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = dayStart
        val dow = cal.get(Calendar.DAY_OF_WEEK) // 1=周日 … 7=周六
        val daysFromMonday = (dow + 5) % 7
        return dayStart - daysFromMonday * 86_400_000L
    }

    private fun startOfMonth(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    companion object {
        private const val MAX_APPS = 8
        private const val MIN_DURATION_MS = 60_000L
        /** UsageEvents.Event.SCREEN_NON_INTERACTIVE（API 28 常量，这里用数值兼容低版本） */
        private const val EVENT_SCREEN_NON_INTERACTIVE = 16
        private const val EVENT_KEYGUARD_SHOWN = 18
    }
}
