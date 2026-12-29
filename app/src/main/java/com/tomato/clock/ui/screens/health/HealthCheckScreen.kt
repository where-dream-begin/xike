package com.tomato.clock.ui.screens.health

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.tomato.clock.di.appContainer
import com.tomato.clock.service.health.KeepAliveAction
import com.tomato.clock.service.health.KeepAliveChecker
import com.tomato.clock.service.health.KeepAliveItem
import com.tomato.clock.ui.components.GlassButton
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.launch

@Composable
fun HealthCheckScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val scope = rememberCoroutineScope()
    val p = rememberGlassPalette()

    // 0.4.28：从系统设置返回后重新检测，避免状态一直停留在旧的「未通过」
    var refreshTick by remember { mutableIntStateOf(0) }
    var autostartConfirmed by remember { mutableStateOf(false) }
    LaunchedEffect(refreshTick) {
        autostartConfirmed = runCatching {
            container.settingsRepository.currentSnapshot().autostartConfirmed
        }.getOrDefault(false)
    }
    val items = remember(refreshTick, autostartConfirmed) {
        KeepAliveChecker(context, autostartConfirmed).check()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { refreshTick++ }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshTick++ }
    Column(modifier = Modifier.fillMaxSize()) {
        GlassTopbar(title = "保活自检", subtitle = "任何一项未通过，定时提醒都可能失灵", onBack = onClose)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items.forEach { item ->
                GlassSurface(modifier = Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(
                                text = item.title,
                                fontSize = 15.sp,
                                color = p.text,
                                modifier = Modifier.weight(1f)
                            )
                            GlassTag(if (item.satisfied) "已通过" else "未通过", if (item.satisfied) InkToneKind.Success else InkToneKind.Warning)
                        }
                        Text(text = item.description, fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
                        if (item.action != KeepAliveAction.NONE) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GlassPillButton(
                                    text = item.actionLabel,
                                    onClick = {
                                        runAction(context, item, notificationLauncher)
                                        refreshTick++
                                    },
                                    active = true
                                )
                                // 0.4.28：自启动状态无法程序化读取，用户开启后手动确认
                                if (item.id == "autostart" && item.canConfirmManually) {
                                    GlassPillButton(
                                        text = "我已开启自启动",
                                        onClick = {
                                            scope.launch {
                                                container.settingsRepository.setAutostartConfirmed(true)
                                                refreshTick++
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassButton(text = "完成", onClick = onClose)
                GlassPillButton(text = "不再提醒", onClick = {
                    scope.launch { container.settingsRepository.markOnboardingDone() }
                    onClose()
                })
            }
        }
    }
}

private fun runAction(
    context: Context,
    item: KeepAliveItem,
    launcher: androidx.activity.result.ActivityResultLauncher<String>
) {
    when (item.action) {
        KeepAliveAction.REQUEST_NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        KeepAliveAction.OPEN_EXACT_ALARM_SETTINGS ->
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
            )
        KeepAliveAction.OPEN_BATTERY_SETTINGS ->
            // 0.4.37：按手机厂商优先打开对应的电池/后台管理页，失败回退系统白名单列表
            KeepAliveChecker(context).openBatterySettings()
        KeepAliveAction.OPEN_AUTOSTART_HINT -> {
            // 0.4.28：按手机厂商匹配对应自启动页，失败时兜底应用详情页
            KeepAliveChecker(context).openAutostartSettings()
        }
        KeepAliveAction.NONE -> Unit
    }
}
