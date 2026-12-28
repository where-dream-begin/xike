package com.tomato.clock.service.focus

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

interface RecentAppProbe {
    /** 探测 [sinceMillis] 以来使用时长最长的非白名单应用包名；无权限或无候选返回 null */
    fun topNonWhitelistedApp(sinceMillis: Long, whitelist: Set<String>): String?
}

class UsageStatsRecentAppProbe(private val context: Context) : RecentAppProbe {

    override fun topNonWhitelistedApp(sinceMillis: Long, whitelist: Set<String>): String? {
        if (!hasUsageAccess()) return null
        val manager = context.getSystemService(UsageStatsManager::class.java)
        val events = manager.queryEvents(sinceMillis, System.currentTimeMillis())
        val durations = mutableMapOf<String, Long>()
        var foregroundPackage: String? = null
        var foregroundSince = 0L
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    foregroundPackage = event.packageName
                    foregroundSince = event.timeStamp
                }
                UsageEvents.Event.ACTIVITY_PAUSED -> {
                    if (event.packageName == foregroundPackage) {
                        durations.merge(event.packageName, event.timeStamp - foregroundSince, Long::plus)
                        foregroundPackage = null
                    }
                }
            }
        }
        return pickTopApp(durations, context.packageName, whitelist)
    }

    fun hasUsageAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    companion object {
        /** 纯函数（单测覆盖）：时长最长者；排除本 App 与白名单；并列为任意确定值 */
        fun pickTopApp(durations: Map<String, Long>, selfPackage: String, whitelist: Set<String>): String? =
            durations.filterKeys { it != selfPackage && it !in whitelist }
                .maxByOrNull { it.value }?.key
    }
}
