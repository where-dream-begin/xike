package com.tomato.clock.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.WORKSPACE_DOC_PREVIEW_CHARS
import com.tomato.clock.domain.chat.ChatToolExecutor
import com.tomato.clock.domain.chat.ChatTools
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 0.4.5 回归：资料全文整行读取会超出 Android CursorWindow，真机上抛
 * SQLiteBlobTooBigException 把聊天页 / 文件页整个打崩（上传 1200103 字的 DOCX 后复现）。
 * 新契约：列表接口只返回 4000 字预览，真实字数走 contentLength(s)，全文走 contentSlice 分段读。
 */
@RunWith(RobolectricTestRunner::class)
class WorkspaceContentSliceTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: WorkspaceRepository

    /** 模拟真机那份超长 DOCX 转出来的 Markdown（远超预览上限） */
    private val huge = buildString {
        repeat(30_000) { append("第 ").append(it).append(" 段：严格模式下的资料上传与解析进度验收正文。") }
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

    private suspend fun insert(content: String = huge): Long = repo.addSource(
        todoId = null, goalId = null, subject = "数学", kind = "upload",
        title = "超长资料", content = content, tags = "资料", sourceName = "huge.md", now = 1L
    )

    @Test
    fun listQueriesReturnPreviewInsteadOfWholeRow() = runBlocking {
        insert()
        val docs = repo.getAll()
        assertEquals(1, docs.size)
        assertEquals(WORKSPACE_DOC_PREVIEW_CHARS, docs[0].content.length)
        assertEquals(huge.take(WORKSPACE_DOC_PREVIEW_CHARS), docs[0].content)
        // Flow / 按 id 查询同样是预览，否则 CursorWindow 照样炸
        assertEquals(WORKSPACE_DOC_PREVIEW_CHARS, repo.observeAll().first().single().content.length)
        assertEquals(WORKSPACE_DOC_PREVIEW_CHARS, repo.getById(docs[0].id)!!.content.length)
        assertEquals(WORKSPACE_DOC_PREVIEW_CHARS, repo.getSources().single().content.length)
        assertTrue(huge.length > WORKSPACE_DOC_PREVIEW_CHARS)
    }

    @Test
    fun contentLengthReportsRealCharacterCount() = runBlocking {
        val id = insert()
        assertEquals(huge.length, repo.contentLength(id))
        assertEquals(mapOf(id to huge.length), repo.contentLengths())
    }

    @Test
    fun contentSliceReadsAnyWindowOfFullText() = runBlocking {
        val id = insert()
        assertEquals(huge.substring(0, 500), repo.contentSlice(id, 0, 500))
        val mid = 400_000
        assertEquals(huge.substring(mid, mid + 1_200), repo.contentSlice(id, mid, 1_200))
        val tail = huge.length - 100
        assertEquals(huge.substring(tail), repo.contentSlice(id, tail, 100))
        // 越界：返回空串而不是抛异常
        assertEquals("", repo.contentSlice(id, huge.length, 10))
        assertEquals("", repo.contentSlice(id, 0, 0))
    }

    @Test
    fun summaryOverwriteNeverWritesPreviewBack() = runBlocking {
        val first = "第一次总结"
        val id = repo.saveSummary(
            todoId = 7L, goalId = null, subject = "", title = "完成总结",
            content = first, tags = "", now = 1L
        )
        val second = "第二次总结：" + "很".repeat(9_000)
        repo.saveSummary(
            todoId = 7L, goalId = null, subject = "", title = "完成总结",
            content = second, tags = "", now = 2L
        )
        assertEquals(second, repo.contentSlice(id, 0, second.length))
        assertEquals(second.length, repo.contentLength(id))
        // 覆盖更新不会产生第二份总结
        assertEquals(1, repo.getSummaries().size)
    }

    /** 0.4.5：read_document 必须按需切片读，不能把整份长文塞进内存（真机会崩） */
    @Test
    fun readDocumentToolReadsAnyWindowOfHugeDoc() = runBlocking {
        val id = insert()
        val exec = ChatToolExecutor(
            todoRepository = TodoRepositoryImpl(db.todoDao()),
            workspaceRepository = repo,
            now = { 1L }
        )
        fun call(args: String) =
            ChatTools.parse("[TOOL]{\"name\":\"read_document\",\"args\":" + args + "}").second[0]

        // maxChars 下限 1000（执行器 clamp），断言按 clamp 后的窗口算
        val mid = 400_000
        val size = 1_000
        val r = exec.execute(call("{\"docId\":" + id + ",\"offset\":" + mid + ",\"maxChars\":" + size + "}"), ChatScope.USER, 0L)
        assertTrue(r.message, r.ok)
        assertTrue(r.message.contains("共 " + huge.length + " 字"))
        assertTrue(r.message.contains("本次读取字符 [" + mid + "," + (mid + size) + ")"))
        assertTrue(r.message.contains(huge.substring(mid, mid + size)))
        assertTrue(r.message.contains("还剩 " + (huge.length - mid - size) + " 字"))

        // 读到末尾：给出收尾提示，不再返回下一段
        val tailOffset = huge.length - 300
        val r2 = exec.execute(
            call("{\"docId\":" + id + ",\"offset\":" + tailOffset + ",\"maxChars\":1000}"), ChatScope.USER, 0L
        )
        assertTrue(r2.message, r2.ok)
        assertTrue(r2.message.contains(huge.substring(tailOffset)))
        assertTrue(r2.message.contains("已读到文档末尾"))

        // 越界 offset：明确告知长度，而不是报错
        val r3 = exec.execute(
            call("{\"docId\":" + id + ",\"offset\":" + (huge.length + 10) + ",\"maxChars\":1000}"), ChatScope.USER, 0L
        )
        assertTrue(r3.message, r3.ok)
        assertTrue(r3.message.contains("只有 " + huge.length + " 字"))
    }
}