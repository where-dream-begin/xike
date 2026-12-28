package com.tomato.clock.domain.workspace

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.ai.FakeAiClient
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.BudgetRepositoryImpl
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatRepositoryImpl
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.GoalRepositoryImpl
import com.tomato.clock.data.repository.NotePhotoRepository
import com.tomato.clock.data.repository.NotePhotoRepositoryImpl
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.PomodoroRepositoryImpl
import com.tomato.clock.data.repository.SleepRepositoryImpl
import com.tomato.clock.data.repository.StudyReportRepositoryImpl
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.TodoRepositoryImpl
import com.tomato.clock.data.repository.UserStateRepositoryImpl
import com.tomato.clock.data.repository.WorkspaceRepository
import com.tomato.clock.data.repository.WorkspaceRepositoryImpl
import com.tomato.clock.domain.chat.ChatRoles
import com.tomato.clock.domain.chat.ContextAssembler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 融合升级：完成总结落库 / todospace 资料 / 分级上下文可见范围 / 防泄露。 */
@RunWith(RobolectricTestRunner::class)
class WorkspaceFusionTest {

    private lateinit var db: AppDatabase
    private lateinit var workspaceRepository: WorkspaceRepository
    private lateinit var todoRepository: TodoRepository
    private lateinit var chatRepository: ChatRepository
    private lateinit var pomodoroRepository: PomodoroRepository
    private lateinit var notePhotoRepository: NotePhotoRepository
    private lateinit var goalRepository: GoalRepositoryImpl
    private lateinit var assembler: ContextAssembler
    private val now = 1_700_000_000_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).allowMainThreadQueries().build()
        workspaceRepository = WorkspaceRepositoryImpl(db.workspaceDao())
        todoRepository = TodoRepositoryImpl(db.todoDao())
        chatRepository = ChatRepositoryImpl(db.chatDao(), db.chatSummaryDao())
        pomodoroRepository = PomodoroRepositoryImpl(db.pomodoroDao())
        notePhotoRepository = NotePhotoRepositoryImpl(db.notePhotoDao())
        goalRepository = GoalRepositoryImpl(db)
        assembler = ContextAssembler(
            todoRepository = todoRepository,
            goalRepository = goalRepository,
            chatRepository = chatRepository,
            reportRepository = StudyReportRepositoryImpl(db.studyReportDao()),
            pomodoroRepository = pomodoroRepository,
            sleepRepository = SleepRepositoryImpl(db.sleepDao()),
            budgetRepository = BudgetRepositoryImpl(db.budgetDao()),
            userStateRepository = UserStateRepositoryImpl(db.userStateDao()),
            workspaceRepository = workspaceRepository,
            notePhotoRepository = notePhotoRepository
        )
    }

    @After
    fun tearDown() { db.close() }

    private fun newTodo(title: String, subject: String, goalId: Long? = null): Long = runBlocking {
        db.todoDao().insert(
            TodoEntity(
                title = title, subject = subject, detail = "", priority = 2,
                estimatedMinutes = 30, startTime = null, status = 0, aiGenerated = false,
                sortWeight = 0.0, createdAt = now, updatedAt = now, completedAt = null,
                goalId = goalId, parentId = null, progressPercent = 0
            )
        )
    }

    private fun Archiver(ai: FakeAiClient = FakeAiClient().apply { configured = false }) =
        TodoWorkspaceArchiver(workspaceRepository, todoRepository, chatRepository, pomodoroRepository, ai)

    @Test
    fun archiveTodo_writesMarkdownWithSourcesChatTagsAndIsIdempotent() = runBlocking {
        val goalId = goalRepository.add("高数过关", "每天一小时", null, 1, now)
        val todoId = newTodo("夹逼定理练习", "高数", goalId)
        workspaceRepository.addSource(
            todoId = todoId, goalId = goalId, subject = "高数", kind = "upload",
            title = "极限笔记.txt", content = "夹逼定理：两边夹住，中间极限相同。",
            tags = "学科:高数,资料", sourceName = "极限笔记.txt", now = now + 1
        )
        workspaceRepository.addSource(
            todoId = todoId, goalId = goalId, subject = "高数", kind = "photo",
            title = "草稿照片.jpg", content = "照片里写了 sinx/x 的推导步骤。",
            tags = "学科:高数,资料", sourceName = "草稿照片.jpg", now = now + 2
        )
        chatRepository.append(ChatScope.TODO, todoId, ChatRoles.USER, "夹逼定理怎么用？", now + 3)
        chatRepository.append(ChatScope.TODO, todoId, ChatRoles.ASSISTANT, "先找上下界，再证明两端极限相同。", now + 4)
        val sid = pomodoroRepository.start(todoId, 25, now + 5)
        pomodoroRepository.finish(sid, now + 5 + 20 * 60_000, completed = true)

        val archive = Archiver()
        val firstId = archive.archive(todoId, now + 10)
        assertNotNull(firstId)
        val doc = workspaceRepository.getSummaryForTodo(todoId)
        assertNotNull(doc)
        val content = doc!!.content
        assertTrue(content.contains("完成总结 · 夹逼定理练习"))
        assertTrue(content.contains("夹逼定理：两边夹住"))
        assertTrue(content.contains("照片里写了 sinx/x 的推导步骤"))
        assertTrue(content.contains("夹逼定理怎么用？"))
        assertTrue(content.contains("先找上下界"))
        assertTrue(content.contains("实际专注 20 分钟"))
        assertTrue(content.contains("高数"))
        assertTrue(doc.tags.contains("学科:高数"))
        assertTrue(doc.tags.contains("待办完成"))
        assertEquals("summary", doc.kind)
        assertEquals(goalId, doc.goalId)
        assertEquals(1, workspaceRepository.getSummaries().size)
        assertEquals(1, workspaceRepository.getBySubject("高数").count { it.kind == "summary" })

        // 再次完成 → 更新同一份总结，不重复造文档
        archive.archive(todoId, now + 20)
        assertEquals(1, workspaceRepository.getSummaries().size)
        assertEquals(workspaceRepository.getSummaryForTodo(todoId)!!.id, firstId)
    }

    @Test
    fun archiveTodo_usesAiPolishWhenConfigured() = runBlocking {
        val todoId = newTodo("背诵单词", "英语")
        val ai = FakeAiClient().apply {
            configured = true
            nextResult = AiResult.Success(ChatResponse("# AI 润色后的总结\n\n- 已掌握列表", 10, 20))
        }
        Archiver(ai).archive(todoId, now)
        val doc = workspaceRepository.getSummaryForTodo(todoId)!!
        assertEquals("# AI 润色后的总结\n\n- 已掌握列表", doc.content)
        assertEquals(1, ai.requestCount)
    }

    @Test
    fun hierarchicalContext_isolatesKnowledgeByLevel() = runBlocking {
        val mathGoal = goalRepository.add("考研数学", "", null, 1, now)
        val mathTodo = newTodo("二重积分", "数学", mathGoal)
        val math2 = newTodo("极限计算", "数学")
        val englishTodo = newTodo("英语阅读", "英语")
        workspaceRepository.addSource(mathTodo, mathGoal, "数学", "upload", "中值定理.md", "拉格朗日中值定理：f(b)-f(a)=f'(ξ)(b-a)", "学科:数学,资料", "中值定理.md", now)
        workspaceRepository.addSource(englishTodo, null, "英语", "upload", "单词表.md", "英语单词表：abandon, benefit", "学科:英语,资料", "单词表.md", now)
        workspaceRepository.saveSummary(mathTodo, mathGoal, "数学", "完成总结 · 二重积分", "二重积分总结：先画区域再交换积分次序。", "学科:数学,待办完成", now)
        workspaceRepository.saveSummary(englishTodo, null, "英语", "完成总结 · 英语阅读", "英语阅读总结：定位关键词。", "学科:英语,待办完成", now)
        val noteId = notePhotoRepository.add("数学", mathTodo, "photos/1.jpg", now)
        notePhotoRepository.saveAiAnalysis(noteId, "{\"summary\":\"数学笔记要点：对称性简化计算\",\"topics\":[\"对称性\"]}")
        chatRepository.append(ChatScope.TODO, mathTodo, ChatRoles.USER, "二重积分怎么换序？", now + 1)
        chatRepository.append(ChatScope.TODO, mathTodo, ChatRoles.ASSISTANT, "先画积分区域，再定新上下限。", now + 2)

        val todoFacts = assembler.todoScopeFacts(mathTodo)
        assertTrue(todoFacts.contains("辅助用户完成"))
        assertTrue(todoFacts.contains("拉格朗日中值定理"))
        assertTrue(todoFacts.contains("数学笔记要点"))
        assertFalse(todoFacts.contains("英语单词表"))
        assertFalse(todoFacts.contains("二重积分总结"))
        assertFalse(todoFacts.contains("预算"))

        val subjectFacts = assembler.subjectScopeFacts("数学", now)
        assertTrue(subjectFacts.contains("极限计算"))
        assertTrue(subjectFacts.contains("拉格朗日中值定理"))
        assertTrue(subjectFacts.contains("二重积分总结"))
        assertTrue(subjectFacts.contains("二重积分怎么换序"))
        assertFalse(subjectFacts.contains("英语单词表"))
        assertFalse(subjectFacts.contains("英语阅读"))

        val goalFacts = assembler.goalScopeFacts(mathGoal, now)
        assertTrue(goalFacts.contains("考研数学"))
        assertTrue(goalFacts.contains("二重积分"))
        assertTrue(goalFacts.contains("中值定理"))
        assertTrue(goalFacts.contains("二重积分总结"))
        assertFalse(goalFacts.contains("英语阅读"))
        // 不在该目标下的数学待办/英语内容不出现在目标级上下文
        assertFalse(goalFacts.contains("极限计算"))
        assertFalse(goalFacts.contains("英语单词表"))

        val butlerFacts = assembler.butlerFacts(now)
        assertTrue(butlerFacts.contains("全应用目标索引"))
        assertTrue(butlerFacts.contains("全局知识库索引"))
        assertTrue(butlerFacts.contains("二重积分总结"))
        assertTrue(butlerFacts.contains("英语阅读总结"))
        assertTrue(butlerFacts.contains("英语单词表"))
        assertTrue(butlerFacts.contains("学科索引"))
    }

    @Test
    fun subjectId_isWhitespaceNormalizedAndDistinct() {
        assertEquals(ChatScope.subjectId("数学"), ChatScope.subjectId(" 数学 "))
        assertTrue(ChatScope.subjectId("数学") != ChatScope.subjectId("英语"))
        assertEquals(ChatScope.SUBJECT, 3)
    }
}
