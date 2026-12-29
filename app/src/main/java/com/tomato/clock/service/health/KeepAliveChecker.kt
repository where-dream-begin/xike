package com.tomato.clock.service.health

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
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
    val action: KeepAliveAction,
    /** 0.4.28：按钮文案（不同厂商/项目不同） */
    val actionLabel: String = "去处理",
    /** 0.4.28：厂商自启动页无法程序化读取状态，允许用户开启后手动确认 */
    val canConfirmManually: Boolean = false
)

/**
 * 0.4.28：手机厂商识别。国产 ROM 的自启动/后台策略差异很大，
 * 统一用「厂商 + 兜底」映射到各自的自启动设置页，而不是只猜一个组件名。
 */
enum class PhoneVendor(val label: String, val aliases: List<String>) {
    XIAOMI("小米 / Redmi / POCO", listOf("xiaomi", "redmi", "poco")),
    HUAWEI("华为", listOf("huawei")),
    HONOR("荣耀", listOf("honor")),
    OPPO("OPPO / OnePlus / Realme", listOf("oppo", "oneplus", "realme")),
    VIVO("vivo / iQOO", listOf("vivo", "iqoo")),
    MEIZU("魅族", listOf("meizu")),
    SAMSUNG("三星", listOf("samsung")),
    LENOVO("联想 / 摩托罗拉", listOf("lenovo", "motorola")),
    OTHER("其他 Android 设备", emptyList())
}

object VendorDetector {
    fun detect(manufacturer: String = Build.MANUFACTURER, brand: String = Build.BRAND): PhoneVendor {
        val hay = (manufacturer + " " + brand).lowercase()
        return PhoneVendor.entries.firstOrNull { vendor ->
            vendor.aliases.any { hay.contains(it) }
        } ?: PhoneVendor.OTHER
    }

    /** 各厂商常见的自启动管理页，按优先级排列；跳转时逐个尝试，最后兜底应用详情页。 */
    fun autostartComponents(vendor: PhoneVendor): List<String> = when (vendor) {
        PhoneVendor.XIAOMI -> listOf(
            "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.miui.securitycenter/com.miui.permcenter.permissions.PermissionsEditorActivity",
            "com.miui.securitycenter/com.miui.permcenter.MainActivity"
        )
        PhoneVendor.HUAWEI -> listOf(
            "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager/com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
            "com.huawei.systemmanager/com.huawei.systemmanager.optimize.bootstart.BootStartActivity",
            "com.huawei.systemmanager/.startupmgr.ui.StartupNormalAppListActivity"
        )
        PhoneVendor.HONOR -> listOf(
            "com.hihonor.systemmanager/com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.hihonor.systemmanager/com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity",
            "com.hihonor.systemmanager/com.hihonor.systemmanager.optimize.bootstart.BootStartActivity",
            "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
        )
        PhoneVendor.OPPO -> listOf(
            "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.oplus.safecenter/com.oplus.safecenter.permission.startup.StartupAppListActivity",
            "com.oplus.safecenter/com.oplus.safecenter.startupapp.StartupAppListActivity",
            "com.coloros.safecenter/com.coloros.safecenter.startupapp.StartupAppListActivity",
            "com.oppo.safe/com.oppo.safe.permission.startup.StartupAppListActivity",
            "com.oneplus.security/com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"
        )
        PhoneVendor.VIVO -> listOf(
            "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
            "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.PurviewTabActivity"
        )
        PhoneVendor.MEIZU -> listOf(
            "com.meizu.safe/com.meizu.safe.permission.SmartBGActivity",
            "com.meizu.safe/com.meizu.safe.permission.PermissionMainActivity"
        )
        PhoneVendor.SAMSUNG -> listOf(
            "com.samsung.android.lool/com.samsung.android.sm.ui.battery.BatteryActivity",
            "com.samsung.android.lool/com.samsung.android.sm.ui.ram.RamActivity"
        )
        PhoneVendor.LENOVO -> listOf(
            "com.lenovo.security/com.lenovo.security.onekeycleanup.OneKeyCleanActivity",
            "com.lenovo.safecenter/com.lenovo.safecenter.permission.PermissionManagerActivity"
        )
        PhoneVendor.OTHER -> emptyList()
    }

    /** 该厂商是否需要用户手动确认自启动（原生 Android / 三星等以电池策略为主，不需要单独自启页）。 */
    fun requiresAutostartConfirm(vendor: PhoneVendor): Boolean = when (vendor) {
        PhoneVendor.XIAOMI, PhoneVendor.HUAWEI, PhoneVendor.HONOR,
        PhoneVendor.OPPO, PhoneVendor.VIVO, PhoneVendor.MEIZU, PhoneVendor.LENOVO -> true
        PhoneVendor.SAMSUNG, PhoneVendor.OTHER -> false
    }

    /** 0.4.37：各厂商电池/省电策略设置页，按优先级排列；跳转时逐个尝试。 */
    fun batterySettingsComponents(vendor: PhoneVendor): List<String> = when (vendor) {
        PhoneVendor.XIAOMI -> listOf(
            "com.miui.powerkeeper/com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
            "com.miui.powerkeeper/com.miui.powerkeeper.ui.PowerKeeperActivity",
            "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity"
        )
        PhoneVendor.HUAWEI -> listOf(
            "com.huawei.systemmanager/com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
            "com.huawei.systemmanager/com.huawei.systemmanager.optimize.process.ProtectActivity"
        )
        PhoneVendor.HONOR -> listOf(
            "com.hihonor.systemmanager/com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity",
            "com.hihonor.systemmanager/com.hihonor.systemmanager.optimize.process.ProtectActivity",
            "com.huawei.systemmanager/com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"
        )
        PhoneVendor.OPPO -> listOf(
            "com.oplus.safecenter/com.oplus.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.oplus.battery/com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"
        )
        PhoneVendor.VIVO -> listOf(
            "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
            "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
        )
        PhoneVendor.MEIZU -> listOf(
            "com.meizu.safe/com.meizu.safe.permission.SmartBGActivity"
        )
        PhoneVendor.SAMSUNG -> listOf(
            "com.samsung.android.lool/com.samsung.android.sm.ui.battery.BatteryActivity"
        )
        PhoneVendor.LENOVO -> listOf(
            "com.lenovo.security/com.lenovo.security.onekeycleanup.OneKeyCleanActivity"
        )
        PhoneVendor.OTHER -> emptyList()
    }

    /** 0.4.37：分厂商后台保活指引（电池/省电策略 + 需要单独确认的关键项）。 */
    fun backgroundHint(vendor: PhoneVendor): String = when (vendor) {
        PhoneVendor.XIAOMI ->
            "小米/Redmi：设置 → 应用设置 → 应用管理 → 习刻 → 省电策略选「无限制」，并允许自启动、锁定后台"
        PhoneVendor.HUAWEI ->
            "华为：设置 → 电池 → 应用启动管理 → 习刻 → 关闭「自动管理」，手动打开自启动/关联启动/后台活动"
        PhoneVendor.HONOR ->
            "荣耀：设置 → 电池 → 应用启动管理 → 习刻 → 关闭「自动管理」，手动允许自启动、关联启动、后台活动"
        PhoneVendor.OPPO ->
            "OPPO/一加/Realme：设置 → 电池 → 应用耗电管理 → 习刻 → 允许完全后台行为、允许自启动"
        PhoneVendor.VIVO ->
            "vivo/iQOO：设置 → 电池 → 后台耗电管理 → 习刻 → 允许后台高耗电，并在 i管家 中允许自启动"
        PhoneVendor.MEIZU ->
            "魅族：设置 → 电池管理 → 习刻 → 允许后台运行，并在手机管家 → 权限管理 → 后台管理中放行"
        PhoneVendor.SAMSUNG ->
            "三星：设置 → 电池 → 后台使用限制 → 将「习刻」加入「从不休眠的应用」"
        PhoneVendor.LENOVO ->
            "联想/摩托罗拉：设置 → 电池 → 应用省电策略 → 习刻 → 设为「不受限制」"
        PhoneVendor.OTHER ->
            "请在系统设置中将「习刻」设为不受后台限制（关闭省电/后台限制）"
    }
}

class KeepAliveChecker(
    private val context: Context,
    /** 0.4.28：用户已手动确认开启厂商自启动（由界面从设置读取后传入） */
    private val autostartConfirmed: Boolean = false
) {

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
            action = if (granted) KeepAliveAction.NONE else KeepAliveAction.REQUEST_NOTIFICATIONS,
            actionLabel = "授权通知"
        )
    }

    private fun exactAlarmItem(): KeepAliveItem {
        val satisfied = if (Build.VERSION.SDK_INT >= 31) {
            runCatching { context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() }
                .getOrDefault(false)
        } else true
        return KeepAliveItem(
            id = "exact_alarm", title = "精确闹钟权限", satisfied = satisfied,
            description = "拒绝时提醒降级为 ±10 分钟窗口（000 §9.1）",
            action = if (satisfied) KeepAliveAction.NONE else KeepAliveAction.OPEN_EXACT_ALARM_SETTINGS,
            actionLabel = "允许精确闹钟"
        )
    }

    private fun batteryItem(): KeepAliveItem {
        val pm = context.getSystemService(PowerManager::class.java)
        val satisfied = runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }
            .getOrDefault(false)
        val vendor = VendorDetector.detect()
        val description = buildString {
            append("检测到手机厂商：").append(vendor.label).append("。\n")
            append(VendorDetector.backgroundHint(vendor)).append("。\n")
            if (satisfied) append("系统电池优化白名单已放行。")
            else append("国产 ROM 杀后台会导致提醒失灵（000 §9.5）。")
        }
        return KeepAliveItem(
            id = "battery", title = "电池优化白名单（${vendor.label}）", satisfied = satisfied,
            description = description,
            action = if (satisfied) KeepAliveAction.NONE else KeepAliveAction.OPEN_BATTERY_SETTINGS,
            actionLabel = if (vendor == PhoneVendor.OTHER) "加入白名单" else "打开电池/后台设置"
        )
    }

    /**
     * 0.4.28：自启动按厂商分别检测——
     * 1) 先识别厂商（小米/华为/荣耀/OPPO/vivo/魅族/联想/三星/其他），给出对应设置路径；
     * 2) 已知厂商无法程序化读取自启动开关，改由系统「后台受限」状态 + 用户手动确认双重判断；
     * 3) 其他/三星设备以电池优化为主，不再无脑判未通过。
     */
    private fun autostartItem(): KeepAliveItem {
        val vendor = VendorDetector.detect()
        val confirmNeeded = VendorDetector.requiresAutostartConfirm(vendor)
        val restricted = runCatching {
            context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
        }.getOrDefault(false)
        val confirmed = autostartConfirmed
        val satisfied = !restricted && (!confirmNeeded || confirmed)
        val pageHint = when (vendor) {
            PhoneVendor.XIAOMI -> "小米/Redmi：设置 → 应用设置 → 应用管理 → 自启动，允许「习刻」自启动"
            PhoneVendor.HUAWEI -> "华为：设置 → 应用 → 应用启动管理 → 找到「习刻」→ 关闭自动管理并全部允许"
            PhoneVendor.HONOR -> "荣耀：设置 → 应用 → 应用启动管理 → 找到「习刻」→ 关闭自动管理并全部允许"
            PhoneVendor.OPPO -> "OPPO/一加/Realme：设置 → 应用管理 → 自启动管理，允许「习刻」"
            PhoneVendor.VIVO -> "vivo/iQOO：设置 → 应用与权限 → 权限管理 → 自启动，允许「习刻」"
            PhoneVendor.MEIZU -> "魅族：设置 → 权限管理 → 后台管理，允许「习刻」后台运行"
            PhoneVendor.LENOVO -> "联想/摩托罗拉：设置 → 安全 → 自启动管理，允许「习刻」"
            PhoneVendor.SAMSUNG -> "三星：设置 → 电池 → 后台使用限制，将「习刻」设为不受限制"
            PhoneVendor.OTHER -> "请在系统设置中将「习刻」设为不受后台限制"
        }
        val description = buildString {
            append("检测到手机厂商：").append(vendor.label).append("。\n")
            append(pageHint).append("。\n")
            if (restricted) append("系统当前报告「后台受限」，请先解除限制。\n")
            if (confirmNeeded && !confirmed) {
                append("开启后返回本页点「我已开启自启动」，状态会变为已通过。")
            }
        }.trim()
        return KeepAliveItem(
            id = "autostart",
            title = "自启动权限（${vendor.label}）",
            satisfied = satisfied,
            description = description,
            action = if (satisfied) KeepAliveAction.NONE else KeepAliveAction.OPEN_AUTOSTART_HINT,
            actionLabel = "打开自启动设置",
            canConfirmManually = confirmNeeded
        )
    }

    /** 0.4.28：按厂商依次尝试跳转自启动设置页，全部不可用时兜底应用详情页。 */
    fun openAutostartSettings(): Boolean {
        val vendor = VendorDetector.detect()
        val candidates = VendorDetector.autostartComponents(vendor)
        for (comp in candidates) {
            val intent = Intent().apply {
                component = ComponentName(comp.substringBefore("/"), comp.substringAfter("/"))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { intent.resolveActivity(context.packageManager) != null }.getOrDefault(false)) {
                if (runCatching { context.startActivity(intent) }.isSuccess) return true
            }
        }
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(fallback) }.isSuccess
    }

    /**
     * 0.4.37：按厂商优先跳转自家电池/后台管理页，失败回退系统电池优化白名单列表，
     * 最后兜底应用详情页。
     */
    fun openBatterySettings(): Boolean {
        val vendor = VendorDetector.detect()
        for (comp in VendorDetector.batterySettingsComponents(vendor)) {
            val intent = Intent().apply {
                component = ComponentName(comp.substringBefore("/"), comp.substringAfter("/"))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { intent.resolveActivity(context.packageManager) != null }.getOrDefault(false)) {
                if (runCatching { context.startActivity(intent) }.isSuccess) return true
            }
        }
        val systemList = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(systemList) }.isSuccess) return true
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(fallback) }.isSuccess
    }
}
