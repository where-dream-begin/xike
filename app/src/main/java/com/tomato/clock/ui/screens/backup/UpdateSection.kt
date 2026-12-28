package com.tomato.clock.ui.screens.backup

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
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
import com.tomato.clock.di.appContainer
import com.tomato.clock.service.update.UpdateChecker
import com.tomato.clock.service.update.UpdateInfo
import com.tomato.clock.ui.components.GlassButton
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 0.4.23 更新检查卡片：当前版本、自动检查开关、大陆镜像优先开关与手动检查。
 * 只提示并打开下载/仓库页面，不在后台静默安装。
 */
@Composable
fun UpdateSection(appVersion: String) {
    val context = LocalContext.current
    val container = context.appContainer
    val settings by container.settingsRepository.settings.collectAsState(initial = com.tomato.clock.data.datastore.AppSettings())
    val p = rememberGlassPalette()
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }

    fun openUrl(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("版本更新", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.text)
            GlassHairline()
            Text(
                "当前版本：v$appVersion · 仓库 ${UpdateChecker.REPO}",
                fontSize = 12.5.sp, color = p.muted
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("自动检查更新", fontSize = 14.sp, color = p.text)
                    Text("每天检查一次，发现新版本发通知（每个版本只提示一次）", fontSize = 11.sp, color = p.muted)
                }
                Switch(
                    checked = settings.updateAutoCheck,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            container.settingsRepository.setUpdatePrefs(enabled, settings.updateMirrorFirst)
                        }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("大陆镜像优先", fontSize = 14.sp, color = p.text)
                    Text("检查更新时先尝试国内可访问的镜像接口，失败自动回退 GitHub", fontSize = 11.sp, color = p.muted)
                }
                Switch(
                    checked = settings.updateMirrorFirst,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            container.settingsRepository.setUpdatePrefs(settings.updateAutoCheck, enabled)
                        }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassButton(
                    text = if (checking) "检查中…" else "检查更新",
                    onClick = {
                        if (checking) return@GlassButton
                        checking = true
                        notice = null
                        update = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                UpdateChecker.check(appVersion, settings.updateMirrorFirst)
                            }
                            checking = false
                            result.onSuccess { info ->
                                if (UpdateChecker.isNewer(appVersion, info.version)) {
                                    update = info
                                    notice = "发现新版本 v${info.version}"
                                } else {
                                    notice = "当前已是最新版本 v$appVersion"
                                }
                            }.onFailure { e ->
                                notice = "检查失败：${e.message ?: "网络不可用"}（可切换镜像优先后重试）"
                            }
                        }
                    },
                    enabled = !checking
                )
                GlassPillButton(text = "打开仓库", onClick = { openUrl(UpdateChecker.GITHUB_REPO_URL) })
            }
            notice?.let { Text(it, fontSize = 12.sp, color = p.accent) }
            update?.let { info ->
                Text(
                    text = (if (info.notes.isBlank()) "点击下方按钮前往下载新版本。" else info.notes).take(400),
                    fontSize = 11.5.sp, lineHeight = 17.sp, color = p.muted
                )
                GlassButton(text = "前往下载 v${info.version}", onClick = { openUrl(info.downloadUrl) })
            }
        }
    }
}
