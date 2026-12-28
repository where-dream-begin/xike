package com.tomato.clock.domain.chat

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.AiStreamEvent
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.data.db.AppDatabase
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
import com.tomato.clock.domain.chat.tools.DeviceStatus
import com.tomato.clock.domain.chat.tools.DeviceStatusProvider
import com.tomato.clock.domain.chat.tools.HealthFacts
import com.tomato.clock.domain.chat.tools.HealthFactsProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 2026-12-27 0.2.6：单轮多工具
 * - 写入类：一次回复里的多条 add_todo 汇总成确认卡，确认后才落库，执行结果回灌给 AI 收尾；
 * - 查询类：list_todos 自动执行并把结果回灌，AI 在同一轮里继续下一批调用。
 */
@RunWith(RobolectricTestRunner::class)
class ChatMultiToolTest {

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

    private fun makeVm(
        ai: AiClient,
        device: DeviceStatusProvider? = null,
        health: HealthFactsProvider? = null
    ) = ChatViewModel(
        scopeType = ChatScope.USER,
        scopeId = 0L,
        chatRepository = chatRepository,
        contextAssembler = assembler,
        aiClient = ai,
        todoRepository = todoRepository,
        pomodoroRepository = pomodoroRepository,
        now = { now },
        deviceStatusProvider = device,
        healthFactsProvider = health
    )

    /** 按顺序返回预设回复的流式 fake */
    private class QueueAiClient(private val replies: List<String>) : AiClient {
        var requestCount: Int = 0
            private set
        var lastRequest: ChatRequest? = null
            private set

        override suspend fun isConfigured(): Boolean = true
        override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> =
            AiResult.Success(ChatResponse("", 1, 1))
        override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> =
            AiResult.Failure.Disabled
        override suspend fun completeStream(
            request: ChatRequest,
            onEvent: suspend (AiStreamEvent) -> Unit
        ): AiResult<ChatResponse> {
            lastRequest = request
            val reply = replies[requestCount.coerceAtMost(replies.lastIndex)]
            requestCount++
            onEvent(AiStreamEvent.Content(reply))
            return AiResult.Success(ChatResponse(reply, 10, 5))
        }
    }

    /** 0.2.14：流式挂起，等待用户点停止（模拟长任务/长回复） */
    private class HangingAiClient : AiClient {
        var started: Boolean = false
            private set
        override suspend fun isConfigured(): Boolean = true
        override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> = AiResult.Failure.Disabled
        override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> = AiResult.Failure.Disabled
        override suspend fun completeStream(
            request: ChatRequest,
            onEvent: suspend (AiStreamEvent) -> Unit
        ): AiResult<ChatResponse> {
            started = true
            onEvent(AiStreamEvent.Content("写到一半"))
            awaitCancellation()
        }
    }

    private suspend fun awaitIdle(vm: ChatViewModel) = withTimeout(10_000) {
        while (vm.uiState.value is ChatUiState.Sending) delay(5)
    }

    @Test
    fun multipleAddTodos_areBatchedThenConfirmed() = runBlocking {
        val reply = """
            我一次帮你加三条。
            [TOOL]{"name":"add_todo","args":{"title":"背单词","minutes":20}}
            [TOOL]{"name":"add_todo","args":{"title":"听力精听","minutes":30}}
            [TOOL]{"name":"add_todo","args":{"title":"错题回顾","minutes":15}}
        """.trimIndent()
        val ai = QueueAiClient(listOf(reply, "三条都加好了。"))
        val vm = makeVm(ai)

        vm.send("帮我加三条待办")
        awaitIdle(vm)

        // 未确认前不落库，只出确认卡
        val plan = vm.toolPlan.value
        assertTrue(plan != null)
        assertEquals(3, plan!!.calls.size)
        assertTrue(todoRepository.observeTodos().first().isEmpty())
        assertEquals(1, ai.requestCount)

        vm.confirmToolPlan()
        awaitIdle(vm)

        assertEquals(3, todoRepository.observeTodos().first().size)
        assertNull(vm.toolPlan.value)
        // 执行结果回灌 → 同一轮里 AI 收尾第二次请求
        assertEquals(2, ai.requestCount)
        val toolMsg = ai.lastRequest!!.messages.last()
        assertTrue((toolMsg.content as ChatContent.Text).text.contains("工具执行结果"))
    }

    @Test
    fun listTodos_isAutoExecutedAndFedBackInSameTurn() = runBlocking {
        todoRepository.addFromChat("数学卷子", 40, null, null, now)
        val ai = QueueAiClient(
            listOf(
                """我先看下清单。
                [TOOL]{"name":"list_todos","args":{"status":"active"}}""".trimIndent(),
                "你现在有一条「数学卷子」。"
            )
        )
        val vm = makeVm(ai)

        vm.send("我有什么待办")
        awaitIdle(vm)

        // 查询类不需要确认，直接在同一轮里续跑一次
        assertNull(vm.toolPlan.value)
        assertEquals(2, ai.requestCount)
        val fedBack = (ai.lastRequest!!.messages.last().content as ChatContent.Text).text
        assertTrue(fedBack.contains("数学卷子"))
        val last = chatRepository.observeMessages(ChatScope.USER, 0L, 10).first().last()
        assertEquals(ChatRoles.ASSISTANT, last.role)
        assertTrue(last.content.contains("数学卷子"))
    }

    @Test
    fun dismissedPlan_doesNotTouchData() = runBlocking {
        val ai = QueueAiClient(
            listOf(
                """好的。
                [TOOL]{"name":"delete_todo","args":{"id":1}}""".trimIndent()
            )
        )
        todoRepository.addFromChat("保留我", 25, null, null, now)
        val vm = makeVm(ai)

        vm.send("删掉第一条")
        awaitIdle(vm)
        assertTrue(vm.toolPlan.value != null)
        vm.dismissToolPlan()
        awaitIdle(vm)

        assertNull(vm.toolPlan.value)
        val todos = todoRepository.observeTodos().first()
        assertEquals(1, todos.size)
        assertEquals("保留我", todos.first().title)
    }

    // ———————— 0.2.8：模型不守协议时不把 XML 噪音落库 ————————
    // （0.2.10 起 ask_user_question 改为结构化选项卡，见下方用例）

    // ———————— 0.2.10：AI 主动提问（结构化选项卡） ————————

    @Test
    fun nativeXmlAskUser_opensQuestionCardWithoutLeakingXml() = runBlocking {
        val reply = """
            我先确认几个关键点。
            <tool_call><function=ask_user_question><parameter=questions>[{"question":"旧的 6 条通用待办怎么处理？","header":"旧待办","options":[{"label":"替换为知识点专项","description":"删掉通用待办"},{"label":"保留并叠加","description":"留作茧线"}]}]</parameter></function></tool_call>
        """.trimIndent()
        val ai = QueueAiClient(listOf(reply, "好的，我按你的选择开始。"))
        val vm = makeVm(ai)

        vm.send("帮我重新细化目标")
        awaitIdle(vm)

        assertNull(vm.toolPlan.value)
        val ask = vm.ask.value
        assertTrue(ask != null)
        assertEquals(1, ask!!.questions.size)
        assertEquals("旧的 6 条通用待办怎么处理？", ask.questions[0].question)
        assertEquals(2, ask.questions[0].options.size)
        // 原始 XML 绝不落库
        val all = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertTrue(all.none { it.content.contains("<tool_call>") || it.content.contains("<parameter=") })

        // 回答后作为用户消息回灌，AI 在同一轮继续
        vm.answerAsk(listOf("保留并叠加"))
        awaitIdle(vm)

        assertNull(vm.ask.value)
        val after = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertTrue(after.any { it.role == ChatRoles.USER && it.content.contains("保留并叠加") })
        assertEquals(2, ai.requestCount)
    }

    @Test
    fun askUserQuestion_viaToolProtocol_parsesMultipleQuestions() = runBlocking {
        val reply = """[TOOL]{"name":"ask_user_question","args":{"questions":[{"question":"每周练几天？","header":"节奏","multiple":true,"options":["3 天","5 天"]}]}}"""
        val vm = makeVm(QueueAiClient(listOf(reply, "收到")))

        vm.send("排个学习计划")
        awaitIdle(vm)

        val ask = vm.ask.value
        assertTrue(ask != null)
        assertEquals(1, ask!!.questions.size)
        assertTrue(ask.questions[0].multiple)
        assertEquals(listOf("3 天", "5 天"), ask.questions[0].options.map { it.label })
    }

    @Test
    fun unknownTool_isIgnoredWithNotice() = runBlocking {
        val reply = """好的。
            [TOOL]{"name":"run_shell","args":{"cmd":"rm -rf /"}}""".trimIndent()
        val vm = makeVm(QueueAiClient(listOf(reply)))

        vm.send("帮我搜一下")
        awaitIdle(vm)

        assertNull(vm.toolPlan.value)
        assertEquals(0, todoRepository.observeTodos().first().size)
        assertTrue(vm.notice.value?.contains("run_shell") == true)
        val all = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertTrue(all.none { it.content.contains("[TOOL]") })
    }

    // ———————— 0.2.11 UI 工具 / 0.2.12 动态路由 ————————

    @Test
    fun reportProgress_setsTaskProgressCard() = runBlocking {
        val reply = """
            先汇报一下进度。
            [TOOL]{"name":"report_progress","args":{"title":"整理错题","steps":["读取笔记","分类错题","汇总"],"current":1}}
        """.trimIndent()
        val vm = makeVm(QueueAiClient(listOf(reply)))
        vm.send("帮我整理错题")
        awaitIdle(vm)
        val p = vm.taskProgress.value
        assertTrue(p != null)
        assertEquals("整理错题", p!!.title)
        assertEquals(listOf("读取笔记", "分类错题", "汇总"), p.steps)
        assertEquals(1, p.current)
        assertEquals(33, p.percent)
        assertNull(vm.toolPlan.value)
        vm.dismissTaskProgress()
        assertNull(vm.taskProgress.value)
    }

    @Test
    fun confirmAction_waitsForUserThenContinuesSameTurn() = runBlocking {
        val reply = """
            这个操作风险较高，先向你确认。
            [TOOL]{"name":"confirm_action","args":{"title":"清空旧待办","detail":"将删除 12 条旧待办","danger":"high"}}
        """.trimIndent()
        val ai = QueueAiClient(listOf(reply, "好的，已收到你的确认，开始执行。"))
        val vm = makeVm(ai)
        vm.send("清理旧待办")
        awaitIdle(vm)

        val pending = vm.confirmAction.value
        assertNotNull(pending)
        assertEquals("清空旧待办", pending!!.request.title)
        assertEquals("高", pending.request.danger)
        assertNull(vm.toolPlan.value)
        assertEquals(1, ai.requestCount)

        vm.answerConfirm(true)
        awaitIdle(vm)

        assertNull(vm.confirmAction.value)
        assertEquals(2, ai.requestCount)
        val fed = (ai.lastRequest!!.messages.last().content as ChatContent.Text).text
        assertTrue(fed.contains("用户已确认"))
    }

    @Test
    fun dynamicRouting_longTailToolNeedsSearchToolsFirst() = runBlocking {
        var reads = 0
        val device = object : DeviceStatusProvider {
            override fun read(): DeviceStatus { reads++; return DeviceStatus(80, true, "Wi-Fi") }
        }
        val ai = QueueAiClient(
            listOf(
                """
                    我先直接试一下。
                    [TOOL]{"name":"get_device_status","args":{}}
                """.trimIndent(),
                """[TOOL]{"name":"search_tools","args":{"query":"设备"}}""",
                """
                    已经拿到状态。
                    [TOOL]{"name":"get_device_status","args":{}}
                """.trimIndent(),
                // 0.2.14：第 3 批工具用完 → 额外一次「只总结不再调工具」的收尾回复
                "现在电量 80%，正在充电，网络是 Wi-Fi。"
            )
        )
        val vm = makeVm(ai, device)
        vm.send("看看手机状态")
        awaitIdle(vm)

        // 第 1 次未加载 → 被拦下并回灌；第 2 次 search_tools 加载成功；第 3 次才真正执行；第 4 次收尾总结
        assertEquals(1, reads)
        assertEquals(4, ai.requestCount)
        val wrapPrompt = (ai.lastRequest!!.messages.last().content as ChatContent.Text).text
        assertTrue(wrapPrompt.contains("工具轮次已达上限"))
        val all = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertTrue(all.none { it.content.contains("[TOOL]") })
        assertTrue(all.last().content.contains("80%"))
    }

    // ———————— 0.2.14：Agent 体验（历史回溯 / 收尾总结 / 可停止） ————————

    @Test
    fun searchHistory_readsOnlyCurrentScopeAndFeedsBackSnippets() = runBlocking {
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.USER, "我晚上10点后不喜欢被打扰", now)
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.ASSISTANT, "记住了，晚上10点后不打扰你。", now + 1)
        // 另一个 scope 的相似内容绝不能泄露给当前对话
        chatRepository.append(ChatScope.TODO, 999L, ChatRoles.USER, "别的地方也说不喜欢被打扰", now + 2)
        val ai = QueueAiClient(
            listOf(
                """[TOOL]{"name":"search_history","args":{"query":"被打扰","limit":2}}""".trimIndent(),
                "你之前说过：晚上10点后不喜欢被打扰。"
            )
        )
        val vm = makeVm(ai)
        vm.send("我之前说过什么作息偏好？")
        awaitIdle(vm)

        assertEquals(2, ai.requestCount)
        val fed = (ai.lastRequest!!.messages.last().content as ChatContent.Text).text
        assertTrue(fed.contains("晚上10点后不喜欢被打扰"))
        assertFalse(fed.contains("别的地方"))
        assertTrue(ChatTools.isKnownTool(ChatTools.SEARCH_HISTORY))
        assertTrue(ChatTools.isCoreTool(ChatTools.SEARCH_HISTORY))
        assertTrue(ChatTools.PROMPT.contains("search_history"))
    }

    @Test
    fun roundLimit_getsFinalSummaryInsteadOfSilentStop() = runBlocking {
        val ai = QueueAiClient(
            listOf(
                "先看看。\n[TOOL]{\"name\":\"list_todos\",\"args\":{\"status\":\"active\"}}\n[TOOL]{\"name\":\"get_time\",\"args\":{}}",
                "[TOOL]{\"name\":\"get_time\",\"args\":{}}",
                "[TOOL]{\"name\":\"get_time\",\"args\":{}}",
                "总结：已检查待办与时间，下一步先做数学卷子。"
            )
        )
        val vm = makeVm(ai)
        vm.send("帮我巡检今天的安排")
        awaitIdle(vm)

        // 3 批工具 + 1 次只总结的收尾调用（旧版会静默 finishRound，用户看不到任何结果）
        assertEquals(4, ai.requestCount)
        val wrapPrompt = (ai.lastRequest!!.messages.last().content as ChatContent.Text).text
        assertTrue(wrapPrompt.contains("工具轮次已达上限"))
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertTrue(rows.last().content.contains("总结：已检查待办与时间"))
        assertTrue(rows.none { it.content.contains("[TOOL]") })
    }

    @Test
    fun stop_cancelsStreamingMarksIdleAndClearsActivity() = runBlocking {
        val ai = HangingAiClient()
        val vm = makeVm(ai)
        vm.send("写一篇长文")
        assertTrue(vm.uiState.value is ChatUiState.Sending)
        // Room 的 buildReq 首次挂起后协程才进入 completeStream；等草稿出现再断言
        withTimeout(5_000) { while (vm.streaming.value == null) delay(5) }
        assertEquals("写到一半", vm.streaming.value?.content)
        assertEquals("正在思考…", vm.agentActivity.value)

        vm.stop()
        awaitIdle(vm)
        assertTrue(vm.uiState.value is ChatUiState.Idle)
        assertNull(vm.streaming.value)
        assertNull(vm.agentActivity.value)
        assertEquals("已停止本轮处理", vm.notice.value)
        assertTrue(ai.started)
        // 0.4.18：已生成的半截草稿会落库保留并标注「已停止生成」
        withTimeout(5_000) {
            while (chatRepository.observeMessages(ChatScope.USER, 0L, 20).first().size < 2) delay(5)
        }
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertEquals(2, rows.size)
        assertTrue(rows.last().content.startsWith("写到一半"))
        assertTrue(rows.last().content.contains("已停止生成"))
    }

    @Test
    fun retryRemovesPreviousFailureBubble() = runBlocking {
        val ai = ResultQueueAiClient(
            listOf(
                AiResult.Failure.Network(RuntimeException("离线")),
                AiResult.Success(ChatResponse("重试成功的回答", 10, 5))
            )
        )
        val vm = makeVm(ai)
        vm.send("帮我看看")
        awaitIdle(vm)
        assertTrue(vm.uiState.value is ChatUiState.Error)
        val failed = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertEquals(2, failed.size)
        assertTrue(failed.last().content.contains("这次没连上 AI"))

        vm.retry()
        awaitIdle(vm)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertEquals(2, rows.size)
        assertTrue(rows.last().content.contains("重试成功的回答"))
        assertTrue(rows.none { it.content.contains("这次没连上 AI") })
    }

    /** 按顺序返回预设 AiResult 的流式 fake（验证失败/重试分支） */
    private class ResultQueueAiClient(private val results: List<AiResult<ChatResponse>>) : AiClient {
        private var index = 0
        override suspend fun isConfigured(): Boolean = true
        override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> = AiResult.Failure.Disabled
        override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> = AiResult.Failure.Disabled
        override suspend fun completeStream(
            request: ChatRequest,
            onEvent: suspend (AiStreamEvent) -> Unit
        ): AiResult<ChatResponse> {
            val result = results[index.coerceAtMost(results.lastIndex)]
            index++
            if (result is AiResult.Success) onEvent(AiStreamEvent.Content(result.data.content))
            return result
        }
    }

    @Test
    fun toolObservationsAccumulateAcrossRounds() = runBlocking {
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.USER, "苹果计划：每天一个苹果", now)
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.USER, "香蕉计划：每天一根香蕉", now + 1)
        val ai = QueueAiClient(
            listOf(
                """[TOOL]{"name":"search_history","args":{"query":"苹果"}}""".trimIndent(),
                """[TOOL]{"name":"search_history","args":{"query":"香蕉"}}""".trimIndent(),
                """[TOOL]{"name":"get_time","args":{}}""".trimIndent(),
                "都记下了：苹果和香蕉的计划都找到了。"
            )
        )
        val vm = makeVm(ai)
        vm.send("帮我回忆水果计划")
        awaitIdle(vm)

        assertEquals(4, ai.requestCount) // 3 批工具 + 收尾总结
        // 收尾轮必须同时看到前 3 轮的观察结果，不能只剩最后一次 get_time
        val finalToolCtx = (ai.lastRequest!!.messages.last().content as ChatContent.Text).text
        assertTrue(finalToolCtx.contains("苹果计划：每天一个苹果"))
        assertTrue(finalToolCtx.contains("香蕉计划：每天一根香蕉"))
        assertTrue(finalToolCtx.contains("工具轮次已达上限"))
        assertTrue(chatRepository.observeMessages(ChatScope.USER, 0L, 20).first().last().content.contains("都记下了"))
    }
    // ———————— 0.2.17：单气泡 Agent 轨迹（toolTrace 持久化 + 实时工具名） ————————

    @Test
    fun listTodosTraceIsPersistedOnAssistantMessage() = runBlocking {
        todoRepository.addFromChat("数学卷子", 40, null, null, now)
        val ai = QueueAiClient(
            listOf(
                """我先看下清单。
                [TOOL]{"name":"list_todos","args":{"status":"active"}}""".trimIndent(),
                "你现在有一条「数学卷子」。"
            )
        )
        val vm = makeVm(ai)
        vm.send("我有什么待办")
        awaitIdle(vm)

        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        val preface = rows.first { it.role == ChatRoles.ASSISTANT && it.content.contains("我先看下清单") }
        val entries = ChatToolTraces.decode(preface.toolTrace)
        assertEquals(listOf("list_todos" to true), entries.map { it.name to it.ok })
        val entry = entries.single()
        assertTrue(entry.summary.contains("查询待办"))
        assertTrue(entry.input.contains("\"status\": \"active\""))
        assertTrue(entry.output.contains("数学卷子"))
        assertTrue(rows.last().content.contains("数学卷子"))
        assertTrue(ChatToolTraces.decode(rows.last().toolTrace).isEmpty())
    }

    @Test
    fun toolOnlyRoundCreatesEmptyPlaceholderWithTraceAndIsNotFedBackAsEmpty() = runBlocking {
        todoRepository.addFromChat("数学卷子", 40, null, null, now)
        val ai = QueueAiClient(
            listOf(
                """[TOOL]{"name":"list_todos","args":{"status":"active"}}""".trimIndent(),
                "你有一条「数学卷子」。"
            )
        )
        val vm = makeVm(ai)
        vm.send("我有什么待办")
        awaitIdle(vm)

        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertEquals(3, rows.size) // user + 空正文占位 assistant（带工具轨迹） + 最终总结
        assertEquals(ChatRoles.ASSISTANT, rows[1].role)
        assertEquals("", rows[1].content)
        val placeholderTrace = ChatToolTraces.decode(rows[1].toolTrace)
        assertEquals(listOf("list_todos" to true), placeholderTrace.map { it.name to it.ok })
        assertTrue(placeholderTrace.single().input.contains("\"status\": \"active\""))
        assertTrue(placeholderTrace.single().output.contains("数学卷子"))
        assertEquals("你有一条「数学卷子」。", rows.last().content)
        // 空正文占位不能回灌给模型（否则会多一条无意义 assistant 消息）
        assertEquals(2, ai.requestCount)
        assertTrue(ai.lastRequest!!.messages.none { (it.content as? ChatContent.Text)?.text?.isEmpty() == true })
    }

    @Test
    fun mutatingPlanTraceIsCompletedAfterConfirmation() = runBlocking {
        val reply = """我帮你加一条。
            [TOOL]{"name":"add_todo","args":{"title":"背单词","minutes":20}}""".trimIndent()
        val ai = QueueAiClient(listOf(reply, "已经加好了。"))
        val vm = makeVm(ai)
        vm.send("帮我加一条待办")
        awaitIdle(vm)
        val before = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        val preface = before.first { it.role == ChatRoles.ASSISTANT && it.content.contains("我帮你加一条") }
        assertTrue(ChatToolTraces.decode(preface.toolTrace).isEmpty()) // 还没执行，不谎报已调用

        vm.confirmToolPlan()
        awaitIdle(vm)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        val same = rows.first { it.id == preface.id }
        val entries = ChatToolTraces.decode(same.toolTrace)
        assertEquals(listOf("add_todo" to true), entries.map { it.name to it.ok })
        assertTrue(entries.single().summary.contains("背单词"))
        assertTrue(entries.single().summary.contains("20 分钟"))
        assertTrue(entries.single().input.contains("\"title\": \"背单词\""))
        assertTrue(entries.single().output.contains("背单词"))
        // 本地回执仍落库作为模型上下文；但用户可见的时间线里已折叠掉，不再看到长文
        assertTrue(rows.any { it.content.startsWith("已执行 ") })
        val visible = buildChatTimeline(rows).filterIsInstance<ChatTimelineEntry.Assistant>().flatMap { it.messages }
        assertTrue(visible.none { it.content.startsWith("已执行 ") || it.content.contains("- 成功：") })
        assertEquals("已经加好了。", rows.last().content)
    }

    @Test
    fun toolActivityShowsConcreteToolNameWhileExecuting() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val health = object : HealthFactsProvider {
            override suspend fun read(): HealthFacts {
                gate.await()
                return HealthFacts(steps = 1234)
            }
        }
        val ai = QueueAiClient(
            listOf(
                """[TOOL]{"name":"search_tools","args":{"query":"健康"}}""".trimIndent(),
                """[TOOL]{"name":"get_health_data","args":{}}""".trimIndent(),
                "健康数据已读取。"
            )
        )
        val vm = makeVm(ai, health = health)
        vm.send("看看我的健康数据")
        withTimeout(5_000) { while (vm.agentActivity.value != "正在调用 get_health_data 工具…") delay(5) }
        assertEquals("正在调用 get_health_data 工具…", vm.agentActivity.value)
        gate.complete(Unit)
        awaitIdle(vm)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        val allTrace = rows.flatMap { ChatToolTraces.decode(it.toolTrace) }
        assertTrue(allTrace.any { it.name == "search_tools" && it.ok == true }) // 长尾检索加载的记录
        assertTrue(allTrace.any { it.name == "get_health_data" && it.ok == true })
        assertEquals("健康数据已读取。", rows.last().content)
    }

    // ———————— 0.2.18：真机 8 条多行 update_todo 泄漏修复 ————————

    @Test
    fun multilineAdjacentUpdateTodoReplyOpensPlanAndNeverLeaksProtocol() = runBlocking {
        val dates = listOf("2026-12-28", "2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02", "2027-01-02")
        val ids = mutableListOf<Long>()
        repeat(8) { i -> ids += todoRepository.addFromChat("待办 ${i + 1}", 25, null, null, now) }
        // 复刻真机输出："args": 后换行、每个 } } 后紧跟 [TOOL] 再换行写下一个 JSON
        val reply = buildString {
            append("好，开始批量写入日期，第一批 8 条：\n")
            dates.forEachIndexed { i, date ->
                if (i == 0) append("[TOOL]") else append("[TOOL]\n")
                append("{\"name\":\"update_todo\",\"args\":\n{\"id\":${ids[i]},\"date\":\"$date\"}}")
            }
        }
        val ai = QueueAiClient(listOf(reply, "8 条待办日期都已更新。"))
        val vm = makeVm(ai)
        vm.send("把这批待办的日期改好")
        awaitIdle(vm)

        assertEquals(1, ai.requestCount)
        val plan = vm.toolPlan.value
        assertNotNull(plan)
        assertEquals(8, plan!!.calls.size)
        assertEquals(ids, plan.calls.map { it.int("id")?.toLong() })
        assertTrue(todoRepository.observeTodos().first().all { it.startTime == null })
        val before = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertTrue(before.none { it.content.contains("[TOOL]") || it.content.contains("\"name\":\"update_todo\"") })
        assertEquals("好，开始批量写入日期，第一批 8 条：", before.first { it.role == ChatRoles.ASSISTANT }.content)

        vm.confirmToolPlan()
        awaitIdle(vm)

        assertEquals(2, ai.requestCount)
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        val byId = todoRepository.observeTodos().first().associateBy { it.id }
        ids.forEachIndexed { i, id -> assertEquals(dates[i], fmt.format(byId[id]!!.startTime!!)) }
        val after = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertTrue(after.none { it.content.contains("[TOOL]") || it.content.contains("\"name\":\"update_todo\"") })
        // 0.2.19：回执只留作模型上下文（零 token），用户可见时间线把它折叠进工具调用行
        val receipt = after.single { it.content.startsWith("已执行 8/8 项：") }
        assertEquals(0, receipt.completionTokens)
        val visible = buildChatTimeline(after).filterIsInstance<ChatTimelineEntry.Assistant>().single().messages
        assertEquals(2, visible.size) // source assistant + AI 收尾，回执已折进 trace
        assertTrue(visible.none { it.content.contains("已执行 ") || it.content.contains("- 成功：") })
        assertEquals(4, after.size) // user + source assistant + 上下文回执 + AI 收尾
        val trace = after.flatMap { ChatToolTraces.decode(it.toolTrace) }
        val updates = trace.filter { it.name == "update_todo" && it.ok == true }
        assertEquals(8, updates.size)
        ids.forEachIndexed { i, id ->
            val e = updates[i]
            assertEquals("#$id · 日期 ${dates[i]}", e.summary)
            assertTrue(e.input.contains("\"id\": $id"))
            assertTrue(e.input.contains("\"date\": \"${dates[i]}\""))
            assertTrue(e.output.contains("#$id"))
            assertTrue(e.output.contains("已更新"))
            assertTrue(e.output.contains(dates[i]))
            assertTrue(e.hasDetail)
        }
    }

    // ———————— 0.4.14：真机「句号后 [TOOL]」内联调用漏解析 + 旧消息协议清理 + 写入幂等 ————————

    @Test
    fun inlineAskQuestionAfterPunctuationOpensCardInsteadOfLeakingJson() = runBlocking {
        val reply = "先别急着改，我需要你点一下具体是哪里不合理。 [TOOL]\n" +
            "{\"name\":\"ask_user_question\",\"args\":{\"questions\":[{\"question\":\"先处理哪一项？\",\"header\":\"时间问题\",\"multiple\":true,\"options\":[{\"label\":\"单条时长不对\",\"description\":\"分钟数太多或太少\"},{\"label\":\"今晚总量太重\",\"description\":\"加起来太多\"}]}]}}"
        val ai = QueueAiClient(listOf(reply))
        val vm = makeVm(ai)
        vm.send("改一下安排")
        awaitIdle(vm)

        val ask = vm.ask.value
        assertNotNull(ask)
        assertEquals("先处理哪一项？", ask!!.questions.single().question)
        assertTrue(ask.questions.single().multiple)
        assertEquals(2, ask.questions.single().options.size)
        val stored = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertTrue(stored.none { it.content.contains("[TOOL]") || it.content.contains("ask_user_question") })
        assertEquals("先别急着改，我需要你点一下具体是哪里不合理。", stored.first { it.role == ChatRoles.ASSISTANT }.content)
        assertEquals(1, ai.requestCount)
    }

    @Test
    fun inlineMixedToolBatchExecutesAndRepeatedWritesAreSkipped() = runBlocking {
        val duplicate = todoRepository.addFromChat("回归课本 · 重复", 25, null, null, now)
        val first = todoRepository.addFromChat("回归课本 · 一", 25, null, null, now)
        val second = todoRepository.addFromChat("回归课本 · 二", 25, null, null, now)
        val firstReply = "继续执行剩余三项：删重复的 #$duplicate、给 #$first 补今晚日期、给 #$second 补 12-29 日期。" +
            "[TOOL]{\"name\":\"delete_todo\",\"args\":{\"id\":$duplicate}}\n" +
            "[TOOL]{\"name\":\"update_todo\",\"args\":{\"id\":$first,\"date\":\"2026-12-28\"}}\n" +
            "[TOOL]{\"name\":\"update_todo\",\"args\":{\"id\":$second,\"date\":\"2026-12-29\"}}\n" +
            "查一下是否删干净。 [TOOL]{\"name\":\"list_todos\",\"args\":{\"keyword\":\"回归课本\",\"status\":\"all\"}}"
        val secondReply = "复核一下，防止遗漏。 [TOOL]{\"name\":\"delete_todo\",\"args\":{\"id\":$duplicate}}\n" +
            "[TOOL]{\"name\":\"update_todo\",\"args\":{\"id\":$first,\"date\":\"2026-12-28\"}}\n" +
            "[TOOL]{\"name\":\"list_todos\",\"args\":{\"keyword\":\"回归课本\",\"status\":\"all\"}}"
        val ai = QueueAiClient(listOf(firstReply, secondReply, "核对完成：已删除重复项，两条日期也已更新。"))
        val vm = makeVm(ai)
        vm.send("执行整理")
        awaitIdle(vm)

        val plan = vm.toolPlan.value
        assertNotNull(plan)
        assertEquals(listOf("delete_todo", "update_todo", "update_todo"), plan!!.calls.map { it.name })
        assertEquals(1, ai.requestCount)
        val firstStored = chatRepository.observeMessages(ChatScope.USER, 0L, 30).first()
        assertTrue(firstStored.none { it.content.contains("[TOOL]") || it.content.contains("\"name\":\"delete_todo\"") })
        assertTrue(firstStored.any { it.content.startsWith("继续执行剩余三项") && it.content.endsWith("查一下是否删干净。") })

        vm.confirmToolPlan()
        awaitIdle(vm)

        // 第二轮模型复读已成功的删除/更新：系统不再弹第二张确认卡，只执行新的只读查询并给模型幂等回执。
        assertEquals(3, ai.requestCount)
        assertNull(vm.toolPlan.value)
        assertTrue(vm.notice.value.orEmpty().contains("已跳过本轮重复的写入调用"))
        val fedBack = (ai.lastRequest!!.messages.last().content as ChatContent.Text).text
        assertTrue(fedBack.contains("系统已跳过重复调用"))
        assertTrue(fedBack.contains("回归课本 · 一"))
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        assertNull(todoRepository.get(duplicate))
        assertEquals("2026-12-28", fmt.format(todoRepository.get(first)!!.startTime!!))
        assertEquals("2026-12-29", fmt.format(todoRepository.get(second)!!.startTime!!))
        val allStored = chatRepository.observeMessages(ChatScope.USER, 0L, 50).first()
        assertTrue(allStored.none { it.content.contains("[TOOL]") || it.content.contains("\"name\":\"update_todo\"") })
    }

    @Test
    fun legacyLeakedToolJsonIsNotFedBackIntoNewModelRequests() = runBlocking {
        chatRepository.append(ChatScope.USER, 0L, ChatRoles.USER, "你继续改", now)
        chatRepository.append(
            ChatScope.USER, 0L, ChatRoles.ASSISTANT,
            "按方案执行：删重复项、补日期、改闹钟。[TOOL]{\"name\":\"delete_todo\",\"args\":{\"id\":93}}",
            now
        )
        val ai = QueueAiClient(listOf("好的，我重新核对。"))
        val vm = makeVm(ai)
        vm.send("继续")
        awaitIdle(vm)

        val sent = ai.lastRequest!!.messages.drop(1).mapNotNull { (it.content as? ChatContent.Text)?.text }
        assertTrue(sent.none { it.contains("[TOOL]") || it.contains("\"name\":\"delete_todo\"") })
        assertTrue(sent.any { it == "按方案执行：删重复项、补日期、改闹钟。" })
        assertTrue(sent.contains("继续"))
    }

    // ———————— 0.3.0：AI 讲题技能 / teach_problem 工具 → 打开讲题页 ————————

    @Test
    fun aiLectureSkillKeepsSameChatHistoryInsteadOfOpeningIsolatedContext() = runBlocking {
        val ai = QueueAiClient(listOf("不应被调用"))
        val vm = makeVm(ai)
        val question = "已知函数 f(x)=x^2-4x+3，求它在区间 [0,3] 上的最小值。"
        vm.send("/AI 讲题 $question")
        withTimeout(10_000L) { while (vm.lectureRequest.value == null) delay(5) }
        val req = vm.lectureRequest.value
        assertNotNull(req)
        assertEquals(question, req!!.question)
        assertEquals(0, ai.requestCount)
        assertTrue(vm.uiState.value is ChatUiState.Idle)
        // 0.4.4：讲题是同一 AI 对话的另一个视图，用户这句和过渡回复都要留在原对话历史里
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertEquals(2, rows.size)
        assertEquals(ChatRoles.USER, rows[0].role)
        assertTrue(rows[0].content.contains("/AI 讲题"))
        assertTrue(rows[1].content.contains("沿用本对话"))
        vm.consumeLectureRequest()
        assertNull(vm.lectureRequest.value)

        // 只选技能不带题目 → 打开输入/拍题页
        vm.send("/AI 讲题")
        withTimeout(10_000L) { while (vm.lectureRequest.value == null) delay(5) }
        val empty = vm.lectureRequest.value
        assertNotNull(empty)
        assertEquals("", empty!!.question)
        vm.consumeLectureRequest()
    }
    fun teachProblemToolOpensLectureRequestAndFoldsTrace() = runBlocking {
        val question = "已知函数 f(x)=x^2-4x+3，求它在区间 [0,3] 上的最值。"
        val reply = "这道题我带你一步一步讲。\n" +
            "[TOOL]{\"name\":\"teach_problem\",\"args\":{\"question\":\"$question\",\"subject\":\"高中数学\"}}"
        val ai = QueueAiClient(listOf(reply))
        val vm = makeVm(ai)
        vm.send("帮我讲讲这道题")
        awaitIdle(vm)

        assertEquals(1, ai.requestCount)
        val req = vm.lectureRequest.value
        assertNotNull(req)
        assertEquals(question, req!!.question)
        assertEquals("高中数学", req.subject)
        assertNull(vm.toolPlan.value)
        assertNull(vm.ask.value)
        assertEquals(ChatUiState.Idle, vm.uiState.value)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertTrue(rows.none { it.content.contains("[TOOL]") || it.content.contains("teach_problem") })
        assertEquals("这道题我带你一步一步讲。", rows.first { it.role == ChatRoles.ASSISTANT }.content)
        val trace = rows.flatMap { ChatToolTraces.decode(it.toolTrace) }
        assertEquals(1, trace.size)
        val entry = trace.single()
        assertEquals(ChatTools.TEACH_PROBLEM, entry.name)
        assertEquals(true, entry.ok)
        assertTrue(entry.summary.contains("AI 讲题"))
        assertTrue(entry.input.contains(question))
        assertTrue(entry.output.contains("已打开 AI 讲题页"))
        // 消费后返回聊天页不会再次自动打开讲题页
        vm.consumeLectureRequest()
        assertNull(vm.lectureRequest.value)
    }

    @Test
    fun naturalPodcastRequestKeepsHistoryAndOpensPodcastRequest() = runBlocking {
        val ai = QueueAiClient(listOf("不应被调用"))
        val vm = makeVm(ai)
        vm.send("生成播客，聊聊导数")
        withTimeout(10_000L) { while (vm.podcastRequest.value == null) delay(5) }
        val req = vm.podcastRequest.value
        assertNotNull(req)
        assertTrue(req!!.topic.contains("导数"))
        assertEquals(0, ai.requestCount)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertEquals(2, rows.size)
        assertEquals(ChatRoles.USER, rows[0].role)
        assertTrue(rows[1].content.contains("学习播客"))
        vm.consumePodcastRequest()
        assertNull(vm.podcastRequest.value)
    }

    @Test
    fun generatePodcastToolOpensPodcastRequestAndFoldsTrace() = runBlocking {
        val reply = "我把刚才的内容做成了一期双人播客。\n" +
            "[TOOL]{\"name\":\"generate_podcast\",\"args\":{\"topic\":\"导数易错点\"}}"
        val ai = QueueAiClient(listOf(reply))
        val vm = makeVm(ai)
        vm.send("帮我整理今天学的主要内容")
        awaitIdle(vm)
        assertEquals(1, ai.requestCount)
        val req = vm.podcastRequest.value
        assertNotNull(req)
        assertEquals("导数易错点", req!!.topic)
        assertNull(vm.toolPlan.value)
        assertEquals(ChatUiState.Idle, vm.uiState.value)
        val rows = chatRepository.observeMessages(ChatScope.USER, 0L, 20).first()
        assertTrue(rows.none { it.content.contains("[TOOL]") || it.content.contains("generate_podcast") })
        val trace = rows.flatMap { ChatToolTraces.decode(it.toolTrace) }
        assertEquals(1, trace.size)
        assertEquals(ChatTools.GENERATE_PODCAST, trace.single().name)
        assertTrue(trace.single().summary.contains("播客"))
        vm.consumePodcastRequest()
        assertNull(vm.podcastRequest.value)
    }

    @Test
    fun readDocumentChunksLongSourceAndBlocksCrossScopeAccess() = runBlocking {
        val todoA = todoRepository.add("导数复习", "数学", "", 2, 60, null, false, 0.0, now)
        val todoB = todoRepository.add("另一条待办", "数学", "", 2, 30, null, false, 0.0, now)
        val longText = "A".repeat(9_000) + "THE_END"
        val docId = workspaceRepository.addSource(
            todoId = todoA, goalId = null, subject = "数学", kind = "upload",
            title = "长文.md", content = longText, tags = "格式:Markdown,转换:Markdown", now = now
        )
        val exec = ChatToolExecutor(
            todoRepository = todoRepository,
            workspaceRepository = workspaceRepository,
            now = { now }
        )
        val first = exec.execute(
            ChatToolCall(ChatTools.READ_DOCUMENT, buildJsonObject {
                put("docId", docId)
                put("maxChars", 8_000)
            }),
            ChatScope.TODO, todoA, "数学"
        )
        assertTrue(first.ok)
        assertTrue(first.message.contains("本次读取字符 [0,8000)"))
        assertTrue(first.message.contains("\"offset\":8000"))
        val second = exec.execute(
            ChatToolCall(ChatTools.READ_DOCUMENT, buildJsonObject {
                put("docId", docId)
                put("offset", 8_000)
                put("maxChars", 8_000)
            }),
            ChatScope.TODO, todoA, "数学"
        )
        assertTrue(second.ok)
        assertTrue(second.message.contains("THE_END"))
        assertTrue(second.message.contains("已读到文档末尾"))

        val crossScope = exec.execute(
            ChatToolCall(ChatTools.READ_DOCUMENT, buildJsonObject { put("docId", docId) }),
            ChatScope.TODO, todoB, "数学"
        )
        assertFalse(crossScope.ok)
        assertTrue(crossScope.message.contains("看不到这份资料"))
    }
}
