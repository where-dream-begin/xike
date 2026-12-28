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
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.repository.BudgetRepositoryImpl
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatRepositoryImpl
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.GoalRepository
import com.tomato.clock.data.repository.GoalRepositoryImpl
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.PomodoroRepositoryImpl
import com.tomato.clock.data.repository.SleepRepositoryImpl
import com.tomato.clock.data.repository.StudyReportRepositoryImpl
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.TodoRepositoryImpl
import com.tomato.clock.data.repository.UserStateRepositoryImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 0.2.13 对话中途截断修复：finish_reason=length 自动续写合并、冒号兜底、上下文预算。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChatContinuationTest {

    private lateinit var db: AppDatabase
    private lateinit var chatRepository: ChatRepository
    private lateinit var todoRepository: TodoRepository
    private lateinit var goalRepository: GoalRepository
    private lateinit var pomodoroRepository: PomodoroRepository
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
        goalRepository = GoalRepositoryImpl(db)
        pomodoroRepository = PomodoroRepositoryImpl(db.pomodoroDao())
        assembler = ContextAssembler(
            todoRepository,
            goalRepository,
            chatRepository,
            StudyReportRepositoryImpl(db.studyReportDao()),
            pomodoroRepository,
            SleepRepositoryImpl(db.sleepDao()),
            BudgetRepositoryImpl(db.budgetDao()),
            UserStateRepositoryImpl(db.userStateDao())
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private class QueueChatClient(private val replies: List<ChatResponse>) : AiClient {
        var requestCount: Int = 0
            private set
        val requests = mutableListOf<ChatRequest>()
        override suspend fun isConfigured(): Boolean = true
        override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> =
            AiResult.Success(replies[requestCount.coerceAtMost(replies.lastIndex)])
        override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> =
            AiResult.Failure.Disabled
        override suspend fun completeStream(
            request: ChatRequest,
            onEvent: suspend (AiStreamEvent) -> Unit
        ): AiResult<ChatResponse> {
            requests += request
            val reply = replies[requestCount.coerceAtMost(replies.lastIndex)]
            requestCount++
            if (reply.reasoning.isNotEmpty()) onEvent(AiStreamEvent.Reasoning(reply.reasoning))
            if (reply.content.isNotEmpty()) onEvent(AiStreamEvent.Content(reply.content))
            onEvent(AiStreamEvent.Done(reply.promptTokens, reply.completionTokens))
            return AiResult.Success(reply)
        }
    }

    private fun makeVm(ai: AiClient, scopeType: Int = ChatScope.USER, scopeId: Long = 0L) = ChatViewModel(
        scopeType = scopeType, scopeId = scopeId, chatRepository = chatRepository,
        contextAssembler = assembler, aiClient = ai, todoRepository = todoRepository,
        pomodoroRepository = pomodoroRepository, now = { now }
    )

    private suspend fun awaitIdle(vm: ChatViewModel) = withTimeout(10_000) {
        while (vm.uiState.value is ChatUiState.Sending) delay(5)
    }

    private fun textOf(c: ChatContent): String = (c as ChatContent.Text).text

    @Test
    fun finishLength_autoContinuesAndMergesIntoSingleMessage() = runBlocking {
        val ai = QueueChatClient(
            listOf(
                ChatResponse("第一阶段：", 10, 50, reasoning = "思路一", reasoningTokens = 30, finishReason = "length"),
                ChatResponse("已补齐。", 20, 20, reasoning = "思路二", reasoningTokens = 10, finishReason = "stop")
            )
        )
        val vm = makeVm(ai)
        vm.send("继续")
        awaitIdle(vm)

        assertEquals(2, ai.requestCount)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        assertEquals(2, rows.size)
        assertEquals("第一阶段：已补齐。", rows.last().content)
        assertEquals("思路一思路二", rows.last().reasoning)
        assertEquals(70, rows.last().completionTokens)
        assertEquals(40, rows.last().reasoningTokens)
        assertNull(vm.streaming.value)
        val secondPrompt = textOf(ai.requests[1].messages.last().content)
        assertTrue(secondPrompt.contains("自动续写"))
        assertTrue(secondPrompt.contains("第一阶段："))
        assertEquals(4096, ai.requests[0].maxTokens)
    }

    @Test
    fun truncatedToolCallIsDroppedThenRegeneratedAfterContinuation() = runBlocking {
        val truncated = "先更新进度：\n" +
            "[TOOL]{\"name\":\"update_todo\",\"args\":{\"id\":999,\"progress\":50}}"
        val ai = QueueChatClient(
            listOf(
                ChatResponse(truncated, 10, 80, reasoning = "想", finishReason = "length"),
                ChatResponse("已补全并总结。", 20, 20, finishReason = "stop")
            )
        )
        val vm = makeVm(ai)
        vm.send("更新")
        awaitIdle(vm)

        assertEquals(2, ai.requestCount)
        assertNull(vm.toolPlan.value)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        assertEquals(2, rows.size)
        assertFalse(rows.last().content.contains("[TOOL]"))
        assertTrue(rows.last().content.contains("先更新进度："))
        assertTrue(rows.last().content.endsWith("已补全并总结。"))
        val secondPrompt = textOf(ai.requests[1].messages.last().content)
        assertTrue(secondPrompt.contains("工具调用"))
        assertTrue(secondPrompt.contains("重新完整输出"))
    }

    @Test
    fun colonEndingWithoutFinishReason_autoContinuesOnce() = runBlocking {
        val ai = QueueChatClient(
            listOf(
                ChatResponse("第一阶段：", 10, 30, finishReason = "stop"),
                ChatResponse("这是续写内容。", 10, 30, finishReason = "stop")
            )
        )
        val vm = makeVm(ai)
        vm.send("写计划")
        awaitIdle(vm)

        assertEquals(2, ai.requestCount)
        val last = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first().last()
        assertEquals("第一阶段：这是续写内容。", last.content)
    }

    @Test
    fun repeatedLength_stopsAfterTwoAutomaticContinuesWithNotice() = runBlocking {
        val ai = QueueChatClient(
            listOf("第一段", "第二段", "第三段", "第四段").map {
                ChatResponse(it, 10, 30, finishReason = "length")
            }
        )
        val vm = makeVm(ai)
        vm.send("写长文")
        awaitIdle(vm)

        assertEquals(3, ai.requestCount)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        assertEquals(2, rows.size)
        assertEquals("第一段第二段第三段", rows.last().content)
        val st = vm.uiState.value
        assertTrue(st is ChatUiState.Error)
        assertFalse((st as ChatUiState.Error).retryable)
    }

    @Test
    fun goalFacts_capsDigestsAndDocsForLargeGoal() = runBlocking {
        val gid = goalRepository.add("大目标", "", null, 1, now)
        repeat(30) { i ->
            val tid = todoRepository.addFromChat("任务$i", 25, null, gid, now + i)
            chatRepository.append(ChatScope.TODO, tid, ChatRoles.USER, "问题$i", now + i)
            chatRepository.append(ChatScope.TODO, tid, ChatRoles.ASSISTANT, "回答$i", now + i)
        }
        val facts = assembler.goalScopeFacts(gid, now)
        // 全部 30 个 id 仍可被 AI 看到，但只展开 10 条对话摘要
        for (i in 0 until 30) assertTrue("缺少任务$i", facts.contains("任务$i"))
        assertEquals(10, Regex("· 对话：").findAll(facts).count())
        assertTrue(facts.contains("以上 30 条待办均已列出索引"))
        assertTrue(facts.contains("其中 20 条未附对话摘要"))
        assertFalse(facts.contains("其余 20 条待办仅列索引"))
        assertTrue("facts 过长：${facts.length}", facts.length < 8000)
    }

    @Test
    fun longHistory_isTrimmedByCharBudgetButKeepsLatestUser() = runBlocking {
        repeat(12) { i ->
            chatRepository.append(ChatScope.USER, 0L, ChatRoles.USER, "问$i" + "甲".repeat(1600), now + i * 2)
            chatRepository.append(ChatScope.USER, 0L, ChatRoles.ASSISTANT, "答$i" + "乙".repeat(1600), now + i * 2 + 1)
        }
        val ai = QueueChatClient(listOf(ChatResponse("好", 10, 10, finishReason = "stop")))
        val vm = makeVm(ai)
        vm.send("最后的问题")
        awaitIdle(vm)

        val sent = ai.requests.last().messages
        val nonSystem = sent.filter { it.role != ChatRole.SYSTEM }
        assertEquals("最后的问题", textOf(nonSystem.last().content))
        // 新用户消息 + 受限的历史：不会把 20 条×1000 字的完整历史全带进去
        val historyChars = nonSystem.dropLast(1).sumOf { textOf(it.content).length }
        assertTrue("historyChars=$historyChars", historyChars <= 5000)
        assertTrue("sent=${sent.size}", sent.size < 12)
        assertTrue(sent.any { textOf(it.content).contains("历史消息过长已省略") })
        // 0.2.14：预算略去旧消息时必须告诉 Agent 可用 search_history 找回，而不是硬裁后失忆
        assertTrue(sent.any { textOf(it.content).contains("search_history") })
    }

    @Test
    fun malformedToolLineWithStopFinish_autoContinuesAndRecovers() = runBlocking {
        val broken = "先给你排个表：\n[TOOL]{\"name\":\"add_todo\",\"args\":{\"title\":\"半截"
        val ai = QueueChatClient(
            listOf(
                ChatResponse(broken, 10, 60, finishReason = "stop"),
                ChatResponse("补齐后的总结。", 15, 20, finishReason = "stop")
            )
        )
        val vm = makeVm(ai)
        vm.send("帮我排期")
        awaitIdle(vm)

        assertEquals(2, ai.requestCount)
        assertNull(vm.toolPlan.value)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        assertEquals(2, rows.size)
        assertTrue(rows.last().content.contains("先给你排个表："))
        assertTrue(rows.last().content.endsWith("补齐后的总结。"))
        assertFalse(rows.last().content.contains("[TOOL]"))
        val secondPrompt = textOf(ai.requests[1].messages.last().content)
        assertTrue(secondPrompt.contains("工具调用"))
        assertTrue(secondPrompt.contains("重新完整输出"))
    }

    // ———————— 0.2.15：真机复现的「冒号重复后停住」回归 ————————

    @Test
    fun repeatedColonStop_continuesAgainDedupesAndRecovers() = runBlocking {
        val line = "先拉取完整清单，再逐条核对哪些不够细、不合理："
        val ai = QueueChatClient(
            listOf(
                ChatResponse(line, 10, 39, finishReason = "stop"),
                ChatResponse(line, 10, 39, finishReason = "stop"),
                ChatResponse("完整清单已拉取，现在开始逐条修改。", 10, 20, finishReason = "stop")
            )
        )
        val vm = makeVm(ai)
        vm.send("帮我看一下这个目标的所有待办")
        awaitIdle(vm)

        assertEquals(3, ai.requestCount)
        val last = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first().last()
        assertEquals(line + "完整清单已拉取，现在开始逐条修改。", last.content)
        assertEquals(1, Regex(Regex.escape(line)).findAll(last.content).count())
        assertTrue(vm.uiState.value is ChatUiState.Idle)
        // 第二次续写提示明确要求不得重复；并提示直接输出 [TOOL] 行
        val thirdPrompt = textOf(ai.requests[2].messages.last().content)
        assertTrue(thirdPrompt.contains("不要重复"))
        assertTrue(thirdPrompt.contains("[TOOL]"))
    }

    @Test
    fun repeatedColonStop_exhaustsWithErrorInsteadOfSilentTruncation() = runBlocking {
        val line = "先拉取完整清单，再逐条核对哪些不够细、不合理："
        val ai = QueueChatClient(listOf(ChatResponse(line, 10, 39, finishReason = "stop")))
        val vm = makeVm(ai)
        vm.send("帮我看一下这个目标的所有待办")
        awaitIdle(vm)

        assertEquals(3, ai.requestCount)
        val err = vm.uiState.value as? ChatUiState.Error
        assertTrue(err != null)
        assertTrue(!err!!.retryable)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        assertEquals(2, rows.size)
        assertEquals(line, rows.last().content) // 去重后不再显示两遍
        assertTrue(vm.streaming.value == null)
    }

    @Test
    fun nativeJsonToolCallInsideXml_executesListTodosInsteadOfTruncating() = runBlocking {
        todoRepository.addFromChat("数学卷子", 40, null, null, now)
        val reply = "先拉取完整清单，再逐条核对：\n<tool_call>{\"name\":\"list_todos\",\"arguments\":{\"status\":\"active\",\"limit\":5}}</tool_call>"
        val ai = QueueChatClient(
            listOf(ChatResponse(reply, 10, 40), ChatResponse("清单里有一条「数学卷子」。", 10, 20))
        )
        val vm = makeVm(ai)
        vm.send("帮我看一下这个目标的所有待办")
        awaitIdle(vm)

        assertEquals(2, ai.requestCount)
        val fedBack = textOf(ai.requests[1].messages.last().content)
        assertTrue(fedBack.contains("数学卷子"))
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        assertTrue(rows.last().content.contains("数学卷子"))
        assertTrue(rows.none { it.content.contains("<tool_call>") || it.content.contains("[TOOL]") })
    }

    // ———————— 0.2.16：正文承诺「先去查」但没发 [TOOL] 行的自动追问 ————————

    @Test
    fun preamblePromiseWithoutToolCall_autoNudgesThenExecutesListTodos() = runBlocking {
        todoRepository.addFromChat("数学卷子", 40, null, null, now)
        val preamble = "我先把该目标下的全部待办拉出来核对细节。"
        val reasoning = "The user wants me to review all todos. Let me fetch the full list first."
        val ai = QueueChatClient(
            listOf(
                ChatResponse(preamble, 10, 174, reasoning = reasoning, reasoningTokens = 158, finishReason = "stop"),
                ChatResponse("[TOOL]{\"name\":\"list_todos\",\"args\":{\"status\":\"all\",\"limit\":20}}", 10, 24, finishReason = "stop"),
                ChatResponse("已拉取清单：数学卷子。", 10, 20, finishReason = "stop")
            )
        )
        val vm = makeVm(ai)
        vm.send("帮我看一下这个目标的所有待办")
        awaitIdle(vm)

        assertEquals(3, ai.requestCount)
        val nudge = textOf(ai.requests[1].messages.last().content)
        assertTrue(nudge.contains("没有输出任何 [TOOL]"))
        assertTrue(nudge.contains("list_todos"))
        val fed = textOf(ai.requests[2].messages.last().content)
        assertTrue(fed.contains("数学卷子"))
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        assertEquals(preamble, rows[1].content)
        assertEquals("已拉取清单：数学卷子。", rows.last().content)
        assertTrue(rows.none { it.content.contains("[TOOL]") })
        assertTrue(vm.uiState.value is ChatUiState.Idle)
    }

    @Test
    fun reasoningOnlyToolIntent_alsoTriggersNudge() = runBlocking {
        val ai = QueueChatClient(
            listOf(
                ChatResponse("稍等，我处理一下。", 10, 30, reasoning = "Let me call list_todos to get details.", finishReason = "stop"),
                ChatResponse("处理完毕。", 10, 10, finishReason = "stop")
            )
        )
        val vm = makeVm(ai)
        vm.send("帮我查一下")
        awaitIdle(vm)

        assertEquals(2, ai.requestCount)
        assertTrue(textOf(ai.requests[1].messages.last().content).contains("没有输出任何 [TOOL]"))
        val last = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first().last()
        assertEquals("稍等，我处理一下。处理完毕。", last.content)
    }

    @Test
    fun repeatedPromiseWithoutToolCall_exhaustsWithNoticeNotSilentStop() = runBlocking {
        val preamble = "我先把该目标下的全部待办拉出来核对细节。"
        val ai = QueueChatClient(
            listOf(ChatResponse(preamble, 10, 30, reasoning = "Let me fetch the full list first.", finishReason = "stop"))
        )
        val vm = makeVm(ai)
        vm.send("帮我看一下这个目标的所有待办")
        awaitIdle(vm)

        assertEquals(3, ai.requestCount)
        val err = vm.uiState.value as? ChatUiState.Error
        assertTrue(err != null)
        assertTrue(err!!.message.contains("没有发出工具调用"))
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        assertEquals(preamble, rows.last().content)
        assertNull(vm.streaming.value)
    }

    @Test
    fun explicitNoToolReasoning_doesNotTriggerNudge() = runBlocking {
        val ai = QueueChatClient(
            listOf(ChatResponse("今天状态不错，先休息吧。", 10, 20, reasoning = "无需调用工具，直接回答即可。", finishReason = "stop"))
        )
        val vm = makeVm(ai)
        vm.send("我现在状态怎么样")
        awaitIdle(vm)

        assertEquals(1, ai.requestCount)
        assertTrue(vm.uiState.value is ChatUiState.Idle)
    }
}