package com.tomato.clock.data.export

import android.content.Context
import android.database.Cursor
import androidx.sqlite.db.SimpleSQLiteQuery
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.datastore.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 2026-12-27 v9 自动导出（最低限度的数据兜底）：
 * 目标 / 待办 / 知识点掌握度 / 重排日志 / 计划全部在 Room 里，换机即失。
 * 这里把关键表导出成 JSON 到 App 外部文件目录（文件管理器可见），只保留最近 [KEEP_FILES] 份。
 */
class DataExporter(
    private val context: Context,
    private val database: AppDatabase
) {

    private val exportDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "exports").apply { mkdirs() }

    suspend fun exportNow(now: Long): File = withContext(Dispatchers.IO) {
        val dir = exportDir
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date(now))
        val file = File(dir, "tomato-export-$stamp.json")
        val root = buildJsonObject {
            put("schema", 1)
            put("exportedAt", now)
            put("goals", dump("goals"))
            put("todos", dump("todos"))
            put("knowledgePoints", dump("knowledge_points"))
            put("todoKnowledge", dump("todo_knowledge"))
            put("replanLogs", dump("replan_logs"))
            put("goalPlans", dump("goal_plans"))
            put("pomodoroSessions", dump("pomodoro_sessions"))
        }
        file.writeText(root.toString())
        prune(dir)
        file
    }

    /** 只保留最近 [KEEP_FILES] 份，避免占满用户存储 */
    private fun prune(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith("tomato-export-") }
            ?.sortedByDescending { it.name }
            .orEmpty()
        files.drop(KEEP_FILES).forEach { runCatching { it.delete() } }
    }

    private fun dump(table: String): JsonArray {
        val rows = mutableListOf<JsonObject>()
        runCatching {
            database.query(SimpleSQLiteQuery("SELECT * FROM `$table`")).use { c ->
                while (c.moveToNext()) rows += rowToJson(c)
            }
        }
        return JsonArray(rows)
    }

    private fun rowToJson(c: Cursor): JsonObject = buildJsonObject {
        for (i in 0 until c.columnCount) {
            val name = c.getColumnName(i)
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> put(name, JsonNull)
                Cursor.FIELD_TYPE_INTEGER -> put(name, c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> put(name, c.getDouble(i))
                Cursor.FIELD_TYPE_BLOB -> put(name, c.getBlob(i)?.toString(Charsets.UTF_8) ?: "")
                else -> put(name, c.getString(i) ?: "")
            }
        }
    }

    companion object {
        const val KEEP_FILES = 5
    }
}

/**
 * 自动导出调度：启动时调用一次，按设置里的间隔判断是否该导出。
 */
class DataExportRunner(
    private val exporter: DataExporter,
    private val settingsRepository: SettingsRepository
) {
    suspend fun runIfDue(now: Long): File? {
        val s = settingsRepository.currentSnapshot()
        if (!s.autoExportEnabled) return null
        val interval = s.autoExportIntervalDays.coerceIn(1, 30) * 86_400_000L
        if (now - s.autoExportLastAt < interval) return null
        val file = runCatching { exporter.exportNow(now) }.getOrNull() ?: return null
        settingsRepository.markAutoExported(now)
        return file
    }
}
