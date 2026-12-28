package com.tomato.clock.domain.chat

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.AiStreamEvent
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.ai.FakeAiClient
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.BudgetRepositoryImpl
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatRepositoryImpl
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.GoalRepositoryImpl
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.PomodoroRepositoryImpl
import com.tomato.clock.data.repository.SleepRepositoryImpl
import com.tomato.clock.data.repository.StudyReportRepositoryImpl
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.TodoRepositoryImpl
import com.tomato.clock.data.repository.UserStateRepositoryImpl
import com.tomato.clock.data.repository.WorkspaceRepository
import com.tomato.clock.data.repository.WorkspaceRepositoryImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 流式输出 + 思维链：AiStreamEvent → ChatViewModel.StreamingDraft → reasoning 落库。
 * 另覆盖默认 completeStream（旧 AiClient 实现）回退、[TODO] 流式脱敏、流式中断清理。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChatStreamingTest {

    private lateinit var db: AppDatabase
    private lateinit var chatRepository: ChatRepository
    private lateinit var todoRepository: TodoRepository
    private lateinit var pomodoroRepository: PomodoroRepository
    private lateinit var workspaceRepository: WorkspaceRepository
    private lateinit var assembler: ContextAssembler
    private val now = 1_700_000_000_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).allowMainThreadQueries().build()
        chatRepository = ChatRepositoryImpl(db.chatDao(), db.chatSummaryDao())
        todoRepository = TodoRepositoryImpl(db.todoDao())
        pomodoroRepository = PomodoroRepositoryImpl(db.pomodoroDao())
        workspaceRepository = WorkspaceRepositoryImpl(db.workspaceDao())
        assembler = ContextAssembler(
            todoRepository,
            GoalRepositoryImpl(db),
            chatRepository,
            StudyReportRepositoryImpl(db.studyReportDao()),
            pomodoroRepository,
            SleepRepositoryImpl(db.sleepDao()),
            BudgetRepositoryImpl(db.budgetDao()),
            UserStateRepositoryImpl(db.userStateDao()),
            workspaceRepository = workspaceRepository
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun makeVm(ai: AiClient) = ChatViewModel(
        scopeType = ChatScope.USER,
        scopeId = 0L,
        chatRepository = chatRepository,
        contextAssembler = assembler,
        aiClient = ai,
        todoRepository = todoRepository,
        pomodoroRepository = pomodoroRepository,
        now = { now }
    )

    /** 按脚本逐段回调流事件的 fake；afterEvent 在 ViewModel 处理 onEvent 之后采样草稿状态 */
    private class ScriptedStreamAiClient(
        private val events: List<AiStreamEvent>,
        private val result: AiResult<ChatResponse>,
        private val afterEvent: (AiStreamEvent) -> Unit = {}
    ) : AiClient {
        var requestCount: Int = 0
            private set
        var lastRequest: ChatRequest? = null
            private set

        override suspend fun isConfigured(): Boolean = true
        override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> = result
        override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> = AiResult.Failure.Disabled
        override suspend fun completeStream(
            request: ChatRequest,
            onEvent: suspend (AiStreamEvent) -> Unit
        ): AiResult<ChatResponse> {
            requestCount++
            lastRequest = request
            events.forEach {
                onEvent(it)
                afterEvent(it)
            }
            return result
        }
    }

    @Test
    fun streamingExposesIncrementalDraftThenPersistsReasoning() = runBlocking {
        lateinit var vm: ChatViewModel
        val reasoningSeen = mutableListOf<String>()
        val contentSeen = mutableListOf<String>()
        val ai = ScriptedStreamAiClient(
            events = listOf(
                AiStreamEvent.Reasoning("先看目标，"),
                AiStreamEvent.Reasoning("再定下一步。"),
                AiStreamEvent.Content("先做"),
                AiStreamEvent.Content("最小的一步。")
            ),
            result = AiResult.Success(
                ChatResponse("先做最小的一步。", 12, 7, reasoning = "先看目标，再定下一步。", reasoningTokens = 5)
            ),
            afterEvent = { e ->
                when (e) {
                    is AiStreamEvent.Reasoning -> reasoningSeen += vm.streaming.value?.reasoning.orEmpty()
                    is AiStreamEvent.Content -> contentSeen += vm.streaming.value?.content.orEmpty()
                    is AiStreamEvent.Done -> Unit
                }
            }
        )
        vm = makeVm(ai)
        vm.send("我该先做什么？")
        val msgs = withTimeout(5000) { vm.messages.first { it.size >= 2 } }

        assertEquals(listOf("先看目标，", "先看目标，再定下一步。"), reasoningSeen)
        assertEquals(listOf("先做", "先做最小的一步。"), contentSeen)
        assertNull(vm.streaming.value)
        assertTrue(vm.uiState.value is ChatUiState.Idle)
        assertEquals("先做最小的一步。", msgs.last().content)
        assertEquals("先看目标，再定下一步。", msgs.last().reasoning)
        assertEquals(7, msgs.last().completionTokens)
        assertEquals(5, msgs.last().reasoningTokens)
        assertEquals(ChatRoles.ASSISTANT, msgs.last().role)
        assertEquals(1, ai.requestCount)
        assertEquals(2, ai.lastRequest!!.messages.size)
        assertEquals(4096, ai.lastRequest!!.maxTokens)
    }

    @Test
    fun streamedTodoMarkerIsHiddenInDraftAndStrippedInFinalMessage() = runBlocking {
        lateinit var vm: ChatViewModel
        val contentSeen = mutableListOf<String>()
        val raw = "先列两件事。\n[TODO]{\"title\":\"复习指针\",\"minutes\":20}"
        val ai = ScriptedStreamAiClient(
            events = listOf(
                AiStreamEvent.Content("先列两件事。\n"),
                AiStreamEvent.Content("[TODO]{\"title\":\"复习指针\",\"minutes\":20}")
            ),
            result = AiResult.Success(ChatResponse(raw, 0, 0)),
            afterEvent = { e -> if (e is AiStreamEvent.Content) contentSeen += vm.streaming.value?.content.orEmpty() }
        )
        vm = makeVm(ai)
        vm.send("下一步做什么？")
        val msgs = withTimeout(5000) { vm.messages.first { it.size >= 2 } }

        assertEquals("先列两件事。", contentSeen[0])
        assertEquals("先列两件事。", contentSeen[1])
        assertEquals("先列两件事。", msgs.last().content)
        assertEquals("复习指针", vm.suggestion.value?.title)
        assertEquals(20, vm.suggestion.value?.minutes)
        assertEquals("", msgs.last().reasoning)
    }

    @Test
    fun streamFailureClearsDraftAndKeepsRetryFallback() = runBlocking {
        lateinit var vm: ChatViewModel
        var liveDraft: String? = null
        val ai = ScriptedStreamAiClient(
            events = listOf(AiStreamEvent.Reasoning("先想"), AiStreamEvent.Content("半句")),
            result = AiResult.Failure.Network(RuntimeException("drop")),
            afterEvent = { e -> if (e is AiStreamEvent.Content) liveDraft = vm.streaming.value?.content }
        )
        vm = makeVm(ai)
        vm.send("在吗")
        val msgs = withTimeout(5000) { vm.messages.first { it.size >= 2 } }

        assertEquals("半句", liveDraft)
        assertNull(vm.streaming.value)
        assertTrue(msgs.last().content.contains("本地模式"))
        val state = vm.uiState.value
        assertTrue(state is ChatUiState.Error && state.retryable)
    }

    @Test
    fun defaultCompleteStreamFallbackStillPersistsWholeReplyAndReasoning() = runBlocking {
        val ai = FakeAiClient().apply {
            nextResult = AiResult.Success(ChatResponse("完整回复", 3, 4, reasoning = "默认思维链"))
        }
        val vm = makeVm(ai)
        vm.send("hi")
        val msgs = withTimeout(5000) { vm.messages.first { it.size >= 2 } }

        assertEquals("完整回复", msgs.last().content)
        assertEquals("默认思维链", msgs.last().reasoning)
        assertNull(vm.streaming.value)
        assertEquals(1, ai.requestCount)
    }

    @Test
    fun emptyStreamSuccessShowsRetryableErrorInsteadOfBlankBubble() = runBlocking {
        val ai = ScriptedStreamAiClient(
            events = emptyList(),
            result = AiResult.Success(ChatResponse("", 0, 0))
        )
        val vm = makeVm(ai)
        vm.send("hi")
        val msgs = withTimeout(5000) { vm.messages.first { it.size >= 2 } }

        assertNull(vm.streaming.value)
        assertTrue(msgs.last().content.contains("没有返回正文"))
        val state = vm.uiState.value
        assertTrue(state is ChatUiState.Error && state.retryable)
    }

    @Test
    fun reasoningOnlyReplyKeepsReasoningAndShowsRetryableError() = runBlocking {
        val ai = ScriptedStreamAiClient(
            events = listOf(AiStreamEvent.Reasoning("想了很久")),
            result = AiResult.Success(
                ChatResponse("", 10, 2048, reasoning = "想了很久", reasoningTokens = 2047)
            )
        )
        val vm = makeVm(ai)
        vm.send("hi")
        val msgs = withTimeout(5000) { vm.messages.first { it.size >= 2 } }

        assertNull(vm.streaming.value)
        assertTrue(msgs.last().content.contains("没有返回正文"))
        assertEquals("想了很久", msgs.last().reasoning)
        assertEquals(2048, msgs.last().completionTokens)
        assertEquals(2047, msgs.last().reasoningTokens)
        val state = vm.uiState.value
        assertTrue(state is ChatUiState.Error && state.retryable)
    }

    @Test
    fun rollbackUserMessage_deletesTailAndReturnsTextForEditing() = runBlocking {
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.USER, "第一问", now + 1)
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.ASSISTANT, "第一答", now + 2)
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.USER, "第二问", now + 3)
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.ASSISTANT, "第二答", now + 4)
        val vm = makeVm(FakeAiClient())
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        val target = rows.first { it.content == "第二问" }

        vm.rollback(target)
        val pending = withTimeout(5000) { vm.pendingEditText.first { it == "第二问" } }

        assertEquals("第二问", pending)
        val after = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        assertEquals(listOf("第一问", "第一答"), after.map { it.content })
        vm.consumeEditText()
        assertNull(vm.pendingEditText.value)
    }

    @Test
    fun rollbackAssistantMessage_deletesItsTailAndRegenerates() = runBlocking {
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.USER, "第一问", now + 1)
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.ASSISTANT, "旧答", now + 2)
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.USER, "第二问", now + 3)
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.ASSISTANT, "第二答", now + 4)
        val ai = ScriptedStreamAiClient(
            events = listOf(AiStreamEvent.Content("新答")),
            result = AiResult.Success(ChatResponse("新答", 9, 4, reasoning = "再想", reasoningTokens = 2))
        )
        val vm = makeVm(ai)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()

        vm.rollback(rows.first { it.content == "旧答" })
        val after = withTimeout(5000) {
            chatRepository.observeMessages(ChatScope.USER, 0L, 50).first { it.size == 2 && it.last().content == "新答" }
        }

        assertEquals(listOf("第一问", "新答"), after.map { it.content })
        assertEquals("再想", after.last().reasoning)
        assertEquals(4, after.last().completionTokens)
        assertEquals(2, after.last().reasoningTokens)
        assertEquals(1, ai.requestCount)
        val sent = ai.lastRequest!!.messages
        assertEquals(2, sent.size)
        assertEquals(ChatRole.USER, sent.last().role)
        assertEquals("第一问", (sent.last().content as ChatContent.Text).text)
        assertNull(vm.pendingEditText.value)
    }

    @Test
    fun rollbackAssistantWithoutPreviousUserJustDeletesReply() = runBlocking {
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.ASSISTANT, "孤立的答", now + 1)
        val ai = ScriptedStreamAiClient(events = emptyList(), result = AiResult.Success(ChatResponse("x", 0, 0)))
        val vm = makeVm(ai)
        val target = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first().first()

        vm.rollback(target)
        val after = withTimeout(5000) { chatRepository.observeMessages(ChatScope.USER, 0L, 50).first { it.isEmpty() } }

        assertTrue(after.isEmpty())
        assertEquals(0, ai.requestCount)
    }

    @Test
    fun atFileAndSubjectReferencesInjectScopedFactsIntoSystemPrompt() = runBlocking {
        val tid = db.todoDao().insert(
            TodoEntity(
                title = "数学复习", subject = "数学", detail = "", priority = 2, estimatedMinutes = 25,
                startTime = null, status = 0, aiGenerated = false, sortWeight = 0.0,
                createdAt = now, updatedAt = now, completedAt = null
            )
        )
        val docId = workspaceRepository.addSource(
            todoId = tid, goalId = null, subject = "数学", kind = "upload",
            title = "高数笔记", content = "MY_SECRET_CONTENT 导数公式", now = now
        )
        val ai = ScriptedStreamAiClient(
            events = listOf(AiStreamEvent.Content("好")),
            result = AiResult.Success(ChatResponse("好", 1, 1))
        )
        val vm = makeVm(ai)
        vm.send("看 @文件[高数笔记]($docId) 和 @学科[数学]")
        withTimeout(5000) { vm.messages.first { it.size >= 2 } }

        val system = (ai.lastRequest!!.messages.first().content as ChatContent.Text).text
        assertTrue(system.contains("MY_SECRET_CONTENT"))
        assertTrue(system.contains("【当前学科】数学"))
        assertEquals(1, ai.requestCount)
    }

    @Test
    fun slashSkillTokenIsExpandedBeforeSending() = runBlocking {
        val ai = ScriptedStreamAiClient(
            events = listOf(AiStreamEvent.Content("好")),
            result = AiResult.Success(ChatResponse("好", 1, 1))
        )
        val vm = makeVm(ai)
        val prompt = ChatSkills.all.first { it.id == "decompose" }.prompt
        vm.send("/拆解任务 我的高数练习")
        val msgs = withTimeout(5000) { vm.messages.first { it.size >= 2 } }

        assertEquals(prompt + " 我的高数练习", msgs.first().content)
        assertTrue(!msgs.first().content.contains("/拆解任务"))
        val sent = (ai.lastRequest!!.messages.last().content as ChatContent.Text).text
        assertEquals(prompt + " 我的高数练习", sent)
    }
}
