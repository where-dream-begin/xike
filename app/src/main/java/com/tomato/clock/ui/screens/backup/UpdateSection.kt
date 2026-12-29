package com.tomato.clock.ui.screens.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tomato.clock.di.appContainer
import com.tomato.clock.service.update.UpdateChecker
import com.tomato.clock.service.update.UpdateDownloader
import com.tomato.clock.service.update.UpdateInfo
import com.tomato.clock.ui.components.GlassButton
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb)
    return String.format(Locale.US, "%.1f MB", kb / 1024.0)
}

private fun canInstallPackages(context: Context): Boolean =
    runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

private fun openUnknownSourcesSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** 启动系统安装器；未授予「安装未知应用」时先跳转授权页并返回 false。 */
private fun launchInstaller(context: Context, file: File): Boolean {
    if (!file.exists()) return false
    if (!canInstallPackages(context)) {
        openUnknownSourcesSettings(context)
        return false
    }
    return runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

/**
 * 0.4.23 更新检查卡片，0.4.51 升级为应用内下载更新：
 * 显示实时进度条，下载完成校验安装包后自动拉起系统安装器；
 * 首次安装需授予「安装未知应用」，授权返回后自动继续安装。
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
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<UpdateDownloader.Progress?>(null) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var installMessage by remember { mutableStateOf<String?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var downloadedPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingInstallPath by rememberSaveable { mutableStateOf<String?>(null) }

    fun openUrl(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun tryInstall(file: File) {
        if (!file.exists()) {
            downloadedPath = null
            pendingInstallPath = null
            downloadError = "安装包已失效，请重新下载"
            return
        }
        pendingInstallPath = file.absolutePath
        if (launchInstaller(context, file)) {
            pendingInstallPath = null
            installMessage = "已打开系统安装器，请按提示完成安装"
        } else {
            installMessage = if (canInstallPackages(context)) {
                "无法启动系统安装器，请点击「重新安装」重试"
            } else {
                "请允许「安装未知应用」后返回，将自动继续安装"
            }
        }
    }

    // 从「安装未知应用」授权页返回时，若已拿到安装包与权限，自动继续安装
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val pending = pendingInstallPath ?: return@LifecycleEventObserver
                val file = File(pending)
                if (!file.exists()) {
                    pendingInstallPath = null
                    if (!downloading) installMessage = null
                } else if (canInstallPackages(context)) {
                    pendingInstallPath = null
                    if (launchInstaller(context, file)) {
                        installMessage = "已打开系统安装器，请按提示完成安装"
                    } else {
                        installMessage = "无法启动系统安装器，请点击「重新安装」重试"
                    }
                } else {
                    installMessage = "尚未允许「安装未知应用」，授权后返回即可继续安装"
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun startDownload(info: UpdateInfo) {
        if (downloading) return
        downloading = true
        progress = null
        downloadError = null
        installMessage = "正在连接下载服务器…"
        downloadedPath = null
        pendingInstallPath = null
        downloadJob = scope.launch {
            try {
                val file = UpdateDownloader.download(
                    context = context.applicationContext,
                    info = info,
                    mirrorFirst = settings.updateMirrorFirst,
                    onProgress = { p0 -> withContext(Dispatchers.Main) { progress = p0 } }
                )
                downloading = false
                downloadJob = null
                progress = UpdateDownloader.Progress(file.length(), file.length())
                downloadedPath = file.absolutePath
                installMessage = "下载完成，正在启动安装…"
                tryInstall(file)
            } catch (c: CancellationException) {
                downloading = false
                downloadJob = null
                progress = null
                installMessage = "已取消下载"
                throw c
            } catch (t: Throwable) {
                downloading = false
                downloadJob = null
                progress = null
                installMessage = null
                downloadError = "下载失败：${t.message ?: "网络不可用"}（可切换镜像优先后重试）"
            }
        }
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
                    Text("检查更新与下载安装包时先尝试国内可访问的镜像，失败自动回退 GitHub", fontSize = 11.sp, color = p.muted)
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
                        if (checking || downloading) return@GlassButton
                        checking = true
                        notice = null
                        update = null
                        downloadError = null
                        installMessage = null
                        downloadedPath = null
                        pendingInstallPath = null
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
                    enabled = !checking && !downloading
                )
                GlassPillButton(text = "打开仓库", onClick = { openUrl(UpdateChecker.GITHUB_REPO_URL) })
            }
            notice?.let { Text(it, fontSize = 12.sp, color = p.accent) }
            update?.let { info ->
                Text(
                    text = (if (info.notes.isBlank()) "点击下方按钮下载新版本，下载完成后会自动启动安装。" else info.notes).take(400),
                    fontSize = 11.5.sp, lineHeight = 17.sp, color = p.muted
                )
                if (downloading) {
                    val prog = progress
                    val fraction = prog?.fraction
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = p.accentTop,
                            trackColor = p.chipFill
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = p.accentTop,
                            trackColor = p.chipFill
                        )
                    }
                    val bytesText = prog?.let { pr ->
                        if (pr.totalBytes > 0) {
                            "${formatBytes(pr.downloadedBytes)} / ${formatBytes(pr.totalBytes)}"
                        } else {
                            "已下载 ${formatBytes(pr.downloadedBytes)}"
                        }
                    } ?: "正在连接下载服务器…"
                    val pctText = fraction?.let { " · ${(it * 100).toInt()}%" } ?: ""
                    Text("$bytesText$pctText", fontSize = 11.5.sp, color = p.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlassPillButton(
                            text = "取消下载",
                            onClick = {
                                downloadJob?.cancel()
                                downloadJob = null
                            }
                        )
                    }
                } else {
                    val downloadedFile = downloadedPath?.let { File(it) }?.takeIf { it.exists() }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (downloadedFile != null) {
                            GlassButton(
                                text = "重新安装 v${info.version}",
                                onClick = { tryInstall(downloadedFile) }
                            )
                        } else {
                            GlassButton(
                                text = "下载并安装 v${info.version}",
                                onClick = { startDownload(info) }
                            )
                        }
                        GlassPillButton(text = "浏览器下载", onClick = { openUrl(info.downloadUrl) })
                    }
                }
                installMessage?.let { Text(it, fontSize = 12.sp, color = p.accent) }
                downloadError?.let { Text(it, fontSize = 12.sp, color = p.accent) }
            }
        }
    }
}
