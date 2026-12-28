package com.tomato.clock.ui.components

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.tomato.clock.domain.strict.StrictModeGate
import com.tomato.clock.service.strict.StrictDnd
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 0.4.2 严格模式开关卡片（首页与设置共用）。
 *
 * 规则：
 *  - 打开时只给一次提示，确认后才生效（确认后由 MainActivity 执行屏幕固定 + 拦截返回）；
 *  - 关闭必须等 5 秒倒计时走完才能确认——关掉之后就没有任何强制力了；
 *  - 解锁口径见 [StrictModeGate]：今日待办清空就自动解除；往期遗留不拦人。
 */
@Composable
fun StrictModeCard(modifier: Modifier = Modifier, dense: Boolean = false) {
    val context = LocalContext.current
    val container = context.appContainer
    val p = rememberGlassPalette()
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val todos by container.pomodoroContainer.todoRepository.observeTodos().collectAsState(initial = emptyList())
    val enabled = settings.strictModeEnabled
    val now = System.currentTimeMillis()
    val pending = StrictModeGate.pending(todos, now)

    // 0.4.3：两项系统授权的实时状态（从系统设置页返回时刷新）
    var dndAccess by remember { mutableStateOf(StrictDnd.hasAccess(context)) }
    var guardOn by remember { mutableStateOf(isGuardEnabled(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                dndAccess = StrictDnd.hasAccess(context)
                guardOn = isGuardEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showEnableDialog by remember { mutableStateOf(false) }
    var showDisableDialog by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(5) }

    // 关闭前的 5 秒警告：倒计时归零前不允许点确认
    LaunchedEffect(showDisableDialog) {
        if (!showDisableDialog) return@LaunchedEffect
        countdown = 5
        while (countdown > 0) {
            delay(1000)
            countdown -= 1
        }
    }

    GlassSurface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(if (dense) 14.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "严格模式",
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                        fontSize = if (dense) 15.sp else 16.sp, color = p.text
                    )
                    Text(
                        if (enabled) "已开启：桌面和其他应用都会被拦回，通知自动静音"
                        else "未开启：可以随时离开应用",
                        fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Spacer(Modifier.height(0.dp))
                Switch(
                    checked = enabled,
                    onCheckedChange = { want ->
                        if (want == enabled) return@Switch
                        if (want) showEnableDialog = true else showDisableDialog = true
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                )
            }
            Text(
                StrictModeGate.summary(todos, now),
                fontSize = 11.5.sp, lineHeight = 18.sp,
                color = if (pending.isEmpty()) p.accent else p.muted
            )
            if (enabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassTag("剩余 ${pending.size} 条未完成", if (pending.isEmpty()) InkToneKind.Accent else InkToneKind.Warning)
                    GlassTag("屏幕固定中", InkToneKind.Neutral)
                }
            }
            Text(
                "开启后应用会固定在主屏：返回键被拦截、切到后台会被拉回，今日待办完成后自动解除。",
                fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted
            )
            Text(
                "最高等级：因桌面、其他应用、系统设置都被拉回，想离开只能先在这里关闭开关（关闭要等 5 秒）。",
                fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted
            )
            if (enabled) {
                // 0.4.3 最高等级：拦住桌面/其他应用的出口 + 自动勿扰，需要两项系统授权
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "最高等级还需要两项系统授权：",
                        fontSize = 10.5.sp, lineHeight = 17.sp, color = p.muted
                    )
                    PermissionRow(
                        text = if (guardOn) "① 严格守护（无障碍）已授权" else "① 开启「习刻 · 严格守护」无障碍",
                        granted = guardOn,
                        onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                                .onFailure { Toast.makeText(context, "打不开无障碍设置页", Toast.LENGTH_SHORT).show() }
                        }
                    )
                    PermissionRow(
                        text = if (dndAccess) "② 勿扰权限已授予（锁定时自动静音）" else "② 授予「勿扰权限」（锁定时自动静音）",
                        granted = dndAccess,
                        onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                                .onFailure { Toast.makeText(context, "打不开勿扰权限设置页", Toast.LENGTH_SHORT).show() }
                        }
                    )
                }
            }
        }
    }

    if (showEnableDialog) {
        AlertDialog(
            onDismissRequest = { showEnableDialog = false },
            title = { Text("开启严格模式？", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "开启后，在完成今日目标待办前你将无法退出该应用：返回键会被拦截，切到桌面或其他应用会被立刻拉回，" +
                        "系统通知自动静音（勿扰）。\n\n唯一出口是在这里关闭严格模式（关闭要等 5 秒）。" +
                        "当前还剩 ${pending.size} 条未完成。",
                    fontSize = 13.sp, lineHeight = 21.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showEnableDialog = false
                    scope.launch { container.settingsRepository.setStrictModeEnabled(true) }
                }) { Text("开启并锁定") }
            },
            dismissButton = {
                TextButton(onClick = { showEnableDialog = false }) { Text("先不用") }
            }
        )
    }

    if (showDisableDialog) {
        AlertDialog(
            onDismissRequest = { showDisableDialog = false },
            title = { Text("关闭严格模式", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "关闭后强制锁定立即失效，今天剩余的 ${pending.size} 条待办不会再阻拦你。",
                        fontSize = 13.sp, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        if (countdown > 0) "${countdown} 秒后才能确认关闭（给自己一个反悔的机会）"
                        else "现在可以确认关闭了。",
                        fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = countdown == 0,
                    onClick = {
                        showDisableDialog = false
                        scope.launch { container.settingsRepository.setStrictModeEnabled(false) }
                    }
                ) {
                    Text(if (countdown > 0) "确认关闭（${countdown}s）" else "确认关闭")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisableDialog = false }) { Text("继续锁着") }
            }
        )
    }
}

/** 授权状态一行：左侧说明 + 右侧「去授权 / 已开启」 */
@Composable
private fun PermissionRow(text: String, granted: Boolean, onClick: () -> Unit) {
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

/** 严格守护无障碍服务是否已启用（系统里记录的是 "包名/全类名"） */
private fun isGuardEnabled(context: android.content.Context): Boolean {
    val raw = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    }.getOrNull().orEmpty()
    if (raw.isEmpty()) return false
    val target = "com.tomato.clock/com.tomato.clock.service.strict.StrictGuardAccessibilityService"
    val short = "com.tomato.clock/.service.strict.StrictGuardAccessibilityService"
    return raw.split(':').any { it.equals(target, true) || it.equals(short, true) }
}
