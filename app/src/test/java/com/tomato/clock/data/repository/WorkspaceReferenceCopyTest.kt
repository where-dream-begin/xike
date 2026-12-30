package com.tomato.clock.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.domain.chat.ChatToolExecutor
import com.tomato.clock.domain.chat.ChatTools
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 0.4.67 回归：手动引用其他待办 todospace 的文件。
 * 契约：readFullContent 分段读出整篇正文（列表/getById 只有 4000 字预览）；
 * 拷贝出的 kind=reference 文档挂在目标待办下，read_document / todospace 召回自然生效。
 */
@RunWith(RobolectricTestRunner::class)
class WorkspaceReferenceCopyTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: WorkspaceRepository

    /** 超过 4000 字预览上限的正文，验证引用拷贝不丢内容 */
    private val body = buildString {
        repeat(8_000) { append("第 ").append(it).append(" 段：引用其他待办的资料验收正文。") }
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repo = WorkspaceRepositoryImpl(db.workspaceDao())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun readFullContentReturnsWholeTextBeyondPreview() = runBlocking {
        val id = repo.addSource(
            todoId = 1L, goalId = null, subject = "数学", kind = "upload",
            title = "长资料", content = body, tags = "", sourceName = "a.md", now = 1L
        )
        // getById 只有预览
        assertNotEquals(body, repo.getById(id)!!.content)
        // readFullContent 是整篇
        assertEquals(body, repo.readFullContent(id))
    }

    @Test
    fun readFullContentReturnsNullForMissingDoc() = runBlocking {
        assertNull(repo.readFullContent(999L))
    }

    /** 拷贝为 reference 后：目标待办可召回、read_document 可读、删除原待办不影响副本 */
    @Test
    fun referenceCopyIsRecallableByTargetTodoAndReadable() = runBlocking {
        val srcId = repo.addSource(
            todoId = 1L, goalId = null, subject = "数学", kind = "upload",
            title = "圆锥曲线讲义", content = body, tags = "学科:数学", sourceName = "lecture.md", now = 1L
        )
        // 模拟 UI 的引用拷贝：整篇正文写到目标待办（todoId=2）下
        val refId = repo.addSource(
            todoId = 2L, goalId = null, subject = "数学", kind = "reference",
            title = "圆锥曲线讲义", content = repo.readFullContent(srcId)!!,
            tags = "学科:数学", sourceName = "引用自 #1《作业：圆锥曲线》", now = 2L
        )
        assertNotEquals(srcId, refId)

        // 目标待办的 todospace 能召回，正文完整（不是 4000 字预览）
        val docs = repo.getByTodo(2L).filter { it.kind != "summary" }
        assertEquals(1, docs.size)
        assertEquals("reference", docs[0].kind)
        assertEquals(body.length, repo.contentLength(refId))
        assertEquals(body.take(500), repo.contentSlice(refId, 0, 500))

        // 原待办不受影响，来源待办被清空资料也不动副本
        repo.deleteById(srcId)
        assertEquals(body.take(90), repo.getByTodo(2L)[0].content.take(90))
        assertEquals(body.length, repo.contentLength(refId))
    }

    /** 0.4.67：read_document 工具对引用文档在目标待办对话内可直接读 */
    @Test
    fun readDocumentToolReadsReferenceDocInTargetTodoScope() = runBlocking {
        val srcId = repo.addSource(
            todoId = 1L, goalId = null, subject = "数学", kind = "upload",
            title = "错题本", content = body, tags = "", sourceName = "c.md", now = 1L
        )
        val refId = repo.addSource(
            todoId = 2L, goalId = null, subject = "数学", kind = "reference",
            title = "错题本", content = repo.readFullContent(srcId)!!, tags = "",
            sourceName = "引用自 #1《错题本》", now = 2L
        )
        val exec = ChatToolExecutor(
            todoRepository = TodoRepositoryImpl(db.todoDao()),
            workspaceRepository = repo,
            now = { 1L }
        )
        val call = ChatTools.parse(
            "[TOOL]{\"name\":\"read_document\",\"args\":{\"docId\":$refId,\"offset\":0,\"maxChars\":8000}}"
        ).second[0]
        val r = exec.execute(call, ChatScope.TODO, 2L)
        assertTrue(r.message, r.ok)
        assertTrue(r.message.contains("共 ${body.length} 字"))
        assertTrue(r.message.contains(body.take(200)))
    }

    /** 0.4.70：引用拷贝收口仓储——整篇拷贝 + 记录 refDocId + 按源 id 判重 */
    @Test
    fun copyReferenceCopiesFullBodyRecordsSourceAndDeduplicates() = runBlocking {
        val srcId = repo.addSource(
            todoId = 1L, goalId = null, subject = "数学", kind = "upload",
            title = "圆锥曲线讲义", content = body, tags = "学科:数学", sourceName = "lecture.md", now = 1L
        )
        val r = repo.copyReferenceToTodo(
            sourceDocId = srcId, targetTodoId = 2L, targetGoalId = 9L, targetSubject = "数学",
            sourceLabel = "引用自 #1《作业》", now = 2L
        )
        assertTrue(r is ReferenceCopyResult.Ok)
        val ok = r as ReferenceCopyResult.Ok
        assertEquals(body.length, ok.chars)
        assertEquals(body.length, repo.contentLength(ok.id))
        val copy = repo.getByTodo(2L).single()
        assertEquals("reference", copy.kind)
        assertEquals(srcId, copy.refDocId)
        assertEquals("引用自 #1《作业》", copy.sourceName)

        // 同一源文档再次引用 → Duplicate，不重复落库
        val again = repo.copyReferenceToTodo(
            sourceDocId = srcId, targetTodoId = 2L, targetGoalId = 9L, targetSubject = "数学",
            sourceLabel = "引用自 #1《作业》", now = 3L
        )
        assertTrue(again is ReferenceCopyResult.Duplicate)
        assertEquals(1, repo.getByTodo(2L).size)

        // 源文档不存在
        val missing = repo.copyReferenceToTodo(
            sourceDocId = 404L, targetTodoId = 2L, targetGoalId = null, targetSubject = "",
            sourceLabel = "x", now = 4L
        )
        assertEquals(ReferenceCopyResult.SourceMissing, missing)
    }

    /** 0.4.70：源文档编辑后引用副本内容/标题/标签同步；其它独立文档不受影响 */
    @Test
    fun editingSourceSyncsReferenceCopiesOnly() = runBlocking {
        val srcId = repo.addSource(
            todoId = 1L, goalId = null, subject = "数学", kind = "upload",
            title = "旧标题", content = "旧正文", tags = "t1", sourceName = "a.md", now = 1L
        )
        val otherId = repo.addSource(
            todoId = 1L, goalId = null, subject = "数学", kind = "upload",
            title = "另一份", content = "不动", tags = "", sourceName = "b.md", now = 1L
        )
        val ref = repo.copyReferenceToTodo(
            sourceDocId = srcId, targetTodoId = 2L, targetGoalId = null, targetSubject = "数学",
            sourceLabel = "引用自 #1《作业》", now = 2L
        ) as ReferenceCopyResult.Ok
        assertEquals(true, repo.editDocument(srcId, "新标题", "新正文内容", "t2", 5L))

        val copy = repo.getByTodo(2L).single { it.id == ref.id }
        assertEquals("新标题", copy.title)
        assertEquals("新正文内容", repo.readFullContent(ref.id))
        assertEquals("t2", copy.tags)
        assertEquals("另一份", repo.getById(otherId)!!.title)
    }

    /** 0.4.70：含 emoji 等增补字符的长文分段读全文不丢字、不跳读 */
    @Test
    fun readFullContentHandlesSurrogatePairs() = runBlocking {
        val text = buildString {
            repeat(30_000) { append("😀知识点").append(it).append("\n") }
        }
        val id = repo.addSource(
            todoId = 1L, goalId = null, subject = "数学", kind = "upload",
            title = "emoji 笔记", content = text, tags = "", sourceName = "e.md", now = 1L
        )
        assertEquals(text, repo.readFullContent(id))
    }
}
