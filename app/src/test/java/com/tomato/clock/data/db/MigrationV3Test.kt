package com.tomato.clock.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * 流式思维链 DB 迁移：v2（schema 2.json）→ v3。
 * 1) 旧 chat_messages 行保留，新增 reasoning 列取默认空串；
 * 2) Room 打开触发 migration + validateMigration 全表校验；
 * 3) DAO 可写入 / 读回 reasoning。
 */
@RunWith(RobolectricTestRunner::class)
class MigrationV3Test {

    private var db: AppDatabase? = null

    @After
    fun tearDown() { db?.close() }

    private fun schemaV2File(): File {
        val candidates = listOf(
            File("schemas/com.tomato.clock.data.db.AppDatabase/2.json"),
            File("app/schemas/com.tomato.clock.data.db.AppDatabase/2.json"),
            File("../schemas/com.tomato.clock.data.db.AppDatabase/2.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("schema 2.json not found: " + candidates.map { it.absolutePath })
    }

    private fun buildV2(v2: SQLiteDatabase) {
        val root = Json.parseToJsonElement(schemaV2File().readText()).jsonObject
        val entities = root["database"]!!.jsonObject["entities"]!!.jsonArray
        for (element in entities) {
            val entity = element.jsonObject
            val table = entity["tableName"]!!.jsonPrimitive.content
            val sqls = mutableListOf(entity["createSql"]!!.jsonPrimitive.content)
            entity["indices"]?.jsonArray?.forEach { idx ->
                sqls += idx.jsonObject["createSql"]!!.jsonPrimitive.content
            }
            for (sql in sqls) v2.execSQL(sql.replace("\${TABLE_NAME}", table))
        }
    }

    @Test
    fun migrationV2ToV3_addsReasoningAndPreservesOldMessages() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration-v3-test.db")
        dbFile.parentFile?.mkdirs()
        listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).forEach { if (it.exists()) it.delete() }

        val v2 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        buildV2(v2)
        v2.execSQL(
            "INSERT INTO chat_messages (scopeType, scopeId, role, content, compressed, createdAt) " +
                "VALUES (0, 0, 0, '旧消息', 0, 123)"
        )
        v2.version = 2
        v2.close()

        val room = Room.databaseBuilder(context, AppDatabase::class.java, "migration-v3-test.db")
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12, AppDatabase.MIGRATION_12_13, AppDatabase.MIGRATION_13_14, AppDatabase.MIGRATION_14_15, AppDatabase.MIGRATION_15_16)
            .allowMainThreadQueries()
            .build()
        db = room
        val raw = room.openHelper.writableDatabase

        val info = raw.query("PRAGMA table_info(chat_messages)")
        val cols = mutableMapOf<String, String?>()
        while (info.moveToNext()) cols[info.getString(1)] = info.getString(4)
        info.close()
        assertTrue("reasoning missing", cols.containsKey("reasoning"))
        assertEquals("reasoning default", "''", cols["reasoning"])

        val old = raw.query("SELECT content, reasoning FROM chat_messages WHERE createdAt = 123")
        assertTrue(old.moveToFirst())
        assertEquals("旧消息", old.getString(0))
        assertEquals("", old.getString(1))
        old.close()

        runBlocking {
            room.chatDao().insert(
                ChatMessageEntity(
                    scopeType = 0, scopeId = 0, role = 1, content = "新回复",
                    compressed = false, createdAt = 124, reasoning = "先想一下"
                )
            )
            val rows = room.chatDao().observe(0, 0, 20).first()
            assertEquals(2, rows.size)
            assertEquals("新回复", rows.last().content)
            assertEquals("先想一下", rows.last().reasoning)
        }
    }
}
