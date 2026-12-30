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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** v4→v5：融合升级新增 workspace_docs（todospace / subjectspace / 全局完成总结知识库），旧表不受影响。 */
@RunWith(RobolectricTestRunner::class)
class MigrationV5Test {

    private var db: AppDatabase? = null

    @After
    fun tearDown() { db?.close() }

    private fun schemaV4File(): File {
        val candidates = listOf(
            File("schemas/com.tomato.clock.data.db.AppDatabase/4.json"),
            File("app/schemas/com.tomato.clock.data.db.AppDatabase/4.json"),
            File("../schemas/com.tomato.clock.data.db.AppDatabase/4.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("schema 4.json not found: " + candidates.map { it.absolutePath })
    }

    private fun buildV4(v4: SQLiteDatabase) {
        val root = Json.parseToJsonElement(schemaV4File().readText()).jsonObject
        val entities = root["database"]!!.jsonObject["entities"]!!.jsonArray
        for (element in entities) {
            val entity = element.jsonObject
            val table = entity["tableName"]!!.jsonPrimitive.content
            val sqls = mutableListOf(entity["createSql"]!!.jsonPrimitive.content)
            entity["indices"]?.jsonArray?.forEach { idx ->
                sqls += idx.jsonObject["createSql"]!!.jsonPrimitive.content
            }
            for (sql in sqls) v4.execSQL(sql.replace("\${TABLE_NAME}", table))
        }
    }

    @Test
    fun migrationV4ToV5_createsWorkspaceTableAndPreservesExistingData() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration-v5-test.db")
        dbFile.parentFile?.mkdirs()
        listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).forEach { if (it.exists()) it.delete() }

        val v4 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        buildV4(v4)
        v4.execSQL("INSERT INTO chat_messages (scopeType, scopeId, role, content, compressed, createdAt, reasoning, completionTokens, reasoningTokens) VALUES (0, 0, 1, '旧回复', 0, 123, '旧思维链', 88, 37)")
        v4.version = 4
        v4.close()

        val room = Room.databaseBuilder(context, AppDatabase::class.java, "migration-v5-test.db")
            .addMigrations(AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12, AppDatabase.MIGRATION_12_13, AppDatabase.MIGRATION_13_14, AppDatabase.MIGRATION_14_15, AppDatabase.MIGRATION_15_16)
            .allowMainThreadQueries()
            .build()
        db = room
        val raw = room.openHelper.writableDatabase

        val info = raw.query("PRAGMA table_info(workspace_docs)")
        val cols = mutableSetOf<String>()
        while (info.moveToNext()) cols.add(info.getString(1))
        info.close()
        assertTrue("workspace_docs missing", cols.isNotEmpty())
        listOf("id", "kind", "todoId", "goalId", "subject", "title", "content", "tags", "sourceName", "createdAt", "updatedAt").forEach {
            assertTrue("missing column $it", cols.contains(it))
        }

        runBlocking {
            val old = room.chatDao().observe(0, 0, 20).first()
            assertEquals(1, old.size)
            assertEquals("旧思维链", old[0].reasoning)
            assertEquals(88, old[0].completionTokens)
            assertEquals(37, old[0].reasoningTokens)

            val id = room.workspaceDao().insert(
                WorkspaceDocEntity(
                    kind = "summary", todoId = 9, goalId = 3, subject = "数学",
                    title = "完成总结 · 极限", content = "# 完成总结", tags = "学科:数学,待办完成",
                    sourceName = "", createdAt = 200, updatedAt = 200
                )
            )
            assertTrue(id > 0)
            val doc = room.workspaceDao().getById(id)
            assertNotNull(doc)
            assertEquals("数学", doc!!.subject)
            assertEquals("学科:数学,待办完成", doc.tags)
            assertEquals(1, room.workspaceDao().getSummaries().size)
            assertEquals(1, room.workspaceDao().getByTodo(9).size)
        }
    }
}
