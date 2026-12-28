package com.tomato.clock.service.health

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat

enum class KeepAliveAction {
    NONE,
    REQUEST_NOTIFICATIONS,       // POST_NOTIFICATIONS 运行时弹窗（000 §9.2）
    OPEN_EXACT_ALARM_SETTINGS,   // ACTION_REQUEST_SCHEDULE_EXACT_ALARM（000 §9.1 ③）
    OPEN_BATTERY_SETTINGS,       // ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS（000 §9.5）
    OPEN_AUTOSTART_HINT          // 厂商自启设置页，兜底跳应用详情页
}

data class KeepAliveItem(
    val id: String,
    val title: String,
    val satisfied: Boolean,
    val description: String,
    val action: KeepAliveAction
)

class KeepAliveChecker(private val context: Context) {

    fun check(): List<KeepAliveItem> = listOf(
        notificationItem(), exactAlarmItem(), batteryItem(), autostartItem()
    )

    private fun notificationItem(): KeepAliveItem {
        val granted = if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        }
        return KeepAliveItem(
            id = "notifications", title = "通知权限", satisfied = granted,
            description = "未授权时到点提醒不会显示任何通知（000 §9.2）",
            action = if (granted) KeepAliveAction.NONE else KeepAliveAction.REQUEST_NOTIFICATIONS
        )
    }

    private fun exactAlarmItem(): KeepAliveItem {
        val satisfied = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        } else true
        return KeepAliveItem(
            id = "exact_alarm", title = "精确闹钟权限", satisfied = satisfied,
            description = "拒绝时提醒降级为 ±10 分钟窗口（000 §9.1）",
            action = if (satisfied) KeepAliveAction.NONE else KeepAliveAction.OPEN_EXACT_ALARM_SETTINGS
        )
    }

    private fun batteryItem(): KeepAliveItem {
        val pm = context.getSystemService(PowerManager::class.java)
        val satisfied = pm.isIgnoringBatteryOptimizations(context.packageName)
        return KeepAliveItem(
            id = "battery", title = "电池优化白名单", satisfied = satisfied,
            description = "国产 ROM 杀后台会导致提醒失灵（000 §9.5）",
            action = if (satisfied) KeepAliveAction.NONE else KeepAliveAction.OPEN_BATTERY_SETTINGS
        )
    }

    private fun autostartItem(): KeepAliveItem {
        val vendor = Build.MANUFACTURER.lowercase()
        val known = listOf("xiaomi", "redmi", "huawei", "honor", "oppo", "vivo", "oneplus", "realme", "meizu")
            .any { vendor.contains(it) }
        // 已知国产 ROM 无法程序化查询自启状态：视为未确认（satisfied=false），由用户手动检查
        return KeepAliveItem(
            id = "autostart", title = "自启动权限", satisfied = !known,
            description = "请在系统设置中为「习刻」开启自启动（点击「去处理」直达厂商页面）",
            action = if (known) KeepAliveAction.OPEN_AUTOSTART_HINT else KeepAliveAction.NONE
        )
    }
}
