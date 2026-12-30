package com.tomato.clock.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.db.WorkspaceDocEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 0.4.68（E-232）回归：删除待办必须级联清理其 todospace 文档（deleteSourcesForTodo 此前零调用方，
 * 上传文件 / 引用副本永久残留并继续被 AI 全局召回）。summary 完成总结按设计保留全局可查。
 */
@RunWith(RobolectricTestRunner::class)
class TodoRemovalCascadeTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: TodoRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repo = TodoRepositoryImpl(db.todoDao(), db)
    }

    @After
    fun tearDown() = db.close()

    private fun todo(title: String, groupId: Long? = null, idx: Int = 0, total: Int = 0) = TodoEntity(
        title = title, subject = "数学", detail = "", priority = 2, estimatedMinutes = 25,
        startTime = null, status = 0, aiGenerated = false, sortWeight = 0.0,
        createdAt = 1L, updatedAt = 1L, completedAt = null,
        cycleGroupId = groupId, cycleIndex = idx, cycleTotal = total
    )

    private fun doc(todoId: Long, kind: String) = WorkspaceDocEntity(
        kind = kind, todoId = todoId, subject = "数学", title = "$kind of $todoId",
        content = "内容".repeat(50), createdAt = 1L, updatedAt = 1L
    )

    private suspend fun docCount(todoId: Long): Int =
        db.workspaceDao().getByTodo(todoId).filter { it.kind != "summary" }.size

    @Test
    fun removeDeletesTodoDocsButKeepsSummary() = runBlocking {
        val id = db.todoDao().insert(todo("普通待办"))
        db.workspaceDao().insert(doc(id, "upload"))
        db.workspaceDao().insert(doc(id, "photo"))
        db.workspaceDao().insert(doc(id, "summary"))

        repo.remove(id)

        assertNull(db.todoDao().getById(id))
        // 上传文件 / 照片解析稿随待办删除
        assertEquals(0, docCount(id))
        // 完成总结保留（全局知识库可查）
        assertNotNull(db.workspaceDao().getSummaryForTodo(id))
    }

    @Test
    fun removeCycleDeletesDocsOfEveryRound() = runBlocking {
        val g = 42L
        val t1 = db.todoDao().insert(todo("背单词 · 第1/2轮", g, 1, 2))
        val t2 = db.todoDao().insert(todo("背单词 · 第2/2轮", g, 2, 2))
        db.workspaceDao().insert(doc(t1, "upload"))
        db.workspaceDao().insert(doc(t2, "reference"))

        repo.removeCycle(g)

        assertNull(db.todoDao().getById(t1))
        assertNull(db.todoDao().getById(t2))
        assertEquals(0, docCount(t1))
        assertEquals(0, docCount(t2))
    }
}
