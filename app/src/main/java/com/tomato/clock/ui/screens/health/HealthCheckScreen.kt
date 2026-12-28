package com.tomato.clock.ui.screens.health

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

private val AUTOSTART_COMPONENTS = listOf(
    "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
    "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
    "com.coloros.safecenter/com.coloros.safecenter.permission.startup.StartupAppListActivity",
    "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
    "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"
)

@Composable
fun HealthCheckScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val scope = rememberCoroutineScope()
    val items = remember { KeepAliveChecker(context).check() }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val p = rememberGlassPalette()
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
                            GlassPillButton(text = "去处理", onClick = { runAction(context, item, notificationLauncher) }, active = true)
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
    launcher: ActivityResultLauncher<String>
) {
    when (item.action) {
        KeepAliveAction.REQUEST_NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        KeepAliveAction.OPEN_EXACT_ALARM_SETTINGS ->
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
            )
        KeepAliveAction.OPEN_BATTERY_SETTINGS ->
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        KeepAliveAction.OPEN_AUTOSTART_HINT -> {
            val opened = AUTOSTART_COMPONENTS.map { comp ->
                Intent().setClassName(comp.substringBefore("/"), comp.substringAfter("/"))
            }.firstOrNull { it.resolveActivity(context.packageManager) != null }
            if (opened != null) context.startActivity(opened)
            else context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            )
        }
        KeepAliveAction.NONE -> Unit
    }
}
