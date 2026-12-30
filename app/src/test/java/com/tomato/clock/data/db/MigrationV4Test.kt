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

/**Token 用量迁移：v3（schema 3.json，已有 reasoning）→ v4 追加 completionTokens / reasoningTokens。 */
@RunWith(RobolectricTestRunner::class)
class MigrationV4Test {

    private var db: AppDatabase? = null

    @After
    fun tearDown() { db?.close() }

    private fun schemaV3File(): File {
        val candidates = listOf(
            File("schemas/com.tomato.clock.data.db.AppDatabase/3.json"),
            File("app/schemas/com.tomato.clock.data.db.AppDatabase/3.json"),
            File("../schemas/com.tomato.clock.data.db.AppDatabase/3.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("schema 3.json not found: " + candidates.map { it.absolutePath })
    }

    private fun buildV3(v3: SQLiteDatabase) {
        val root = Json.parseToJsonElement(schemaV3File().readText()).jsonObject
        val entities = root["database"]!!.jsonObject["entities"]!!.jsonArray
        for (element in entities) {
            val entity = element.jsonObject
            val table = entity["tableName"]!!.jsonPrimitive.content
            val sqls = mutableListOf(entity["createSql"]!!.jsonPrimitive.content)
            entity["indices"]?.jsonArray?.forEach { idx ->
                sqls += idx.jsonObject["createSql"]!!.jsonPrimitive.content
            }
            for (sql in sqls) v3.execSQL(sql.replace("\${TABLE_NAME}", table))
        }
    }

    @Test
    fun migrationV3ToV4_addsTokenColumnsAndKeepsReasoning() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration-v4-test.db")
        dbFile.parentFile?.mkdirs()
        listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).forEach { if (it.exists()) it.delete() }

        val v3 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        buildV3(v3)
        v3.execSQL(
            "INSERT INTO chat_messages (scopeType, scopeId, role, content, compressed, createdAt, reasoning) " +
                "VALUES (0, 0, 1, '旧回复', 0, 123, '旧思维链')"
        )
        v3.version = 3
        v3.close()

        val room = Room.databaseBuilder(context, AppDatabase::class.java, "migration-v4-test.db")
            .addMigrations(AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12, AppDatabase.MIGRATION_12_13, AppDatabase.MIGRATION_13_14, AppDatabase.MIGRATION_14_15, AppDatabase.MIGRATION_15_16)
            .allowMainThreadQueries()
            .build()
        db = room
        val raw = room.openHelper.writableDatabase

        val info = raw.query("PRAGMA table_info(chat_messages)")
        val cols = mutableMapOf<String, String?>()
        while (info.moveToNext()) cols[info.getString(1)] = info.getString(4)
        info.close()
        assertTrue("completionTokens missing", cols.containsKey("completionTokens"))
        assertTrue("reasoningTokens missing", cols.containsKey("reasoningTokens"))
        assertEquals("completionTokens default", "0", cols["completionTokens"])
        assertEquals("reasoningTokens default", "0", cols["reasoningTokens"])

        runBlocking {
            val old = room.chatDao().observe(0, 0, 20).first()
            assertEquals(1, old.size)
            assertEquals("旧思维链", old[0].reasoning)
            assertEquals(0, old[0].completionTokens)
            assertEquals(0, old[0].reasoningTokens)
            room.chatDao().insert(
                ChatMessageEntity(
                    scopeType = 0, scopeId = 0, role = 1, content = "新回复",
                    compressed = false, createdAt = 124, reasoning = "新思维链",
                    completionTokens = 88, reasoningTokens = 37
                )
            )
            val rows = room.chatDao().observe(0, 0, 20).first()
            assertEquals(2, rows.size)
            assertEquals("新思维链", rows.last().reasoning)
            assertEquals(88, rows.last().completionTokens)
            assertEquals(37, rows.last().reasoningTokens)
        }
    }
}
