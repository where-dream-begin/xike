package com.tomato.clock.data.backup

import android.content.Context
import androidx.room.withTransaction
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.datastore.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupManager(
    private val context: Context,
    private val database: AppDatabase,
    private val settingsRepository: SettingsRepository
) {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    data class ExportResult(val success: Boolean, val message: String)

    /** 导出 zip 到目标 OutputStream 的源头文件（SAF：先写缓存文件再拷贝到目标 uri） */
    suspend fun exportTo(cacheFile: File, password: String? = null): ExportResult = withContext(Dispatchers.IO) {
        val encrypt = !password.isNullOrBlank()
        val plainFile = if (encrypt) File(cacheFile.parentFile, cacheFile.name + ".plain.tmp") else cacheFile
        try {
            val dto = collectDto()
            ZipOutputStream(plainFile.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("backup.json"))
                zip.write(json.encodeToString(BackupFileDto.serializer(), dto).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                val photosDir = File(context.filesDir, "photos")
                photosDir.listFiles()?.forEach { file ->
                    zip.putNextEntry(ZipEntry("photos/${file.name}"))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            if (encrypt) {
                // 0.4.23：用口令加密整包 ZIP（PBKDF2 + AES-GCM），口令只驻留内存
                BackupCipher.encryptFile(plainFile, cacheFile, password!!)
                plainFile.delete()
            }
            settingsRepository.markBackupExported(System.currentTimeMillis())
            ExportResult(
                true,
                "导出成功${if (encrypt) "（已加密）" else ""}：${dto.todos.size} 条待办、${dto.notePhotos.size} 张笔记"
            )
        } catch (e: Exception) {
            if (plainFile != cacheFile) plainFile.delete()
            ExportResult(false, "导出失败：${e.message}")
        }
    }

    /** 0.4.23：判断所选文件是否为口令加密备份（供导入流程决定是否弹口令框） */
    fun isEncryptedBackup(zipFile: File): Boolean = BackupCipher.isEncrypted(zipFile)

    private suspend fun collectDto(): BackupFileDto {
        val db = database
        val s = settingsRepository.currentSnapshot()
        return BackupFileDto(
            exportedAt = System.currentTimeMillis(),
            todos = db.todoDao().getAll().map { BackupMapper.toDto(it) },
            pomodoroSessions = db.pomodoroDao().getAll().map { BackupMapper.toDto(it) },
            sleepLogs = db.sleepDao().getAll().map { BackupMapper.toDto(it) },
            notePhotos = db.notePhotoDao().getAll().map { BackupMapper.toDto(it) },
            reviewCards = db.reviewCardDao().getAll().map { BackupMapper.toDto(it) },
            reviewLogs = db.reviewLogDao().getByRange(0, Long.MAX_VALUE).map { BackupMapper.toDto(it) },
            budgetEntries = db.budgetDao().getAllEntries().map { BackupMapper.toDto(it) },
            budgetPlans = db.budgetDao().getAllPlans().map { BackupMapper.toDto(it) },
            studyReports = db.studyReportDao().getAll().map { BackupMapper.toDto(it) },
            whitelistApps = db.whitelistDao().getAll().map { BackupMapper.toDto(it) },
            // 0.4.18：补齐新表（目标/聊天记忆/学科空间/规划/知识点/长期记忆/学科）
            goals = db.goalDao().getAll().map { BackupMapper.toDto(it) },
            chatMessages = db.chatDao().getAll().map { BackupMapper.toDto(it) },
            chatSummaries = db.chatSummaryDao().getAll().map { BackupMapper.toDto(it) },
            userState = db.userStateDao().get()?.let { BackupMapper.toDto(it) },
            workspaceDocs = collectWorkspaceDocs(),
            goalPlans = db.goalPlanDao().getAll().map { BackupMapper.toDto(it) },
            knowledgePoints = db.knowledgeDao().getAllOnce().map { BackupMapper.toDto(it) },
            todoKnowledge = db.knowledgeDao().allRefs().map { BackupMapper.toDto(it) },
            replanLogs = db.replanLogDao().getAll().map { BackupMapper.toDto(it) },
            aiMemories = db.aiMemoryDao().getAll().map { BackupMapper.toDto(it) },
            subjects = db.subjectDao().getAll().map { BackupMapper.toDto(it) },
            settings = BackupSettingsDto(
                pomodoro_focus_minutes = s.pomodoroFocusMinutes,
                pomodoro_break_minutes = s.pomodoroBreakMinutes,
                daily_summary_time = s.dailySummaryTime,
                daily_summary_fallback_time = s.dailySummaryFallbackTime,
                daily_summary_auto = s.dailySummaryAuto,
                reminder_enabled = s.reminderEnabled,
                focus_confirm_seconds = s.focusConfirmSeconds,
                focus_capsule_enabled = s.focusCapsuleEnabled,
                todo_sort_mode = s.todoSortMode,
                budget_alert_date = s.budgetAlertDate
            )
        )
    }

    /** 0.4.18：分段读取工作空间全文，避免超大文档整行 SELECT 触发 CursorWindow 限制 */
    private suspend fun collectWorkspaceDocs(): List<BackupWorkspaceDocDto> {
        val dao = database.workspaceDao()
        return dao.getAllMetaForBackup().map { meta ->
            val full = StringBuilder()
            var start = 1
            while (true) {
                val chunk = dao.contentSlice(meta.id, start, WORKSPACE_BACKUP_CHUNK) ?: break
                if (chunk.isEmpty()) break
                full.append(chunk)
                // 0.4.70：SQL 偏移按码点计数，含增补字符时不能用 UTF-16 length 推进/判尾
                val codePoints = chunk.codePointCount(0, chunk.length)
                if (codePoints < WORKSPACE_BACKUP_CHUNK) break
                start += codePoints
            }
            BackupMapper.toDto(meta.copy(content = full.toString()))
        }
    }

    sealed interface ImportResult {
        data class Success(val message: String) : ImportResult
        data class Failure(val message: String) : ImportResult
    }

    /** 导入：单事务；失败全回滚。加密备份需传入导出时设置的口令 */
    suspend fun importFrom(zipFile: File, password: String? = null): ImportResult = withContext(Dispatchers.IO) {
        if (!BackupCipher.isEncrypted(zipFile)) return@withContext importPlainZip(zipFile)
        if (password.isNullOrBlank()) {
            return@withContext ImportResult.Failure("该备份已加密，请输入导出时设置的口令")
        }
        val temp = File(zipFile.parentFile, zipFile.name + ".dec.tmp")
        try {
            try {
                BackupCipher.decryptFile(zipFile, temp, password)
            } catch (e: Exception) {
                return@withContext ImportResult.Failure("口令错误或备份已损坏，无法解密")
            }
            importPlainZip(temp)
        } finally {
            temp.delete()
        }
    }

    private suspend fun importPlainZip(zipFile: File): ImportResult {
        var backup: BackupFileDto? = null
        val photoFiles = mutableMapOf<String, ByteArray>()
        return try {
            ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                var entryCount = 0
                var totalBytes = 0L
                while (entry != null) {
                    entryCount++
                    if (entryCount > MAX_IMPORT_ENTRIES) {
                        throw BackupLimitExceeded("备份文件无效：条目过多（超过 $MAX_IMPORT_ENTRIES 个）")
                    }
                    if (!entry.isDirectory) {
                        when {
                            entry.name == "backup.json" -> {
                                val bytes = readEntryLimited(zip, MAX_JSON_BYTES, totalBytes)
                                totalBytes += bytes.size
                                backup = json.decodeFromString(
                                    BackupFileDto.serializer(), bytes.toString(Charsets.UTF_8)
                                )
                            }
                            entry.name.startsWith("photos/") -> {
                                val bytes = readEntryLimited(zip, MAX_PHOTO_BYTES, totalBytes)
                                totalBytes += bytes.size
                                photoFiles[entry.name.removePrefix("photos/")] = bytes
                            }
                        }
                    }
                    entry = zip.nextEntry
                }
            }
            val dto = backup ?: return ImportResult.Failure("备份文件无效：缺少 backup.json")
            if (dto.schemaVersion != 1) return ImportResult.Failure("备份版本不兼容（schema=${dto.schemaVersion}）")

            restore(dto, photoFiles)
            // 0.4.23：恢复后统一通过排程中枢同步总结闹钟/健康排程/小组件
            runCatching { com.tomato.clock.service.schedule.SystemScheduleHub.resyncAll(context, "backup_restore") }
            ImportResult.Success(
                "恢复完成：${dto.todos.size} 条待办、${dto.notePhotos.size} 张照片、" +
                    "${dto.goals.size} 个目标、${dto.workspaceDocs.size} 份资料。" +
                    "AI Key 未包含在备份中，请重新配置。"
            )
        } catch (e: BackupLimitExceeded) {
            ImportResult.Failure(e.message ?: "备份文件过大")
        } catch (e: kotlinx.serialization.SerializationException) {
            ImportResult.Failure("备份文件无效：JSON 解析失败")
        } catch (e: Exception) {
            ImportResult.Failure("导入失败：${e.message}")
        }
    }

    private class BackupLimitExceeded(message: String) : Exception(message)

    /** 0.4.18：有上限地读取 zip 条目，防 zip 炸弹/超大备份把内存与存储打满 */
    private fun readEntryLimited(input: java.io.InputStream, perEntryLimit: Long, totalUsed: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var entryBytes = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n == 0) continue
            entryBytes += n
            if (entryBytes > perEntryLimit) {
                throw BackupLimitExceeded("备份文件过大：单个条目超过 ${perEntryLimit / 1024 / 1024} MB")
            }
            if (totalUsed + entryBytes > MAX_TOTAL_BYTES) {
                throw BackupLimitExceeded("备份文件过大：解压后超过 ${MAX_TOTAL_BYTES / 1024 / 1024} MB")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private suspend fun restore(dto: BackupFileDto, photoFiles: Map<String, ByteArray>) {
        val db = database
        db.withTransaction {
            db.todoDao().clearAll()
            db.pomodoroDao().clearAll()
            db.sleepDao().clearAll()
            db.notePhotoDao().clearAll()
            db.reviewCardDao().clearAll()
            db.reviewLogDao().clearAll()
            db.budgetDao().clearAllEntries()
            db.budgetDao().clearAllPlans()
            db.studyReportDao().clearAll()
            db.whitelistDao().clearAll()
            // 0.4.18：新表一并清空重建，保证恢复后是完整快照而不是新旧数据混杂
            db.goalDao().clearAll()
            db.chatDao().clearAll()
            db.chatSummaryDao().clearAll()
            db.userStateDao().clearAll()
            db.workspaceDao().clearAll()
            db.goalPlanDao().clearAll()
            db.knowledgeDao().clearRefs()
            db.knowledgeDao().clearAll()
            db.replanLogDao().clearAll()
            db.aiMemoryDao().clearAll()
            db.subjectDao().clearAll()

            dto.todos.forEach { db.todoDao().insert(BackupMapper.toEntity(it)) }
            dto.pomodoroSessions.forEach { db.pomodoroDao().insert(BackupMapper.toEntity(it)) }
            dto.sleepLogs.forEach { db.sleepDao().insert(BackupMapper.toEntity(it)) }
            // 0.4.18：照片路径只保留纯文件名并统一成 photos/<name>，防止恶意备份用 ../ 越界读写
            val restoredPhotos = dto.notePhotos.map { np ->
                val safeName = np.photoPath.substringAfterLast('/').substringAfterLast('\\')
                if (safeName.isBlank()) np else np.copy(photoPath = "photos/$safeName")
            }
            restoredPhotos.forEach { db.notePhotoDao().insert(BackupMapper.toEntity(it)) }
            dto.reviewCards.forEach { db.reviewCardDao().insert(BackupMapper.toEntity(it)) }
            dto.reviewLogs.forEach { db.reviewLogDao().insert(BackupMapper.toEntity(it)) }
            dto.budgetEntries.forEach { db.budgetDao().insertEntry(BackupMapper.toEntity(it)) }
            dto.budgetPlans.forEach { db.budgetDao().insertPlan(BackupMapper.toEntity(it)) }
            dto.studyReports.forEach { db.studyReportDao().insert(BackupMapper.toEntity(it)) }
            dto.whitelistApps.forEach { db.whitelistDao().upsert(BackupMapper.toEntity(it)) }
            dto.goals.forEach { db.goalDao().insert(BackupMapper.toEntity(it)) }
            dto.chatMessages.forEach { db.chatDao().insert(BackupMapper.toEntity(it)) }
            dto.chatSummaries.forEach { db.chatSummaryDao().upsert(BackupMapper.toEntity(it)) }
            dto.userState?.let { db.userStateDao().upsert(BackupMapper.toEntity(it)) }
            dto.workspaceDocs.forEach { db.workspaceDao().insert(BackupMapper.toEntity(it)) }
            dto.goalPlans.forEach { db.goalPlanDao().upsert(BackupMapper.toEntity(it)) }
            dto.knowledgePoints.forEach { db.knowledgeDao().insert(BackupMapper.toEntity(it)) }
            dto.todoKnowledge.forEach { db.knowledgeDao().link(BackupMapper.toEntity(it)) }
            dto.replanLogs.forEach { db.replanLogDao().insert(BackupMapper.toEntity(it)) }
            dto.aiMemories.forEach { db.aiMemoryDao().insert(BackupMapper.toEntity(it)) }
            dto.subjects.forEach { db.subjectDao().insert(BackupMapper.toEntity(it)) }

            // 照片恢复：先清目录再按 json photoPath 落文件（文件名不重排）
            val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
            photosDir.listFiles()?.forEach { it.delete() }
            restoredPhotos.forEach { np ->
                val safeName = np.photoPath.removePrefix("photos/")
                if (safeName.isBlank()) return@forEach
                photoFiles[safeName]?.let { bytes ->
                    val target = File(photosDir, safeName)
                    if (target.parentFile?.canonicalPath == photosDir.canonicalPath) {
                        target.writeBytes(bytes)
                    }
                }
            }
        }
        applySettings(dto.settings)
    }

    private suspend fun applySettings(s: BackupSettingsDto) {
        settingsRepository.setPomodoroDurations(s.pomodoro_focus_minutes, s.pomodoro_break_minutes)
        settingsRepository.setDailySummary(s.daily_summary_auto, s.daily_summary_time, s.daily_summary_fallback_time)
        settingsRepository.setReminderEnabled(s.reminder_enabled)
        settingsRepository.setFocusOptions(s.focus_confirm_seconds, s.focus_capsule_enabled)
        settingsRepository.setTodoSortMode(s.todo_sort_mode)
        settingsRepository.setBudgetAlertDate(s.budget_alert_date)
    }

    private companion object {
        const val MAX_IMPORT_ENTRIES = 2000
        const val MAX_JSON_BYTES = 64L * 1024 * 1024
        const val MAX_PHOTO_BYTES = 20L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 200L * 1024 * 1024
        const val WORKSPACE_BACKUP_CHUNK = 50_000
    }
}
