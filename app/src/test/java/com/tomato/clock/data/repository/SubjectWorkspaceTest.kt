package com.tomato.clock.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.data.db.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SubjectWorkspaceTest {
    private lateinit var db: AppDatabase
    private lateinit var workspace: WorkspaceRepository
    private lateinit var subjects: SubjectRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        workspace = WorkspaceRepositoryImpl(db.workspaceDao())
        subjects = SubjectRepositoryImpl(db, db.subjectDao(), db.workspaceDao())
    }

    @After fun tearDown() = db.close()

    private suspend fun addDoc(subject: String, content: String = "正文") = workspace.addSource(
        todoId = null, goalId = null, subject = subject, kind = "upload", title = "资料", content = content, now = 10L
    )

    @Test fun createRenameAndMovePreserveDocumentAndCascade() = runBlocking {
        assertNull(subjects.create("数学"))
        assertEquals("已经有「数学」这个学科了", subjects.create("数学"))
        val id = addDoc("数学")
        assertNull(subjects.rename("数学", "高等数学"))
        assertEquals("高等数学", workspace.getById(id)!!.subject)
        assertEquals(listOf("高等数学"), subjects.observeAll().first().map { it.name })
        assertNull(subjects.create("物理"))
        assertEquals("已经有「物理」这个学科了", subjects.rename("高等数学", "物理"))
        assertEquals("高等数学", workspace.getById(id)!!.subject)
        assertNull(subjects.moveDocument(id, "物理"))
        assertEquals("物理", workspace.getById(id)!!.subject)
        assertNull(subjects.moveDocument(id, ""))
        assertEquals("", workspace.getById(id)!!.subject)
    }

    @Test fun renamedSubjectKeepsFilesAndCreatesNewTargetForDrop() = runBlocking {
        subjects.create("英语")
        val id = addDoc("英语")
        assertNotNull(subjects.create("英语")) // duplicate rejected
        assertNull(subjects.rename("英语", "英语阅读"))
        assertEquals("英语阅读", workspace.observeAll().first().single().subject)
        assertNull(subjects.moveDocument(id, "生物"))
        assertEquals("生物", workspace.observeAll().first().single().subject)
        assertTrue(subjects.observeAll().first().any { it.name == "生物" })
    }

    @Test fun invalidNamesAreRejectedWithoutChangingData() = runBlocking {
        subjects.create("数学")
        val id = addDoc("数学")
        assertNotNull(subjects.rename("数学", "   "))
        assertNotNull(subjects.rename("数学", SubjectNames.UNASSIGNED))
        assertNotNull(subjects.rename("数学", "x".repeat(SubjectNames.MAX_LENGTH + 1)))
        assertNotNull(subjects.rename("未分学科", "物理"))
        assertEquals("数学", workspace.getById(id)!!.subject)
    }

    @Test fun editDocumentSavesWholeLongMarkdownInsteadOfListPreview() = runBlocking {
        val old = "旧内容".repeat(3000)
        val id = workspace.addSource(null, null, "数学", "upload", "旧标题", old, "旧标签", "old.md", 1L)
        assertEquals(4000, workspace.getById(id)!!.content.length)
        val replacement = "# 新标题\n\n" + "新正文与公式 x^2+1。\n".repeat(3000)
        assertTrue(workspace.editDocument(id, "新标题", replacement, "标签A,标签B", 99L))
        assertEquals(replacement.length, workspace.contentLength(id))
        assertEquals(replacement, workspace.contentSlice(id, 0, replacement.length))
        val loaded = workspace.getById(id)!!
        assertEquals("新标题", loaded.title)
        assertEquals("标签A,标签B", loaded.tags)
        assertEquals(99L, loaded.updatedAt)
        assertFalse(workspace.editDocument(99999L, "x", "y", "", 100L))
    }
}
