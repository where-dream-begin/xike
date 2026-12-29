package com.tomato.clock.ui.components

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.eyecare.EyeCareSystemGray
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.launch

/**
 * 0.4.50 护眼灰度模式开关卡片：
 *  - 优先方案 A：已通过 Termux 自动授权 WRITE_SECURE_SETTINGS → 直接写系统级真灰度（全设备生效）；
 *  - 本机装有 Termux 且未授权 → 点开启自动运行一键授权（安装 adb → 无线调试配对 → pm grant），
 *    用户只需按系统弹窗点「同意 / 允许」；
 *  - 未安装 Termux / 系统低于 Android 11 / 授权失败 → 自动降级为遮罩方案：
 *    习刻内 Compose 灰度，其他应用用全屏半透明灰层（需悬浮窗 + 无障碍两项授权）。
 */
@Composable
fun EyeCareCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val container = context.appContainer
    val p = rememberGlassPalette()
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val setupState by container.eyeCareSetupManager.state.collectAsState()
    var overlayGranted by remember { mutableStateOf(canDrawOverlays(context)) }
    var serviceEnabled by remember { mutableStateOf(isEyeCareServiceEnabled(context)) }
    var permissionGranted by remember { mutableStateOf(EyeCareSystemGray.hasPermission(context)) }
    var systemGrayOn by remember { mutableStateOf(EyeCareSystemGray.isSystemGrayscaleOn(context)) }
    var termuxInstalled by remember { mutableStateOf(container.termuxCommandExecutor.isTermuxInstalled()) }

    fun refreshState() {
        overlayGranted = canDrawOverlays(context)
        serviceEnabled = isEyeCareServiceEnabled(context)
        permissionGranted = EyeCareSystemGray.hasPermission(context)
        systemGrayOn = EyeCareSystemGray.isSystemGrayscaleOn(context)
        termuxInstalled = container.termuxCommandExecutor.isTermuxInstalled()
    }

    val termuxPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // 无论是否授权都调用 start()：未授权时它会给出遮罩降级提示
        container.eyeCareSetupManager.start()
    }

    fun startSystemSetup() {
        refreshState()
        // 1) 已有权限：直接系统级真灰度
        if (permissionGranted) {
            EyeCareSystemGray.setSystemGrayscale(context, true)
            refreshState()
            return
        }
        // 2) 无 Termux / 系统不支持：start() 会自动写入降级说明并使用遮罩
        if (!termuxInstalled) {
            container.eyeCareSetupManager.start()
            return
        }
        // 3) 自动授权依赖无障碍服务操作设置页；未开启时先引导开启
        if (!serviceEnabled) {
            Toast.makeText(context, "请先开启「习刻 · 护眼灰度守护」无障碍服务", Toast.LENGTH_LONG).show()
            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                .onFailure { Toast.makeText(context, "打不开无障碍设置页", Toast.LENGTH_SHORT).show() }
            return
        }
        // 4) Termux RUN_COMMAND 运行时权限
        val hasTermuxPerm = runCatching {
            context.checkSelfPermission("com.termux.permission.RUN_COMMAND") == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!hasTermuxPerm) {
            runCatching { termuxPermissionLauncher.launch("com.termux.permission.RUN_COMMAND") }
                .onFailure { container.eyeCareSetupManager.start() }
            return
        }
        container.eyeCareSetupManager.start()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val useSystemGray = settings.eyeCareEnabled && permissionGranted && systemGrayOn
    val statusText = when {
        !settings.eyeCareEnabled -> "未开启：正常彩色显示"
        setupState.running -> "正在一键授权系统级真灰度…"
        useSystemGray -> "已开启：系统级真灰度（全设备生效）"
        setupState.failed || setupState.fallback -> "已开启：遮罩降级模式"
        !permissionGranted && termuxInstalled -> "已开启：遮罩模式（可点下方按钮尝试系统级真灰度）"
        else -> "已开启：习刻内灰度显示；切到其他应用时铺半透明护眼遮罩"
    }

    GlassSurface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "护眼灰度",
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                        fontSize = 16.sp, color = p.text
                    )
                    Text(
                        statusText,
                        fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Switch(
                    checked = settings.eyeCareEnabled,
                    onCheckedChange = { want ->
                        if (want) {
                            scope.launch {
                                container.settingsRepository.setEyeCareEnabled(true)
                                startSystemSetup()
                            }
                        } else {
                            container.eyeCareSetupManager.cancel()
                            scope.launch {
                                container.settingsRepository.setEyeCareEnabled(false)
                                if (EyeCareSystemGray.hasPermission(context)) {
                                    EyeCareSystemGray.setSystemGrayscale(context, false)
                                }
                                refreshState()
                            }
                        }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                )
            }

            if (setupState.message.isNotBlank() && !setupState.success) {
                Text(
                    setupState.message,
                    fontSize = 11.sp, lineHeight = 17.sp,
                    color = if (setupState.failed) p.accent else p.muted
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("降低对比度", fontSize = 14.sp, color = p.text)
                    Text(
                        if (useSystemGray) "系统级真灰度已全设备生效；额外降对比度仅遮罩方案可用"
                        else "在灰度基础上再轻微压平明暗反差，长时间阅读更柔和",
                        fontSize = 11.sp, color = p.muted
                    )
                }
                Switch(
                    checked = settings.eyeCareEnabled && settings.eyeCareReduceContrast,
                    enabled = settings.eyeCareEnabled && !useSystemGray,
                    onCheckedChange = { want ->
                        scope.launch { container.settingsRepository.setEyeCareReduceContrast(want) }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                )
            }

            Text(
                "自动授权（推荐）：本机装有 Termux 且无障碍已开启时，点开启会自动安装 adb、进入无线调试并完成授权，" +
                    "你只需按系统提示点「同意 / 允许」；成功后为全设备系统级真灰度，无需遮罩，耗电更低。\n" +
                    "遮罩降级：未安装 Termux、系统低于 Android 11 或授权失败时自动启用——习刻内灰度 + 其他应用半透明灰层（需下面两项授权）。",
                fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted
            )

            if (settings.eyeCareEnabled && !setupState.running && !useSystemGray) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        shape = RoundedCornerShape(12.dp),
                        onClick = { startSystemSetup() }
                    ) {
                        Text(
                            if (permissionGranted || termuxInstalled) "一键授权系统级真灰度（Termux 自动）"
                            else "重新检测 Termux / 系统灰度权限",
                            fontSize = 12.sp, color = p.text
                        )
                    }
                }
            }

            if (settings.eyeCareEnabled && setupState.running) {
                Text(
                    "请保持手机屏幕常亮：系统会在无线调试页面自动识别配对码并完成授权，回到习刻后自动切换为系统级真灰度。",
                    fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted
                )
            }

            if (settings.eyeCareEnabled && !useSystemGray) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PermissionLine(
                        text = if (overlayGranted) "① 悬浮窗权限已授予（其他应用遮罩）" else "① 授予「显示在其他应用上层」权限",
                        granted = overlayGranted,
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            }.onFailure { Toast.makeText(context, "打不开悬浮窗设置页", Toast.LENGTH_SHORT).show() }
                        }
                    )
                    PermissionLine(
                        text = if (serviceEnabled) "② 护眼灰度守护（无障碍）已开启（自动授权 / 前台感知）"
                        else "② 开启「习刻 · 护眼灰度守护」无障碍",
                        granted = serviceEnabled,
                        onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                                .onFailure { Toast.makeText(context, "打不开无障碍设置页", Toast.LENGTH_SHORT).show() }
                        }
                    )
                }
                if (!overlayGranted || !serviceEnabled) {
                    Text(
                        "未完成授权时：习刻内部灰度仍会生效，其他应用暂不遮罩。",
                        fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionLine(text: String, granted: Boolean, onClick: () -> Unit) {
    val p = rememberGlassPalette()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text,
            fontSize = 11.sp, lineHeight = 17.sp,
            color = if (granted) p.accent else p.muted,
            modifier = Modifier.weight(1f)
        )
        if (!granted) {
            TextButton(onClick = onClick) { Text("去授权", fontSize = 11.sp) }
        }
    }
}

private fun canDrawOverlays(context: Context): Boolean =
    runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

/** 护眼灰度守护无障碍服务是否已启用（系统里记录的是「包名/全类名」或「包名/.短类名」）。 */
private fun isEyeCareServiceEnabled(context: Context): Boolean {
    val raw = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    }.getOrNull().orEmpty()
    if (raw.isEmpty()) return false
    val full = "com.tomato.clock/com.tomato.clock.service.eyecare.EyeCareAccessibilityService"
    val short = "com.tomato.clock/.service.eyecare.EyeCareAccessibilityService"
    return raw.split(':').any { it.equals(full, true) || it.equals(short, true) }
}
