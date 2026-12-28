package com.tomato.clock.domain.backup

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.data.backup.BackupManager
import com.tomato.clock.di.appContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 备份导出/导入入口（018 §3.4：SAF uri ↔ 缓存文件 ↔ BackupManager） */
class BackupViewModel(private val context: Context) : ViewModel() {

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun exportBackup(uriString: String) {
        viewModelScope.launch {
            val cache = File(context.cacheDir, "backup_tmp.zip")
            val result = context.appContainer.backupManager.exportTo(cache)
            if (!result.success) {
                _message.value = result.message
                return@launch
            }
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(Uri.parse(uriString))?.use { out ->
                        cache.inputStream().use { it.copyTo(out) }
                    } ?: error("无法打开目标文件")
                    cache.delete()
                }.isSuccess
            }
            _message.value = if (copied) result.message else "导出失败：无法写入所选位置"
        }
    }

    fun importBackup(uriString: String) {
        viewModelScope.launch {
            val cache = File(context.cacheDir, "backup_tmp.zip")
            val staged = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(uriString))?.use { input ->
                        cache.outputStream().use { input.copyTo(it) }
                    } ?: error("无法读取所选文件")
                }.isSuccess
            }
            if (!staged) {
                _message.value = "备份文件无效：无法读取所选文件"
                return@launch
            }
            val result = context.appContainer.backupManager.importFrom(cache)
            cache.delete()
            _message.value = when (result) {
                is BackupManager.ImportResult.Success -> result.message
                is BackupManager.ImportResult.Failure -> result.message
            }
        }
    }

    fun dismissMessage() {
        _message.value = null
    }
}
