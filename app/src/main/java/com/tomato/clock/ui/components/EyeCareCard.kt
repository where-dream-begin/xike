package com.tomato.clock.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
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
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.launch

/**
 * 0.4.47 护眼灰度模式开关卡片：
 *  - 本应用：灰度 + 降亮度 + 可选轻微降对比（直接生效）；
 *  - 其他应用：需要「显示在其他应用上层」权限 + 无障碍前台感知（实时识别前台包名，本应用前台不铺遮罩）。
 */
@Composable
fun EyeCareCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val container = context.appContainer
    val p = rememberGlassPalette()
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    var overlayGranted by remember { mutableStateOf(canDrawOverlays(context)) }
    var serviceEnabled by remember { mutableStateOf(isEyeCareServiceEnabled(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = canDrawOverlays(context)
                serviceEnabled = isEyeCareServiceEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
                        if (settings.eyeCareEnabled) "已开启：习刻内灰度显示；切到其他应用时铺半透明护眼遮罩"
                        else "未开启：正常彩色显示",
                        fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Switch(
                    checked = settings.eyeCareEnabled,
                    onCheckedChange = { want ->
                        scope.launch { container.settingsRepository.setEyeCareEnabled(want) }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("降低对比度", fontSize = 14.sp, color = p.text)
                    Text(
                        "在灰度基础上再轻微压平明暗反差，长时间阅读更柔和",
                        fontSize = 11.sp, color = p.muted
                    )
                }
                Switch(
                    checked = settings.eyeCareEnabled && settings.eyeCareReduceContrast,
                    enabled = settings.eyeCareEnabled,
                    onCheckedChange = { want ->
                        scope.launch { container.settingsRepository.setEyeCareReduceContrast(want) }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                )
            }
            Text(
                "本应用：直接灰度 + 降亮度（可叠加降对比度）。\n其他应用：系统不允许改写别人的画面，采用全屏半透明中性灰遮罩模拟降饱和/降对比；需要下面两项授权。",
                fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted
            )
            if (settings.eyeCareEnabled) {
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
                        text = if (serviceEnabled) "② 护眼灰度守护（无障碍）已开启（实时感知前台应用）" else "② 开启「习刻 · 护眼灰度守护」无障碍",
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
