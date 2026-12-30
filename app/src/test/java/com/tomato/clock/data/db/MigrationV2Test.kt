package com.tomato.clock.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 020 T1：Room v1→v2 迁移测试。
 * 1. 读 app/schemas/…/1.json 的 createSql 构建 v1 库（表 + 索引，user_version=1）
 * 2. Room.databaseBuilder + MIGRATION_1_2 打开 → 触发 migrate + validateMigration 全表校验
 * 3. 断言 5 新表存在 / todos 三列存在 / progressPercent DEFAULT 0 / DAO 读写正常
 */
@RunWith(RobolectricTestRunner::class)
class MigrationV2Test {

    private var db: AppDatabase? = null

    @After
    fun tearDown() {
        db?.close()
    }

    private fun schemaV1File(): File {
        val candidates = listOf(
            File("schemas/com.tomato.clock.data.db.AppDatabase/1.json"),
            File("app/schemas/com.tomato.clock.data.db.AppDatabase/1.json"),
            File("../schemas/com.tomato.clock.data.db.AppDatabase/1.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("schema 1.json not found: " + candidates.map { it.absolutePath })
    }

    /** 从 schema JSON 提取各实体的 createSql（表 + 索引），替换 ${TABLE_NAME} 占位符 */
    private fun buildV1(v1: SQLiteDatabase) {
        val root = Json.parseToJsonElement(schemaV1File().readText()).jsonObject
        val entities = root["database"]!!.jsonObject["entities"]!!.jsonArray
        for (element in entities) {
            val entity = element.jsonObject
            val table = entity["tableName"]!!.jsonPrimitive.content
            val sqls = mutableListOf(entity["createSql"]!!.jsonPrimitive.content)
            entity["indices"]?.jsonArray?.forEach { idx ->
                sqls += idx.jsonObject["createSql"]!!.jsonPrimitive.content
            }
            for (sql in sqls) v1.execSQL(sql.replace("\${TABLE_NAME}", table))
        }
    }

    @Test
    fun migrationV1ToV2_validatesAndKeepsData() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration-v2-test.db")
        dbFile.parentFile?.mkdirs()
        listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).forEach { if (it.exists()) it.delete() }

        // 1) 构建 v1 库（schema 1.json = Room 自己导出的 SQL，结构必然与 v1 实体一致）
        val v1 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        buildV1(v1)
        v1.version = 1
        v1.close()

        // 2) Room 打开 → onUpgrade 跑 MIGRATION_1_2 → validateMigration 校验全部 15 表
        val room = Room.databaseBuilder(context, AppDatabase::class.java, "migration-v2-test.db")
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12, AppDatabase.MIGRATION_12_13, AppDatabase.MIGRATION_13_14, AppDatabase.MIGRATION_14_15, AppDatabase.MIGRATION_15_16)
            .allowMainThreadQueries()
            .build()
        db = room
        val raw = room.openHelper.writableDatabase

        // 3) 断言：5 新表存在
        val tableCursor = raw.query("SELECT name FROM sqlite_master WHERE type = 'table'")
        val tables = mutableSetOf<String>()
        while (tableCursor.moveToNext()) tables += tableCursor.getString(0)
        tableCursor.close()
        listOf("goals", "chat_messages", "chat_summaries", "user_state", "cmd_audit").forEach {
            assertTrue("missing table $it (got $tables)", tables.contains(it))
        }

        // 4) 断言：todos 三列存在，progressPercent 带 DEFAULT 0
        val info = raw.query("PRAGMA table_info(todos)")
        val cols = mutableMapOf<String, String?>()
        while (info.moveToNext()) cols[info.getString(1)] = info.getString(4) // name -> dflt_value
        info.close()
        assertTrue("goalId missing", cols.containsKey("goalId"))
        assertTrue("parentId missing", cols.containsKey("parentId"))
        assertTrue("progressPercent missing", cols.containsKey("progressPercent"))
        assertEquals("progressPercent default", "0", cols["progressPercent"])

        // 5) 断言：老数据经迁移保留 + 新列走默认值
        runBlocking {
            val goalId = room.goalDao().insert(
                GoalEntity(
                    title = "两周过级", description = "每天 3 小时", deadlineAt = null,
                    priority = 1, status = 0, createdAt = 1L, updatedAt = 1L
                )
            )
            assertTrue(goalId > 0)
            assertNotNull(room.goalDao().getById(goalId))
        }
        raw.execSQL(
            "INSERT INTO todos (title, subject, detail, priority, estimatedMinutes, status, " +
                "aiGenerated, sortWeight, createdAt, updatedAt) " +
                "VALUES ('迁移前待办', '英语', '', 2, 30, 0, 0, 0.0, 1, 1)"
        )
        val row = raw.query("SELECT goalId, parentId, progressPercent FROM todos ORDER BY id DESC LIMIT 1")
        assertTrue(row.moveToFirst())
        assertTrue("goalId default null", row.isNull(0))
        assertTrue("parentId default null", row.isNull(1))
        assertEquals("progressPercent default 0", 0, row.getInt(2))
        row.close()
    }

    /** T7 第二例：迁移前已有的 v1 行经迁移保留，新列取默认值 */
    @Test
    fun migrationPreservesV1Rows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration-v2-test-preserve.db")
        dbFile.parentFile?.mkdirs()
        listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).forEach { if (it.exists()) it.delete() }

        val v1 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        buildV1(v1)
        v1.execSQL(
            "INSERT INTO todos (title, subject, detail, priority, estimatedMinutes, status, " +
                "aiGenerated, sortWeight, createdAt, updatedAt) " +
                "VALUES ('迁移前旧待办', '英语', '', 1, 25, 2, 1, 0.0, 7, 7)"
        )
        v1.version = 1
        v1.close()

        val room = Room.databaseBuilder(context, AppDatabase::class.java, "migration-v2-test-preserve.db")
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12, AppDatabase.MIGRATION_12_13, AppDatabase.MIGRATION_13_14, AppDatabase.MIGRATION_14_15, AppDatabase.MIGRATION_15_16)
            .allowMainThreadQueries()
            .build()
        db = room
        val raw = room.openHelper.writableDatabase

        val cursor = raw.query("SELECT title, status, goalId, progressPercent FROM todos WHERE createdAt = 7")
        assertTrue(cursor.moveToFirst())
        assertEquals("迁移前旧待办", cursor.getString(0))
        assertEquals(2, cursor.getInt(1))
        assertTrue(cursor.isNull(2))
        assertEquals(0, cursor.getInt(3))
        cursor.close()
    }
}