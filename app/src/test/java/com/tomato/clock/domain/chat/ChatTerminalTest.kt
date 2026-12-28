package com.tomato.clock.domain.chat

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.FakeAiClient
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.CmdAuditEntity
import com.tomato.clock.data.repository.BudgetRepositoryImpl
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatRepositoryImpl
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.CmdAuditRepository
import com.tomato.clock.data.repository.GoalRepositoryImpl
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.PomodoroRepositoryImpl
import com.tomato.clock.data.repository.SleepRepositoryImpl
import com.tomato.clock.data.repository.StudyReportRepositoryImpl
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.TodoRepositoryImpl
import com.tomato.clock.data.repository.UserStateRepositoryImpl
import com.tomato.clock.domain.state.FakeStatePomodoroRepository
import com.tomato.clock.domain.state.FakeUserStateRepository
import com.tomato.clock.domain.state.StateUpdater
import com.tomato.clock.domain.todo.FakeTodoRepository
import com.tomato.clock.domain.termux.CommandPipeline
import com.tomato.clock.domain.termux.ExecResult
import com.tomato.clock.domain.termux.RiskClassifier
import com.tomato.clock.domain.termux.TerminalRunState
import com.tomato.clock.domain.termux.TermuxAiAdvisor
import com.tomato.clock.domain.termux.TermuxCommandExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * /终端命令 → 对话内终端工具卡：AI 规划 → 自动执行 / 待确认 / 取消 / 文件编辑（base64 安全写）→ 状态原地落库。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChatTerminalTest {

    private lateinit var db: AppDatabase
    private lateinit var chatRepository: ChatRepository
    private lateinit var todoRepository: TodoRepository
    private lateinit var pomodoroRepository: PomodoroRepository
    private lateinit var assembler: ContextAssembler
    private lateinit var ai: FakeAiClient
    private lateinit var executor: FakeExecutor
    private lateinit var audit: FakeAudit
    private lateinit var pipeline: CommandPipeline
    private lateinit var advisor: TermuxAiAdvisor
    private val now = 1_700_000_000_000L

    private class FakeExecutor(context: Context) : TermuxCommandExecutor(context) {
        val calls = mutableListOf<String>()
        var next: ExecResult = ExecResult("ok", "done", 42)
        override fun isTermuxInstalled(): Boolean = true
        override suspend fun execute(command: String): ExecResult {
            calls += command
            return next
        }
    }

    private class FakeAudit : CmdAuditRepository {
        data class Row(val command: String, val risk: Int, val executed: Boolean, val success: Boolean?)
        val rows = mutableListOf<Row>()
        override fun observeRecent(limit: Int): Flow<List<CmdAuditEntity>> = flowOf(emptyList())
        override suspend fun record(
            command: String, riskLevel: Int, executed: Boolean,
            success: Boolean?, durationMs: Long?, now: Long
        ): Long {
            rows += Row(command, riskLevel, executed, success)
            return rows.size.toLong()
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).allowMainThreadQueries().build()
        chatRepository = ChatRepositoryImpl(db.chatDao(), db.chatSummaryDao())
        todoRepository = TodoRepositoryImpl(db.todoDao())
        pomodoroRepository = PomodoroRepositoryImpl(db.pomodoroDao())
        assembler = ContextAssembler(
            todoRepository, GoalRepositoryImpl(db), chatRepository,
            StudyReportRepositoryImpl(db.studyReportDao()), pomodoroRepository,
            SleepRepositoryImpl(db.sleepDao()), BudgetRepositoryImpl(db.budgetDao()),
            UserStateRepositoryImpl(db.userStateDao())
        )
        ai = FakeAiClient()
        executor = FakeExecutor(ApplicationProvider.getApplicationContext())
        audit = FakeAudit()
        val updater = StateUpdater(
            userStateRepository = FakeUserStateRepository(),
            todoRepository = FakeTodoRepository(),
            pomodoroRepository = FakeStatePomodoroRepository(),
            now = { now }
        )
        pipeline = CommandPipeline(executor, audit, updater, now = { now })
        advisor = TermuxAiAdvisor(ai)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun makeVm() = ChatViewModel(
        scopeType = ChatScope.USER, scopeId = 0L, chatRepository = chatRepository,
        contextAssembler = assembler, aiClient = ai, todoRepository = todoRepository,
        pomodoroRepository = pomodoroRepository, now = { now },
        termuxAiAdvisor = advisor, commandPipeline = pipeline
    )

    private fun commandJson(command: String, risk: Int) = AiResult.Success(buildJsonObject {
        put("command", command); put("declaredRisk", risk); put("reason", "测试规划")
    })

    private fun editJson(path: String, content: String, append: Boolean = false) = AiResult.Success(buildJsonObject {
        put("tool", "edit"); put("path", path); put("content", content); put("append", append); put("reason", "写笔记")
    })

    private suspend fun ChatViewModel.waitTool(predicate: (TerminalRunState) -> Boolean): List<com.tomato.clock.data.db.ChatMessageEntity> =
        withTimeout(5000) {
            messages.first { list ->
                list.lastOrNull()?.let { TerminalRunState.decodeOrNull(it.content) }?.let(predicate) == true
            }
        }

    @Test
    fun lowRiskTerminalAutoRunsAndPersistsToolCard() = runBlocking {
        ai.nextJsonObject = commandJson("am broadcast -n com.tomato.clock/.service.reminder.TermuxReminderReceiver -a com.tomato.clock.action.TERMUX_REMINDER --es text 'drink water'", 0)
        executor.next = ExecResult("ok", "toast shown", 42)
        val vm = makeVm()
        vm.send("/终端命令 提醒我喝水")
        val msgs = vm.waitTool { it.status == TerminalRunState.OK }

        assertEquals(2, msgs.size)
        assertEquals(ChatRoles.USER, msgs[0].role)
        assertTrue(msgs[0].content.startsWith("/终端命令"))
        assertEquals(ChatRoles.TOOL, msgs[1].role)
        val st = TerminalRunState.decodeOrNull(msgs[1].content)!!
        assertEquals("提醒我喝水", st.task)
        assertEquals("am broadcast -n com.tomato.clock/.service.reminder.TermuxReminderReceiver -a com.tomato.clock.action.TERMUX_REMINDER --es text 'drink water'", st.command)
        assertEquals("toast shown", st.output)
        assertEquals(42L, st.durationMs)
        assertEquals(listOf("am broadcast -n com.tomato.clock/.service.reminder.TermuxReminderReceiver -a com.tomato.clock.action.TERMUX_REMINDER --es text 'drink water'"), executor.calls)
        assertEquals(1, audit.rows.size)
    }

    @Test
    fun mediumRiskTerminalWaitsForConfirmThenExecutes() = runBlocking {
        ai.nextJsonObject = commandJson("echo hi > /sdcard/note.txt", 1)
        val vm = makeVm()
        vm.send("/终端命令 写个文件")
        val pending = vm.waitTool { it.status == TerminalRunState.AWAITING_CONFIRM }
        val st = TerminalRunState.decodeOrNull(pending.last().content)!!
        assertTrue(st.hazards.any { it.contains("写入") })
        assertTrue(executor.calls.isEmpty())

        vm.confirmTerminal(pending.last())
        val done = vm.waitTool { it.status == TerminalRunState.OK }
        assertEquals("done", TerminalRunState.decodeOrNull(done.last().content)?.output)
        assertEquals(listOf("echo hi > /sdcard/note.txt"), executor.calls)
        assertEquals(1, audit.rows.size)
    }

    @Test
    fun fileEditPlanShowsEditCardAndRunsBase64Write() = runBlocking {
        val path = "/sdcard/Documents/note.md"
        ai.nextJsonObject = editJson(path, "今天复习了极限。")
        executor.next = ExecResult("ok", "", 18)
        val vm = makeVm()
        vm.send("/终端命令 把复习内容写进 note.md")
        val pending = vm.waitTool { it.status == TerminalRunState.AWAITING_CONFIRM }
        val st = TerminalRunState.decodeOrNull(pending.last().content)!!
        assertEquals(TerminalRunState.KIND_EDIT, st.kind)
        assertEquals(path, st.editPath)
        assertEquals("今天复习了极限。", st.editContent)
        assertEquals(RiskClassifier.MEDIUM, st.actualRisk)
        assertTrue(st.command.startsWith("base64 -d <<< '"))
        assertTrue(st.command.endsWith(" > $path"))

        vm.confirmTerminal(pending.last())
        val done = vm.waitTool { it.status == TerminalRunState.OK }
        assertEquals(1, executor.calls.size)
        assertEquals(st.command, executor.calls[0])
        assertEquals(1, audit.rows[0].risk)
        assertTrue(audit.rows[0].executed)
        assertTrue(TerminalRunState.decodeOrNull(done.last().content)!!.isFinished)
    }

    @Test
    fun cancelPendingTerminalDoesNotExecute() = runBlocking {
        ai.nextJsonObject = commandJson("echo hi > /sdcard/note.txt", 1)
        val vm = makeVm()
        vm.send("/终端命令 写个文件")
        val pending = vm.waitTool { it.status == TerminalRunState.AWAITING_CONFIRM }
        vm.cancelTerminal(pending.last())
        val cancelled = vm.waitTool { it.status == TerminalRunState.CANCELLED }
        assertEquals(TerminalRunState.CANCELLED, TerminalRunState.decodeOrNull(cancelled.last().content)?.status)
        assertTrue(executor.calls.isEmpty())
        assertTrue(audit.rows.isEmpty())
    }

    @Test
    fun planFailureShowsPlanErrorAndDoesNotExecute() = runBlocking {
        ai.nextJsonObject = null // FakeAiClient → Disabled
        val vm = makeVm()
        vm.send("/终端命令 帮我查一下天气")
        val msgs = vm.waitTool { it.status == TerminalRunState.PLAN_ERROR }
        val st = TerminalRunState.decodeOrNull(msgs.last().content)!!
        assertTrue(st.error.contains("AI 未启用"))
        assertFalse(st.isActive)
        assertTrue(executor.calls.isEmpty())
    }
}