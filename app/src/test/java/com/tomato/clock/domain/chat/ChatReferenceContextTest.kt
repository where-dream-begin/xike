package com.tomato.clock.domain.chat

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.BudgetRepositoryImpl
import com.tomato.clock.data.repository.ChatRepositoryImpl
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.GoalRepositoryImpl
import com.tomato.clock.data.repository.PomodoroRepositoryImpl
import com.tomato.clock.data.repository.SleepRepositoryImpl
import com.tomato.clock.data.repository.StudyReportRepositoryImpl
import com.tomato.clock.data.repository.TodoRepositoryImpl
import com.tomato.clock.data.repository.UserStateRepositoryImpl
import com.tomato.clock.data.repository.WorkspaceRepository
import com.tomato.clock.data.repository.WorkspaceRepositoryImpl
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * @ 文件 / 学科引用的层级上下文：高层能下钻、低层不泄露越权文档与待办。
 */
@RunWith(RobolectricTestRunner::class)
class ChatReferenceContextTest {

    private lateinit var db: AppDatabase
    private lateinit var workspace: WorkspaceRepository
    private lateinit var assembler: ContextAssembler
    private val now = 1_700_000_000_000L
    private var goalA = 0L
    private var goalB = 0L
    private var t1 = 0L
    private var t2 = 0L
    private var t3 = 0L
    private var d1 = 0L
    private var d2 = 0L
    private var d3 = 0L

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).allowMainThreadQueries().build()
        workspace = WorkspaceRepositoryImpl(db.workspaceDao())
        val todoRepo = TodoRepositoryImpl(db.todoDao())
        val goalRepo = GoalRepositoryImpl(db)
        assembler = ContextAssembler(
            todoRepository = todoRepo,
            goalRepository = goalRepo,
            chatRepository = ChatRepositoryImpl(db.chatDao(), db.chatSummaryDao()),
            reportRepository = StudyReportRepositoryImpl(db.studyReportDao()),
            pomodoroRepository = PomodoroRepositoryImpl(db.pomodoroDao()),
            sleepRepository = SleepRepositoryImpl(db.sleepDao()),
            budgetRepository = BudgetRepositoryImpl(db.budgetDao()),
            userStateRepository = UserStateRepositoryImpl(db.userStateDao()),
            workspaceRepository = workspace
        )
        goalA = goalRepo.add("目标 A", "", null, 1, now)
        goalB = goalRepo.add("目标 B", "", null, 2, now)
        t1 = insertTodo("数学一", "数学", goalA)
        t2 = insertTodo("英语一", "英语", goalA)
        t3 = insertTodo("数学二", "数学", goalB)
        d1 = workspace.addSource(t1, goalA, "数学", "upload", "数学资料A", "SECRET_A 导数", now = now)
        d2 = workspace.addSource(t2, goalA, "英语", "upload", "英语资料A", "SECRET_B 阅读", now = now)
        d3 = workspace.addSource(t3, goalB, "数学", "upload", "数学资料B", "SECRET_C 积分", now = now)
    }

    @After
    fun tearDown() { db.close() }

    private suspend fun insertTodo(title: String, subject: String, goalId: Long): Long =
        db.todoDao().insert(
            TodoEntity(
                title = title, subject = subject, detail = "", priority = 2, estimatedMinutes = 25,
                startTime = null, status = 0, aiGenerated = false, sortWeight = 0.0,
                createdAt = now, updatedAt = now, completedAt = null, goalId = goalId
            )
        )

    @Test
    fun accessibleTodoIdsFollowFourLevels() = runBlocking {
        assertEquals(setOf(t1), assembler.accessibleTodoIds(ChatScope.TODO, t1, "数学"))
        assertEquals(setOf(t1, t2), assembler.accessibleTodoIds(ChatScope.GOAL, goalA, ""))
        assertEquals(setOf(t1, t3), assembler.accessibleTodoIds(ChatScope.SUBJECT, 0, "数学"))
        assertEquals(setOf(t1, t2, t3), assembler.accessibleTodoIds(ChatScope.USER, 0, ""))
    }

    @Test
    fun fileReferenceFactsRespectScopeAndInjectFullContent() = runBlocking {
        val user = assembler.fileReferenceFacts(listOf(d1, d2, d3), ChatScope.USER, 0, "")
        assertTrue(user.contains("SECRET_A")); assertTrue(user.contains("SECRET_B")); assertTrue(user.contains("SECRET_C"))
        assertTrue(user.contains("【用户 @ 引用的文件"))

        val todo = assembler.fileReferenceFacts(listOf(d1, d2), ChatScope.TODO, t1, "数学")
        assertTrue(todo.contains("SECRET_A")); assertFalse(todo.contains("SECRET_B"))

        val subject = assembler.fileReferenceFacts(listOf(d1, d2, d3), ChatScope.SUBJECT, 0, "数学")
        assertTrue(subject.contains("SECRET_A")); assertTrue(subject.contains("SECRET_C")); assertFalse(subject.contains("SECRET_B"))

        val goal = assembler.fileReferenceFacts(listOf(d1, d3), ChatScope.GOAL, goalA, "")
        assertTrue(goal.contains("SECRET_A")); assertFalse(goal.contains("SECRET_C"))
    }

    @Test
    fun subjectReferenceFactsDownshiftAtButlerAndStayInsideGoal() = runBlocking {
        val user = assembler.subjectReferenceFacts("数学", ChatScope.USER, 0, "", now)
        assertTrue(user.contains("数学一")); assertTrue(user.contains("数学二")); assertFalse(user.contains("英语一"))

        val goal = assembler.subjectReferenceFacts("数学", ChatScope.GOAL, goalA, "", now)
        assertTrue(goal.contains("数学一")); assertTrue(goal.contains("数学资料A"))
        assertFalse(goal.contains("数学二")); assertFalse(goal.contains("SECRET_C"))

        // 低层 base facts 已覆盖本学科/当前待办，不再重复追加越权学科空间
        assertEquals("", assembler.subjectReferenceFacts("数学", ChatScope.TODO, t1, "数学", now))
        assertEquals("", assembler.subjectReferenceFacts("数学", ChatScope.SUBJECT, 0, "数学", now))
    }
}
