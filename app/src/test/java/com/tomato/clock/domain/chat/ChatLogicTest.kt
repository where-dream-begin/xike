package com.tomato.clock.domain.chat

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.ai.FakeAiClient
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.BudgetEntryEntity
import com.tomato.clock.data.db.BudgetPlanEntity
import com.tomato.clock.data.db.ChatMessageEntity
import com.tomato.clock.data.db.ChatSummaryEntity
import com.tomato.clock.data.db.GoalEntity
import com.tomato.clock.data.db.SleepLogEntity
import com.tomato.clock.data.db.StudyReportEntity
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.db.UserStateEntity
import com.tomato.clock.data.repository.BudgetRepository
import com.tomato.clock.data.repository.BudgetRepositoryImpl
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatRepositoryImpl
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.GoalRepository
import com.tomato.clock.data.repository.GoalRepositoryImpl
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.PomodoroRepositoryImpl
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.data.repository.SleepRepositoryImpl
import com.tomato.clock.data.repository.StudyReportRepository
import com.tomato.clock.data.repository.StudyReportRepositoryImpl
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.TodoRepositoryImpl
import com.tomato.clock.data.repository.UserStateRepository
import com.tomato.clock.data.repository.UserStateRepositoryImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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
import java.util.Calendar

/** 021 T7 ChatLogicTest：Compressor≥4、Mention≥3、Assembler≥3、回退≥3 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChatLogicTest {

    private lateinit var db: AppDatabase
    private lateinit var chatRepository: ChatRepository
    private lateinit var todoRepository: TodoRepository
    private lateinit var goalRepository: GoalRepository
    private lateinit var reportRepository: StudyReportRepository
    private lateinit var pomodoroRepository: PomodoroRepository
    private lateinit var sleepRepository: SleepRepository
    private lateinit var budgetRepository: BudgetRepository
    private lateinit var userStateRepository: UserStateRepository
    private lateinit var assembler: ContextAssembler
    private val now = System.currentTimeMillis()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).allowMainThreadQueries().build()
        chatRepository = ChatRepositoryImpl(db.chatDao(), db.chatSummaryDao())
        todoRepository = TodoRepositoryImpl(db.todoDao())
        goalRepository = GoalRepositoryImpl(db)
        reportRepository = StudyReportRepositoryImpl(db.studyReportDao())
        pomodoroRepository = PomodoroRepositoryImpl(db.pomodoroDao())
        sleepRepository = SleepRepositoryImpl(db.sleepDao())
        budgetRepository = BudgetRepositoryImpl(db.budgetDao())
        userStateRepository = UserStateRepositoryImpl(db.userStateDao())
        assembler = ContextAssembler(
            todoRepository, goalRepository, chatRepository, reportRepository,
            pomodoroRepository, sleepRepository, budgetRepository, userStateRepository
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun msg(i: Int, role: Int = ChatRoles.USER, content: String = "消息$i") =
        ChatMessageEntity(
            id = i.toLong(), scopeType = ChatScope.TODO, scopeId = 1L,
            role = role, content = content, compressed = false, createdAt = i.toLong()
        )

    // ———————— Compressor（≥4） ————————

    @Test
    fun needCompressBoundary() {
        assertFalse(ChatCompressor.needCompress(30))
        assertTrue(ChatCompressor.needCompress(31))
    }

    @Test
    fun compressWithAiParsesState() = runTest {
        val fake = FakeAiClient().apply {
            nextJsonObject = AiResult.Success(
                Json.parseToJsonElement(
                    "{\"summary\":\"学了指针\",\"progress\":70,\"weak_points\":[\"指针运算\"],\"next_step\":\"做题\"}"
                ).jsonObject
            )
        }
        val r = ChatCompressor.compress(listOf(msg(1), msg(2)), fake, 10)
        assertTrue(r is AiResult.Success)
        val st = ChatCompressState.parseOrNull((r as AiResult.Success).data)!!
        assertEquals("学了指针", st.summary)
        assertEquals(70, st.progress)
        assertEquals(listOf("指针运算"), st.weakPoints)
        assertEquals("做题", st.nextStep)
    }

    @Test
    fun compressAiInvalidFallsBackToLocal() = runTest {
        val fake = FakeAiClient().apply { nextJsonObject = AiResult.Success(Json.parseToJsonElement("{}").jsonObject) }
        val r = ChatCompressor.compress(listOf(msg(1), msg(2, content = "最后一句")), fake, 42)
        assertTrue(r is AiResult.Success)
        val st = ChatCompressState.parseOrNull((r as AiResult.Success).data)!!
        assertEquals(42, st.progress)
        assertTrue(st.summary.contains("最后一句"))
    }

    @Test
    fun compressAiFailureFallsBackToLocal() = runTest {
        val fake = FakeAiClient().apply { nextJsonObject = AiResult.Failure.Network(RuntimeException("x")) }
        val r = ChatCompressor.compress(listOf(msg(1)), fake, 33)
        assertTrue(r is AiResult.Success)
        val st = ChatCompressState.parseOrNull((r as AiResult.Success).data)!!
        assertEquals(33, st.progress)
        assertTrue(st.summary.isNotBlank())
    }

    @Test
    fun compressorDropsLegacyLeakedToolJsonFromAssistantMessages() = runTest {
        val raw = "已删除重复项。[TOOL]{\"name\":\"delete_todo\",\"args\":{\"id\":93}}"
        val messages = listOf(msg(1, ChatRoles.ASSISTANT, raw))
        val fake = FakeAiClient().apply {
            nextJsonObject = AiResult.Success(Json.parseToJsonElement("{}").jsonObject)
        }
        val r = ChatCompressor.compress(messages, fake, 10)
        assertTrue(r is AiResult.Success)
        val transcript = fake.lastRequest!!.messages.last().content
        val text = (transcript as com.tomato.clock.ai.ChatContent.Text).text
        assertFalse(text.contains("[TOOL]"))
        assertFalse(text.contains("delete_todo"))
        assertTrue(text.contains("已删除重复项。"))
        val fallback = ChatCompressState.parseOrNull((r as AiResult.Success).data)!!
        assertFalse(fallback.summary.contains("[TOOL]"))
        assertFalse(fallback.summary.contains("delete_todo"))
        assertEquals(raw, messages.single().content) // 压缩纯函数不修改库内原文
    }

    @Test
    fun compressWithoutAiUsesLocalFallback() = runTest {
        val r = ChatCompressor.compress(listOf(msg(1)), null, 150)
        assertTrue(r is AiResult.Success)
        val st = ChatCompressState.parseOrNull((r as AiResult.Success).data)!!
        assertEquals(100, st.progress)   // clamp 0..100
    }

    @Test
    fun compressIfNeeded_keepsRecentTenAndSummary() = runTest {
        for (i in 1..35) chatRepository.append(ChatScope.TODO, 1L, ChatRoles.USER, "m$i", now + i)
        val compressed = ChatCompressor.compressIfNeeded(chatRepository, ChatScope.TODO, 1L, null, 30, now + 100)
        assertTrue(compressed)
        assertEquals(10, chatRepository.uncompressedCount(ChatScope.TODO, 1L))
        assertNotNull(chatRepository.getSummary(chatRepository.scopeKey(ChatScope.TODO, 1L)))
        assertFalse(ChatCompressor.compressIfNeeded(chatRepository, ChatScope.TODO, 1L, null, 30, now + 200))
    }

    // ———————— MentionParser（≥3） ————————

    @Test
    fun mentionParseSingle() {
        val (mentions, rest) = MentionParser.parse("@[背单词](5) 今天学什么")
        assertEquals(listOf(5L to "背单词"), mentions)
        assertEquals("今天学什么", rest)
    }

    @Test
    fun mentionParseMultipleDedup() {
        val (mentions, rest) = MentionParser.parse("@[A](1) @[B](2) @[A](1) hi")
        assertEquals(listOf(1L to "A", 2L to "B"), mentions)
        assertEquals("hi", rest)
    }

    @Test
    fun mentionParseNoMentionReturnsOriginal() {
        val (mentions, rest) = MentionParser.parse("普通的一句话")
        assertTrue(mentions.isEmpty())
        assertEquals("普通的一句话", rest)
    }

    @Test
    fun mentionRenderRoundTrip() {
        val rendered = MentionParser.render("C语言指针", 42L)
        assertEquals("@[C语言指针](42)", rendered)
        val (m, rest) = MentionParser.parse(rendered + " 怎么样")
        assertEquals(listOf(42L to "C语言指针"), m)
        assertEquals("怎么样", rest)
    }

    // ———————— ContextAssembler（≥3） ————————

    private suspend fun seedMixedData(): Pair<Long, Long> {
        val dayStart = startOfDay(now)
        val goalId = goalRepository.add("两周过级", "每天 3 小时", dayStart + 14 * 86_400_000L, 1, now)
        val todoId = todoRepository.addFromChat("C语言指针", 50, null, goalId, now)
        // 预算 / 作息（不应进入待办级 facts）
        budgetRepository.addEntry(10800, true, "餐饮", "", now)
        budgetRepository.setMonthlyLimit(monthKey(now), 200000, now)
        val sleepAt = dayStart - 7 * 3_600_000L
        db.sleepDao().insert(SleepLogEntity(sleepAt = sleepAt, wakeAt = sleepAt + 8 * 3_600_000L, quality = 4))
        // 专注 25 分钟（今日）
        val sid = pomodoroRepository.start(todoId = null, plannedMinutes = 25, startedAt = dayStart + 10 * 3_600_000L)
        pomodoroRepository.finish(sid, dayStart + 10 * 3_600_000L + 25 * 60_000L, completed = true)
        // 报告 + 用户画像
        reportRepository.upsertByDate(
            StudyReportEntity(date = dateKey(now), subjectSummaries = "[]", overallSummary = "", score = 86, classification = "稳定推进", aiGenerated = false, generatedAt = now)
        )
        db.userStateDao().upsert(
            UserStateEntity(id = 1, stateJson = "{\"ability\":{\"tooHard\":[\"编程大题\"]},\"performance\":{\"weakPoints\":[\"指针运算\"]},\"constraints\":{\"deviceLimits\":[\"termux失败\"]}}", updatedAt = now)
        )
        return goalId to todoId
    }

    @Test
    fun todoScopeFactsContainsTodoGoalAndAbility_butNoBudgetSleep() = runTest {
        val (goalId, todoId) = seedMixedData()
        val facts = assembler.todoScopeFacts(todoId)
        assertTrue(facts.contains("C语言指针"))
        assertTrue(facts.contains("两周过级"))
        assertTrue(facts.contains("指针运算"))
        assertFalse(facts.contains("预算"))
        assertFalse(facts.contains("睡眠"))
        assertFalse(facts.contains("作息"))
        assertFalse(facts.contains("¥"))
        assertTrue(goalId > 0)
    }

    @Test
    fun butlerFactsIncludesFocusBudgetSleepReports() = runTest {
        seedMixedData()
        val facts = assembler.butlerFacts(now)
        assertTrue(facts.contains("稳定推进"))
        assertTrue(facts.contains("25 分钟"))
        assertTrue(facts.contains("108.00"))
        assertTrue(facts.contains("8.0 小时"))
        assertTrue(facts.contains("今日计划内待办"))
    }

    @Test
    fun mentionFactsReturnsTodoScopeFacts() = runTest {
        val (_, todoId) = seedMixedData()
        val facts = assembler.mentionFacts(listOf(todoId), now)
        assertTrue(facts.contains("C语言指针"))
        assertFalse(facts.contains("预算"))
    }

    @Test
    fun systemPromptContainsRoleAndFacts() {
        val p = assembler.systemPrompt("总管家对话", "今日专注 25 分钟")
        assertTrue(p.contains("总管家对话"))
        assertTrue(p.contains("今日专注 25 分钟"))
    }

    // ———————— 标记解析 + 回退（≥3） ————————

    @Test
    fun parseMarkersExtractsTodoSuggestion() {
        val (clean, todo, prog) = parseMarkers("建议拆成两步。\n[TODO]{\"title\":\"复习指针\",\"minutes\":20,\"date\":\"2026-12-27\"}")
        assertNull(prog)
        assertNotNull(todo)
        assertEquals("复习指针", todo!!.title)
        assertEquals(20, todo.minutes)
        assertEquals("2026-12-27", todo.date)
        assertEquals("建议拆成两步。", clean)
    }

    @Test
    fun parseMarkersExtractsProgress() {
        val (clean, todo, prog) = parseMarkers("你已完成大半。\n[PROGRESS]{\"progress\":60,\"note\":\"掌握不错\"}")
        assertNull(todo)
        assertEquals(60, prog!!.progress)
        assertEquals("掌握不错", prog.note)
        assertEquals("你已完成大半。", clean)
    }

    @Test
    fun parseMarkersWithoutMarkerKeepsText() {
        val (clean, todo, prog) = parseMarkers("普通回复")
        assertEquals("普通回复", clean)
        assertNull(todo)
        assertNull(prog)
    }

    // ———————— ChatViewModel 回退（≥3） ————————

    private fun makeVm(
        scopeType: Int = ChatScope.TODO,
        scopeId: Long = 1L,
        ai: FakeAiClient = FakeAiClient()
    ) = ChatViewModel(
        scopeType = scopeType, scopeId = scopeId, chatRepository = chatRepository,
        contextAssembler = assembler, aiClient = ai, todoRepository = todoRepository,
        pomodoroRepository = pomodoroRepository, now = { now }
    )

    @Test
    fun send_offline_appendsFallbackWithoutAi() = runBlocking {
        val ai = FakeAiClient().apply { configured = false }
        val vm = makeVm(ai = ai)
        vm.send("你好")
        val msgs = withTimeout(5000) { vm.messages.first { it.size >= 2 } }
        assertEquals(2, msgs.size)
        assertTrue(msgs.last().content.contains("AI 暂不可用"))
        assertTrue(vm.uiState.value is ChatUiState.Error)
        assertEquals(0, ai.requestCount)
    }

    @Test
    fun send_aiFailure_appendsFallbackMessage() = runBlocking {
        val ai = FakeAiClient().apply { nextResult = AiResult.Failure.Network(RuntimeException("x")) }
        val vm = makeVm(ai = ai)
        vm.send("你好")
        val msgs = withTimeout(5000) { vm.messages.first { it.size >= 2 } }
        assertTrue(msgs.last().content.contains("本地模式"))
        val st = vm.uiState.value
        assertTrue(st is ChatUiState.Error && st.retryable)
    }

    @Test
    fun send_localAddCommand_createsTodoWithoutAi() = runBlocking {
        val ai = FakeAiClient()
        val vm = makeVm(ai = ai)
        vm.send("加待办:背单词 20 个")
        withTimeout(5000) { vm.messages.first { it.size >= 2 } }
        assertEquals(0, ai.requestCount)   // 不经 AI
        val titles = todoRepository.getByStatus(0).map { it.title }
        assertTrue(titles.contains("背单词 20 个"))
    }

    @Test
    fun send_aiSuccess_setsSuggestionAndStripsMarker() = runBlocking {
        val ai = FakeAiClient().apply {
            nextResult = AiResult.Success(
                ChatResponse("先打好基础。\n[TODO]{\"title\":\"新任务\",\"minutes\":30}", 10, 10)
            )
        }
        val vm = makeVm(ai = ai)
        vm.send("怎么办")
        withTimeout(5000) { vm.messages.first { it.size >= 2 } }
        assertEquals("新任务", vm.suggestion.value?.title)
        assertEquals(30, vm.suggestion.value?.minutes)
        assertEquals("先打好基础。", vm.messages.value.last().content)
    }

    @Test
    fun confirmProgressNull_usesLocalEstimate() = runBlocking {
        val dayStart = startOfDay(now)
        val tid = todoRepository.add("估算待办", "", "", 2, 25, null, false, 0.0, now)
        val sid = pomodoroRepository.start(todoId = tid, plannedMinutes = 25, startedAt = dayStart + 11 * 3_600_000L)
        pomodoroRepository.finish(sid, dayStart + 11 * 3_600_000L + 10 * 60_000L, completed = true)
        val vm = makeVm(scopeId = tid)
        vm.confirmProgress(tid, null)
        var got = todoRepository.get(tid)?.progressPercent ?: -1
        withTimeout(5000) { while (got != 40) { Thread.sleep(20); got = todoRepository.get(tid)?.progressPercent ?: -1 } }
        assertEquals(40, got)   // 10 分钟 / 25 分钟 × 100
    }

    @Test
    fun confirmSuggestedTodo_inGoalScope_backfillsGoalId() = runBlocking {
        val goalId = goalRepository.add("目标", "", null, 2, now)
        val vm = makeVm(scopeType = ChatScope.GOAL, scopeId = goalId)
        vm.confirmSuggestedTodo(TodoSuggestion(title = "新子任务", minutes = 25, date = ""))
        withTimeout(5000) { while (todoRepository.getByGoal(goalId).isEmpty()) Thread.sleep(20) }
        assertEquals("新子任务", todoRepository.getByGoal(goalId).first().title)
        assertEquals(goalId, todoRepository.getByGoal(goalId).first().goalId)
    }

    @Test
    fun confirmProgressWithAiValue_clamps() = runBlocking {
        val tid = todoRepository.add("待办", "", "", 2, 25, null, false, 0.0, now)
        val vm = makeVm(scopeId = tid)
        vm.confirmProgress(tid, 150)
        var got = todoRepository.get(tid)?.progressPercent ?: -1
        withTimeout(5000) { while (got != 100) { Thread.sleep(20); got = todoRepository.get(tid)?.progressPercent ?: -1 } }
        assertEquals(100, got)
    }

    private fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun dateKey(millis: Long): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
        return fmt.format(java.util.Date(millis))
    }

    private fun monthKey(millis: Long): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.CHINA)
        return fmt.format(java.util.Date(millis))
    }
}