package com.tomato.clock.ui.screens.permission

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.tomato.clock.di.appContainer
import com.tomato.clock.service.health.HealthConnectGateway
import com.tomato.clock.service.health.KeepAliveChecker
import com.tomato.clock.service.health.VendorDetector
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSectionHead
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 0.4.27 权限中心：把散落在讲题（相机）、自动记账（通知使用权/无障碍）、严格模式
 * （悬浮窗/免打扰/使用情况）、健康同步、提醒（通知/精确闹钟）等处的授权入口
 * 全部收敛到一页，统一显示状态与一键跳转，避免「功能静默失效却找不到原因」。
 */
@Composable
fun PermissionCenterScreen(onClose: () -> Unit, onOpenGuide: (() -> Unit)? = null) {
    val context = LocalContext.current
    val p = rememberGlassPalette()
    val container = context.appContainer

    // 从系统设置返回时重新读取状态
    var refreshTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var healthGranted by remember { mutableStateOf(false) }
    LaunchedEffect(refreshTick) {
        healthGranted = runCatching { HealthConnectGateway(context).hasSleepPermission() }.getOrDefault(false)
    }

    // 运行时权限（相机 / 通知 / 日历）申请后立即刷新
    val refresh = { refreshTick++ }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refresh() }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refresh() }
    val calendarLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refresh() }
    val healthContract = remember { HealthConnectGateway(context).permissionContract() }
    val healthLauncher = rememberLauncherForActivityResult(healthContract) { refresh() }

    fun openSettings(action: String) {
        runCatching {
            context.startActivity(
                Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun openAppDetails() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    val rows = remember(refreshTick, healthGranted) {
        buildPermissionRows(
            context = context,
            healthGranted = healthGranted,
            requestCamera = { cameraLauncher.launch(Manifest.permission.CAMERA) },
            requestNotifications = {
                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            requestCalendar = {
                calendarLauncher.launch(
                    arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                )
            },
            requestHealth = { healthLauncher.launch(HealthConnectGateway(context).requiredPermissions) },
            openSettings = ::openSettings,
            openAppDetails = ::openAppDetails
        )
    }
    val missing = rows.count { !it.granted }

    Column(Modifier.fillMaxSize()) {
        GlassTopbar(
            title = "权限中心",
            subtitle = if (missing == 0) "全部授权就绪 · 共 ${rows.size} 项" else "还有 $missing 项待授权 · 共 ${rows.size} 项",
            onBack = onClose,
            trailing = { GlassPillButton(text = "关闭", onClick = onClose) }
        )
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) {
                    Text(
                        "这里集中管理习刻需要的全部系统授权。未授权的功能不会主动报错，但会静默降级" +
                            "（例如：没有通知权限则提醒不响、没有无障碍则自动记账失效）。",
                        fontSize = 12.sp, lineHeight = 18.sp, color = p.muted
                    )
                    if (onOpenGuide != null) {
                        Spacer(Modifier.height(8.dp))
                        GlassPillButton(text = "查看使用指引", onClick = onOpenGuide)
                    }
                }
            }

            GlassSectionHead("系统与提醒")
            rows.filter { it.group == PermGroup.SYSTEM }.forEach { PermissionRow(it) }

            GlassSectionHead("功能授权")
            rows.filter { it.group == PermGroup.FEATURE }.forEach { PermissionRow(it) }

            GlassSectionHead("AI 讲题与记录")
            rows.filter { it.group == PermGroup.RECORD }.forEach { PermissionRow(it) }
        }
    }
}

internal enum class PermGroup { SYSTEM, FEATURE, RECORD }

internal data class PermRow(
    val group: PermGroup,
    val title: String,
    val desc: String,
    val granted: Boolean,
    val actionLabel: String,
    val action: () -> Unit
)

@Composable
private fun PermissionRow(row: PermRow) {
    val p = rememberGlassPalette()
    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.title,
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text,
                    modifier = Modifier.weight(1f)
                )
                GlassTag(
                    if (row.granted) "已授权" else "未授权",
                    if (row.granted) InkToneKind.Success else InkToneKind.Neutral
                )
            }
            Text(row.desc, fontSize = 11.5.sp, lineHeight = 17.sp, color = p.muted)
            GlassHairline()
            if (row.granted) {
                Text("当前状态正常", fontSize = 11.5.sp, color = p.muted)
            } else {
                GlassPillButton(text = row.actionLabel, onClick = row.action)
            }
        }
    }
}

/** 0.4.27：权限状态快照（纯函数式组装，便于统一维护清单）。 */
internal fun buildPermissionRows(
    context: Context,
    healthGranted: Boolean,
    requestCamera: () -> Unit,
    requestNotifications: () -> Unit,
    requestCalendar: () -> Unit,
    requestHealth: () -> Unit,
    openSettings: (String) -> Unit,
    openAppDetails: () -> Unit
): List<PermRow> {
    val pkg = context.packageName
    fun runtime(perm: String) = ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED

    val notifGranted = if (Build.VERSION.SDK_INT >= 33) {
        runtime(Manifest.permission.POST_NOTIFICATIONS)
    } else true

    val alarmManager = context.getSystemService(AlarmManager::class.java)
    val exactAlarmGranted = if (Build.VERSION.SDK_INT >= 31) {
        runCatching { alarmManager?.canScheduleExactAlarms() == true }.getOrDefault(false)
    } else true

    val powerManager = context.getSystemService(PowerManager::class.java)
    val batteryGranted = runCatching {
        powerManager?.isIgnoringBatteryOptimizations(pkg) == true
    }.getOrDefault(false)

    val overlayGranted = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    val listenerFlat = runCatching {
        Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
    }.getOrNull().orEmpty()
    val listenerGranted = listenerFlat.split(':').any { it.startsWith("$pkg/") }

    val accessFlat = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    }.getOrNull().orEmpty()
    val accessibilityGranted = accessFlat.split(':').any { it.contains(pkg) }

    val policyGranted = runCatching {
        context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true
    }.getOrDefault(false)

    val usageGranted = runCatching {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return@runCatching false
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), pkg
        )
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    val cameraGranted = runtime(Manifest.permission.CAMERA)
    val calendarGranted = runtime(Manifest.permission.READ_CALENDAR) &&
        runtime(Manifest.permission.WRITE_CALENDAR)

    val termuxInstalled = runCatching {
        context.packageManager.getPackageInfo("com.termux", 0)
        true
    }.getOrDefault(false)

    // 0.4.37：按手机厂商给出差异化的电池/后台保活指引
    val vendor = VendorDetector.detect()
    val vendorHint = VendorDetector.backgroundHint(vendor)

    return listOf(
        PermRow(
            PermGroup.SYSTEM, "通知权限", "番茄钟到点提醒、每日总结、健康与睡眠通知都靠它；关闭后提醒会静默不响。",
            notifGranted, "授权通知", requestNotifications
        ),
        PermRow(
            PermGroup.SYSTEM, "精确闹钟", "让每日总结与待办提醒准点触发，不被系统批处理延后。",
            exactAlarmGranted, "允许精确闹钟",
            { openSettings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM) }
        ),
        PermRow(
            PermGroup.SYSTEM, "电池优化豁免（${vendor.label}）",
            "防止系统在后台杀掉习刻，导致提醒、同步与自动记账中断。\n$vendorHint。",
            batteryGranted, "打开电池/后台设置",
            { KeepAliveChecker(context).openBatterySettings() }
        ),
        PermRow(
            PermGroup.SYSTEM, "后台运行（自启动）",
            "国产 ROM 还需在系统设置里允许自启动与后台运行，否则定时任务可能不执行。\n$vendorHint。",
            true, "打开自启动设置",
            { KeepAliveChecker(context).openAutostartSettings() }
        ),
        PermRow(
            PermGroup.FEATURE, "悬浮窗", "严格模式白名单拦截与专注胶囊悬浮提示需要悬浮窗权限。",
            overlayGranted, "开启悬浮窗",
            {
                openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$pkg")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        ),
        PermRow(
            PermGroup.FEATURE, "通知使用权", "预算自动记账：读取支付宝/微信的支付成功通知，本地解析后入账（不上传）。",
            listenerGranted, "授权通知使用权", { openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
        ),
        PermRow(
            PermGroup.FEATURE, "无障碍服务", "自动记账的兜底通道；严格模式也会用它检测切走的应用。",
            accessibilityGranted, "开启无障碍服务", { openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        ),
        PermRow(
            PermGroup.FEATURE, "免打扰策略", "严格模式开启时屏蔽通知，避免学习中被打断。",
            policyGranted, "允许免打扰", { openSettings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }
        ),
        PermRow(
            PermGroup.FEATURE, "使用情况访问", "严格模式判断你是否切到了其它应用（切走会被拉回并计入统计）。",
            usageGranted, "授权使用情况", { openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS) }
        ),
        PermRow(
            PermGroup.FEATURE, "健康连接", "读取睡眠/步数/心率/卡路里，用于起床识别、睡眠分析与健康同步。",
            healthGranted, "授权健康连接", requestHealth
        ),
        PermRow(
            PermGroup.RECORD, "相机", "AI 讲题拍题与笔记拍照；只在你点拍照时申请。",
            cameraGranted, "授权相机", requestCamera
        ),
        PermRow(
            PermGroup.RECORD, "日历读写", "把待办与提醒同步到系统日历（可选）。",
            calendarGranted, "授权日历", requestCalendar
        ),
        PermRow(
            PermGroup.RECORD, "Termux 提醒", "通过 Termux 定时命令触发提醒；需要已安装 Termux 并在其中配置命令。",
            termuxInstalled, "打开应用详情", openAppDetails
        )
    )
}
