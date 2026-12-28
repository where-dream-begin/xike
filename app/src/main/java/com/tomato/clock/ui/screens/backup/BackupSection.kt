package com.tomato.clock.ui.screens.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
    val p = rememberGlassPalette()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> StrictExternalFlow.end(); uri?.let { vm.exportBackup(it.toString()) } }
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
                GlassButton(text = "导出备份", onClick = {
                    val name = "tomato_backup_" +
                        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(Date()) + ".zip"
                    StrictExternalFlow.begin()
                    exportLauncher.launch(name)
                })
                GlassOutlineButton(text = "导入恢复", onClick = {
                    StrictExternalFlow.begin()
                    importLauncher.launch(arrayOf("application/zip"))
                })
            }
        }
    }
}
