package com.tomato.clock.ui.screens.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.backup.BackupViewModel
import com.tomato.clock.domain.strict.StrictExternalFlow
import com.tomato.clock.ui.components.GlassButton
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassOutlineButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.theme.rememberGlassPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 数据备份卡片（玻璃版）：SAF 导出/导入 + 上次导出时间（000 §4.5 zip 结构） */
@Composable
fun BackupSection(vm: BackupViewModel) {
    val context = LocalContext.current
    val container = context.appContainer
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val needsPassword by vm.needsPassword.collectAsState()
    val p = rememberGlassPalette()
    var showExportDialog by remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf("") }
    var pendingExportPassword by remember { mutableStateOf<String?>(null) }
    var importPassword by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        StrictExternalFlow.end()
        val pwd = pendingExportPassword
        pendingExportPassword = null
        uri?.let { vm.exportBackup(it.toString(), pwd) }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> StrictExternalFlow.end(); uri?.let { vm.importBackup(it.toString()) } }

    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("数据备份", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.text)
            GlassHairline()
            Text(
                text = "上次导出：" + if (settings.backupLastExportAt == 0L) "从未导出"
                    else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
                        .format(Date(settings.backupLastExportAt)),
                fontSize = 13.sp,
                color = p.muted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassButton(text = "导出备份", onClick = { showExportDialog = true })
                GlassOutlineButton(text = "导入恢复", onClick = {
                    StrictExternalFlow.begin()
                    importLauncher.launch(arrayOf("application/zip"))
                })
            }
            Text(
                text = "导出时可设置口令加密整包（AES-GCM）；口令不会保存，忘记口令将无法恢复。",
                fontSize = 11.sp, lineHeight = 17.sp, color = p.muted
            )
        }
    }

    // 0.4.23：导出前选择是否用口令加密（留空 = 明文 ZIP，与旧备份兼容）
    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("导出备份") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "备份包含全部学习数据、消费记录与照片。建议设置口令加密；留空则导出为未加密 ZIP。",
                        fontSize = 12.sp, lineHeight = 18.sp, color = p.muted
                    )
                    OutlinedTextField(
                        value = exportPassword,
                        onValueChange = { exportPassword = it },
                        label = { Text("加密口令（可留空）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val pwd = exportPassword.takeIf { it.isNotBlank() }
                    pendingExportPassword = pwd
                    exportPassword = ""
                    showExportDialog = false
                    val name = "tomato_backup_" +
                        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(Date()) + ".zip"
                    StrictExternalFlow.begin()
                    exportLauncher.launch(name)
                }) { Text(if (exportPassword.isBlank()) "不加密导出" else "加密导出") }
            },
            dismissButton = { TextButton(onClick = { showExportDialog = false; exportPassword = "" }) { Text("取消") } }
        )
    }

    // 0.4.23：选中的是加密备份时补输口令后重试
    if (needsPassword) {
        AlertDialog(
            onDismissRequest = { vm.cancelImportPassword(); importPassword = "" },
            title = { Text("输入备份口令") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("这个备份已用口令加密，请输入导出时设置的口令。", fontSize = 12.sp, color = p.muted)
                    OutlinedTextField(
                        value = importPassword,
                        onValueChange = { importPassword = it },
                        label = { Text("备份口令") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = importPassword.isNotEmpty(),
                    onClick = {
                        val pwd = importPassword
                        importPassword = ""
                        vm.submitImportPassword(pwd)
                    }
                ) { Text("解密并恢复") }
            },
            dismissButton = {
                TextButton(onClick = { vm.cancelImportPassword(); importPassword = "" }) { Text("取消") }
            }
        )
    }
}
