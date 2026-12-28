package com.tomato.clock.domain.chat

import com.tomato.clock.ai.web.SearchHit
import com.tomato.clock.ai.web.SearchOutcome
import com.tomato.clock.ai.web.WebSearchClient
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 0.2.6 单轮多工具：协议解析 + 工具执行器 */
class ChatToolsTest {

    @Test
    fun parse_extractsMultipleCallsAndStripsToolLines() {
        val reply = """
            我帮你加三条待办。
            [TOOL]{"name":"add_todo","args":{"title":"背单词","minutes":20}}
            [TOOL]{"name":"add_todo","args":{"title":"听力精听","minutes":30}}
            [TOOL]{"name":"update_todo","args":{"title":"数学卷子","minutes":60}}
            做完再告诉我。
        """.trimIndent()
        val (text, calls) = ChatTools.parse(reply)
        assertEquals(3, calls.size)
        assertEquals(listOf(ChatTools.ADD_TODO, ChatTools.ADD_TODO, ChatTools.UPDATE_TODO), calls.map { it.name })
        assertEquals("背单词", calls[0].str("title"))
        assertEquals(20, calls[0].int("minutes"))
        assertFalse(text.contains("[TOOL]"))
        assertTrue(text.contains("我帮你加三条待办"))
    }

    @Test
    fun parse_skipsMalformedAndCapsCount() {
        val lines = (1..12).joinToString("\n") { """[TOOL]{"name":"add_todo","args":{"title":"t$it"}}""" }
        val reply = "x\n[TOOL]{not json}\n" + lines
        val (_, calls) = ChatTools.parse(reply)
        assertEquals(ChatTools.MAX_CALLS_PER_REPLY, calls.size)
        assertEquals("t1", calls[0].str("title"))
        // 没有 name 的调用被忽略
        assertTrue(ChatTools.parse("""[TOOL]{"args":{"title":"a"}}""").second.isEmpty())
    }

    @Test
    fun describe_coversAllTools() {
        fun call(name: String, args: String) = ChatTools.parse("""[TOOL]{"name":"$name","args":$args}""").second[0]
        assertTrue(ChatTools.describe(call("add_todo", """{"title":"背书","minutes":30}""")).contains("预计 30 分钟"))
        assertTrue(ChatTools.describe(call("update_todo", """{"id":3,"progress":50}""")).contains("进度 50%"))
        assertTrue(ChatTools.describe(call("complete_todo", """{"title":"卷子"}""")).contains("完成待办"))
        assertTrue(ChatTools.describe(call("delete_todo", """{"id":9}""")).contains("#9"))
        assertTrue(ChatTools.describe(call("set_goal_progress", """{"percent":80}""")).contains("80%"))
    }

    @Test
    fun onlyListTodosIsReadOnly() {
        assertTrue(ChatTools.isReadOnly(ChatTools.LIST_TODOS))
        assertFalse(ChatTools.isReadOnly(ChatTools.ADD_TODO))
        assertFalse(ChatTools.isReadOnly(ChatTools.DELETE_TODO))
    }

    // ———————— 0.2.8 原生 XML tool_call 兼容（MiMo 实测会这样输出） ————————

    @Test
    fun parse_nativeXmlToolCallIsStrippedAndRecognized() {
        val reply = """
            我先确认几个关键点，再动手重构目标和待办。
            <tool_call><function=ask_user_question><parameter=questions>[{"question":"现有的 6 条通用待办要怎么处理？","header":"旧待办","options":[{"label":"替换为知识点专项","description":"删掉通用待办，换成按章节专项"},{"label":"保留并叠加","description":"通用待办留着做茧线"}]}]</parameter></function></tool_call>
        """.trimIndent()
        val (text, calls) = ChatTools.parse(reply)
        assertEquals(1, calls.size)
        assertEquals(ChatTools.ASK_USER, calls[0].name)
        // 协议原文绝不能留在正文里
        assertFalse(text.contains("<tool_call>"))
        assertFalse(text.contains("<function="))
        assertFalse(text.contains("<parameter="))
        assertTrue(text.contains("我先确认几个关键点"))
        // 转成可读问题
        val questions = ChatTools.questionsToText(calls[0])
        assertTrue(questions.contains("1. 现有的 6 条通用待办要怎么处理？"))
        assertTrue(questions.contains("A. 替换为知识点专项"))
        assertTrue(questions.contains("——"))
    }

    @Test
    fun parse_stripsUnclosedToolXmlAndKeepsBody() {
        val reply = "好的，我看看。\n<tool_call><function=list_todos><parameter=status>active\n就这样。"
        val (text, calls) = ChatTools.parse(reply)
        assertFalse(text.contains("<tool_call>"))
        assertFalse(text.contains("<function="))
        assertTrue(text.contains("好的，我看看。"))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun parse_acceptsBareJsonToolCall() {
        val (text, calls) = ChatTools.parse(
            "先加一条。\n{\"name\":\"add_todo\",\"arguments\":{\"title\":\"背单词\"},\"id\":\"call_1\"}"
        )
        assertEquals(1, calls.size)
        assertEquals("背单词", calls[0].str("title"))
        assertEquals("先加一条。", text)
    }

    @Test
    fun unknownToolIsNotExecutable() {
        assertTrue(ChatTools.isKnownTool(ChatTools.ADD_TODO))
        assertTrue(ChatTools.isKnownTool(ChatTools.LIST_TODOS))
        assertTrue(ChatTools.isKnownTool(ChatTools.WEB_SEARCH))
        assertTrue(ChatTools.isKnownTool(ChatTools.ASK_USER))
        assertFalse(ChatTools.isKnownTool("run_shell"))
    }

    @Test
    fun webSearchIsReadOnlyTool() {
        assertTrue(ChatTools.isReadOnly(ChatTools.WEB_SEARCH))
        val call = ChatTools.parse("""[TOOL]{"name":"web_search","args":{"query":"kotlin 协程"}}""").second[0]
        assertTrue(ChatTools.describe(call).contains("联网搜索「kotlin 协程」"))
        assertEquals("kotlin 协程", call.str("query"))
    }

    // ———————— 0.2.10 AI 主动提问 ————————

    @Test
    fun parseQuestions_readsOptionsAndFlags() {
        val call = ChatTools.parse(
            """[TOOL]{"name":"ask_user_question","args":{"questions":[
                {"question":"旧待办怎么处理？","header":"旧待办","options":[{"label":"替换","description":"删掉旧的"},{"label":"保留"}]},
                {"question":"每周练几天？","header":"节奏","multiple":true,"options":["3 天","5 天"]}
            ]}}""".replace("\n", "")
        ).second[0]

        val qs = ChatTools.parseQuestions(call)
        assertEquals(2, qs.size)
        assertEquals("旧待办怎么处理？", qs[0].question)
        assertEquals("旧待办", qs[0].header)
        assertFalse(qs[0].multiple)
        assertEquals(listOf("替换", "保留"), qs[0].options.map { it.label })
        assertEquals("删掉旧的", qs[0].options[0].description)
        assertTrue(qs[1].multiple)
        assertEquals(listOf("3 天", "5 天"), qs[1].options.map { it.label })
        // 空问题会被丢掉，超过 4 题只取前 4
        val empty = ChatTools.parse("""[TOOL]{"name":"ask_user_question","args":{"questions":[{"question":""}]}}""")
            .second[0]
        assertTrue(ChatTools.parseQuestions(empty).isEmpty())
    }

    @Test
    fun answerText_formatsAnswersForModel() {
        val questions = listOf(
            AskQuestion("旧待办怎么处理？", "旧待办", options = listOf(AskOption("替换"), AskOption("保留"))),
            AskQuestion("每周几天？", "节奏")
        )
        val text = ChatTools.answerText(questions, listOf("保留；其他：先放着", ""))
        assertTrue(text.startsWith("【用户回答】"))
        assertTrue(text.contains("1. 旧待办怎么处理？"))
        assertTrue(text.contains("→ 保留；其他：先放着"))
        // 未回答的题给默认说明，避免 AI 卡住
        assertTrue(text.contains("→ 不回答，按你的判断来"))
    }

    @Test
    fun askUserQuestion_isKnownButNotReadOnlyOrMutating() {
        assertTrue(ChatTools.isKnownTool(ChatTools.ASK_USER))
        assertFalse(ChatTools.isReadOnly(ChatTools.ASK_USER))
        assertFalse(ChatTools.MUTATING.contains(ChatTools.ASK_USER))
    }

    // ———————— 执行器 ————————

    private fun call(name: String, args: String) = ChatTools.parse("""[TOOL]{"name":"$name","args":$args}""").second[0]

    private fun seed(): FakeTodoRepository {
        val repo = FakeTodoRepository()
        repo.seed(
            listOf(
                TodoEntity(
                    id = 1, title = "数学卷子", subject = "", detail = "", priority = 2,
                    estimatedMinutes = 40, startTime = null, status = 0, aiGenerated = false,
                    sortWeight = 0.0, createdAt = 0, updatedAt = 0, completedAt = null
                ),
                TodoEntity(
                    id = 2, title = "背单词", subject = "", detail = "", priority = 2,
                    estimatedMinutes = 20, startTime = null, status = 0, aiGenerated = false,
                    sortWeight = 0.0, createdAt = 0, updatedAt = 0, completedAt = null
                )
            )
        )
        return repo
    }

    @Test
    fun executor_addsMultipleTodosAndUpdatesByTitle() = runBlocking {
        val repo = seed()
        val exec = ChatToolExecutor(repo, null) { 1_000L }
        val r1 = exec.execute(call("add_todo", """{"title":"听力精听","minutes":30}"""), ChatScope.USER, 0L)
        val r2 = exec.execute(call("add_todo", """{"title":"错题回顾","minutes":15}"""), ChatScope.USER, 0L)
        val r3 = exec.execute(call("update_todo", """{"title":"数学卷子","minutes":60,"progress":50}"""), ChatScope.USER, 0L)
        assertTrue(r1.ok)
        assertTrue(r2.ok)
        assertTrue(r3.ok)
        val all = repo.observeTodos().first()
        assertEquals(4, all.size)
        val math = all.first { it.id == 1L }
        assertEquals(60, math.estimatedMinutes)
        assertEquals(50, math.progressPercent)
    }

    @Test
    fun executor_completesDeletesAndLists() = runBlocking {
        val repo = seed()
        val exec = ChatToolExecutor(repo, null) { 1_000L }
        assertTrue(exec.execute(call("complete_todo", """{"id":2}"""), ChatScope.USER, 0L).ok)
        assertEquals(2, repo.get(2)!!.status)
        assertTrue(exec.execute(call("delete_todo", """{"title":"卷子"}"""), ChatScope.USER, 0L).ok)
        assertTrue(repo.get(1) == null)
        val listed = exec.execute(call("list_todos", """{"status":"all"}"""), ChatScope.USER, 0L)
        assertTrue(listed.ok)
        assertTrue(listed.message.contains("背单词"))
    }

    @Test
    fun executor_todoScopeOnlyTouchesCurrentTodo() = runBlocking {
        val repo = seed()
        val exec = ChatToolExecutor(repo, null) { 1_000L }
        // 待办级对话里即使给了别的 id，也只改当前待办
        val r = exec.execute(call("update_todo", """{"id":2,"progress":80}"""), ChatScope.TODO, 1L)
        assertTrue(r.ok)
        assertEquals(80, repo.get(1)!!.progressPercent)
        assertEquals(0, repo.get(2)!!.progressPercent)
    }

    @Test
    fun executor_goalScopeAssignsNewTodosToGoal() = runBlocking {
        val repo = FakeTodoRepository()
        val exec = ChatToolExecutor(repo, null) { 1_000L }
        assertTrue(exec.execute(call("add_todo", """{"title":"目标任务"}"""), ChatScope.GOAL, 7L).ok)
        assertEquals(7L, repo.observeTodos().first().first().goalId)
    }

    // ———————— 0.2.9 自建联网检索工具 ————————

    private class FakeWebSearch(private val outcome: SearchOutcome) : WebSearchClient {
        override suspend fun isConfigured(): Boolean = true
        override suspend fun search(query: String, maxResults: Int): SearchOutcome = outcome
    }

    @Test
    fun executor_webSearchFormatsHitsForModel() = runBlocking {
        val outcome = SearchOutcome.Ok(
            hits = listOf(
                SearchHit("Kotlin 协程官方文档", "https://kotlinlang.org/coroutines", "协程基础与取消"),
                SearchHit("协程最佳实践", "https://example.com/a", "结构化并发")
            ),
            provider = "tavily"
        )
        val exec = ChatToolExecutor(FakeTodoRepository(), null, FakeWebSearch(outcome)) { 0L }
        val r = exec.execute(call("web_search", """{"query":"kotlin 协程","max":3}"""), ChatScope.USER, 0L)
        assertTrue(r.ok)
        assertTrue(r.message.contains("tavily"))
        assertTrue(r.message.contains("Kotlin 协程官方文档"))
        assertTrue(r.message.contains("https://kotlinlang.org/coroutines"))
    }

    @Test
    fun executor_webSearchFailureIsReported() = runBlocking {
        val exec = ChatToolExecutor(
            FakeTodoRepository(), null, FakeWebSearch(SearchOutcome.Failed("未配置检索 Key"))
        ) { 0L }
        val r = exec.execute(call("web_search", """{"query":"x"}"""), ChatScope.USER, 0L)
        assertFalse(r.ok)
        assertTrue(r.message.contains("未配置检索 Key"))
    }

    // ———————— 0.2.15：模型工具调用变体容错（真机：XML tool_call 包原生 JSON） ————————

    @Test
    fun parse_nativeJsonInsideToolCallTagIsRecognized() {
        val reply = "先拉取完整清单，再逐条核对：\n<tool_call>{\"name\":\"list_todos\",\"arguments\":{\"status\":\"active\",\"limit\":5}}</tool_call>"
        val (text, calls) = ChatTools.parse(reply)
        assertEquals("先拉取完整清单，再逐条核对：", text)
        assertEquals(1, calls.size)
        assertEquals(ChatTools.LIST_TODOS, calls[0].name)
        assertEquals("active", calls[0].str("status"))
        assertEquals(5, calls[0].int("limit"))
        assertFalse(ChatTools.hasIncompleteToolCall(reply))
    }

    @Test
    fun parse_functionObjectInsideToolCallTagIsRecognized() {
        val reply = """<tool_call>{"type":"function","function":{"name":"list_todos","arguments":"{\"limit\":12}"}}</tool_call>"""
        val (text, calls) = ChatTools.parse(reply)
        assertEquals("", text)
        assertEquals(1, calls.size)
        assertEquals(ChatTools.LIST_TODOS, calls[0].name)
        assertEquals(12, calls[0].int("limit"))
        assertFalse(ChatTools.hasIncompleteToolCall(reply))
    }

    @Test
    fun parse_looseNameArgsToolLineAndBareName() {
        val (_, c1) = ChatTools.parse("[TOOL] list_todos {\"status\":\"active\"}")
        assertEquals(ChatTools.LIST_TODOS, c1[0].name)
        assertEquals("active", c1[0].str("status"))
        val (_, c2) = ChatTools.parse("[TOOL] get_time")
        assertEquals("get_time", c2[0].name)
        // 仍是 JSON / 缺失 name 的不合法行不能被当成调用
        assertTrue(ChatTools.parse("[TOOL]{not json}").second.isEmpty())
        assertTrue(ChatTools.parse("""[TOOL]{"args":{"title":"a"}}""").second.isEmpty())
    }

    @Test
    fun hasIncompleteToolCall_catchesMalformedVariants() {
        assertTrue(ChatTools.hasIncompleteToolCall("先看：\n[TOOL] list_todos {\"status\":"))
        assertTrue(ChatTools.hasIncompleteToolCall("前文\n<tool_call><function=list_todos><parameter=status>active"))
        assertTrue(ChatTools.hasIncompleteToolCall("前文\n<tool_call>{\"name\":\"list_todos\""))
        assertFalse(ChatTools.hasIncompleteToolCall("普通回复"))
    }

    // ———————— 0.2.18：真机「JSON 换行 + 紧邻 [TOOL]」泄漏修复 ————————

    @Test
    fun parse_multilineJsonAndAdjacentToolTagsLikeScreenshot() {
        val pairs = listOf(71 to "2026-12-28", 78 to "2026-12-28", 72 to "2026-12-29", 73 to "2026-12-30", 74 to "2026-12-31", 75 to "2027-01-01", 76 to "2027-01-02", 77 to "2027-01-02")
        val reply = buildString {
            append("好，开始批量写入日期，第一批 8 条：\n")
            pairs.forEachIndexed { i, (id, date) ->
                if (i == 0) append("[TOOL]") else append("[TOOL]\n")
                append("{\"name\":\"update_todo\",\"args\":\n{\"id\":$id,\"date\":\"$date\"}}")
            }
        }
        val (text, calls) = ChatTools.parse(reply)
        assertEquals("好，开始批量写入日期，第一批 8 条：", text)
        assertFalse(text.contains("[TOOL]"))
        assertEquals(8, calls.size)
        assertEquals(pairs.map { it.first.toLong() }, calls.map { it.int("id")?.toLong() })
        assertEquals(pairs.map { it.second }, calls.map { it.str("date") })
        assertTrue(calls.all { it.name == ChatTools.UPDATE_TODO })
        assertFalse(ChatTools.hasIncompleteToolCall(reply))
    }

    @Test
    fun parse_multilineSingleBlockAndFencedJsonAreExtracted() {
        val reply = "开始：\n[TOOL]{\"name\":\"list_todos\",\"args\":\n{\"status\":\"active\"}}\n完成"
        val (text, calls) = ChatTools.parse(reply)
        assertEquals("开始：\n完成", text)
        assertEquals(1, calls.size)
        assertEquals(ChatTools.LIST_TODOS, calls[0].name)
        assertEquals("active", calls[0].str("status"))

        val fenced = "先查一下：\n[TOOL]\n```json\n{\"name\":\"get_time\",\"args\":{}}\n```"
        val (t2, c2) = ChatTools.parse(fenced)
        assertEquals("先查一下：", t2)
        assertEquals(listOf("get_time"), c2.map { it.name })
        assertFalse(ChatTools.hasIncompleteToolCall(fenced))
    }

    @Test
    fun parse_proseMentioningToolMarkerIsNotTreatedAsTool() {
        val prose = "你可以使用 [TOOL] 标记来调用工具，或查看协议说明。"
        val (text, calls) = ChatTools.parse(prose)
        assertEquals(prose, text)
        assertTrue(calls.isEmpty())
        assertFalse(ChatTools.hasIncompleteToolCall(prose))
        // 截断的多行 JSON 仍要触发 incomplete
        assertTrue(ChatTools.hasIncompleteToolCall("[TOOL]{\"name\":\"update_todo\",\"args\":\n{\"id\":71"))
    }

    // ———————— 0.4.14：真机截图中「句号后同一行 [TOOL]」漏解析、残留 JSON ————————

    @Test
    fun parse_inlineToolAfterChineseSentencePunctuation() {
        val reply = "按方案执行：删重复项、补日期、改闹钟。[TOOL]{\"name\":\"delete_todo\",\"args\":{\"id\":93}}"
        val (text, calls) = ChatTools.parse(reply)
        assertEquals("按方案执行：删重复项、补日期、改闹钟。", text)
        assertFalse(text.contains("[TOOL]"))
        assertFalse(text.contains("delete_todo"))
        assertEquals(1, calls.size)
        assertEquals(ChatTools.DELETE_TODO, calls.single().name)
        assertEquals(93, calls.single().int("id"))
        assertFalse(ChatTools.hasIncompleteToolCall(reply))
    }

    @Test
    fun parse_inlineAskQuestionAfterSpaceStillOpensQuestionCard() {
        val reply = "先别急着改，我需要你点一下具体是哪里不合理。 [TOOL]\n" +
            "{\"name\":\"ask_user_question\",\"args\":{\"questions\":[{\"question\":\"你觉得哪部分时间分配不合理？\",\"header\":\"时间问题\",\"multiple\":true,\"options\":[{\"label\":\"单条时长不对\",\"description\":\"某条待办给的分钟数太多或太少\"},{\"label\":\"今晚总量太重\",\"description\":\"12-28 晚上要做的加起来太多，学不完或太累\"}]}]}}"
        val (text, calls) = ChatTools.parse(reply)
        assertEquals("先别急着改，我需要你点一下具体是哪里不合理。", text)
        assertFalse(text.contains("[TOOL]"))
        assertFalse(text.contains("ask_user_question"))
        assertEquals(1, calls.size)
        val ask = ChatTools.parseQuestions(calls.single())
        assertEquals(1, ask.size)
        assertTrue(ask.single().multiple)
        assertEquals(2, ask.single().options.size)
        assertEquals("单条时长不对", ask.single().options[0].label)
    }

    @Test
    fun parse_mixedInlineAndLineStartCallsAllExecuteInOrder() {
        val reply = "继续执行剩余三项：删重复的 #93、给 #95 补今晚日期、给 #78 补 12-29 日期。[TOOL]{\"name\":\"delete_todo\",\"args\":{\"id\":93}}\n" +
            "[TOOL]{\"name\":\"update_todo\",\"args\":{\"id\":95,\"date\":\"2026-12-28\"}}\n" +
            "[TOOL]{\"name\":\"update_todo\",\"args\":{\"id\":78,\"date\":\"2026-12-29\"}}\n" +
            "查一下 #93 是否已删干净，顺便核对状态。 [TOOL]{\"name\":\"list_todos\",\"args\":{\"keyword\":\"回归课本\",\"status\":\"all\"}}\n" +
            "接着加载闹钟工具，改 12-29 那条提醒的标签。[TOOL]{\"name\":\"search_tools\",\"args\":{\"query\":\"闹钟\"}}"
        val (text, calls) = ChatTools.parse(reply)
        assertEquals(listOf("delete_todo", "update_todo", "update_todo", "list_todos", "search_tools"), calls.map { it.name })
        assertEquals(93, calls[0].int("id"))
        assertEquals("2026-12-29", calls[2].str("date"))
        assertEquals("回归课本", calls[3].str("keyword"))
        assertEquals("闹钟", calls[4].str("query"))
        assertFalse(text.contains("[TOOL]"))
        assertFalse(text.contains("delete_todo"))
        assertTrue(text.contains("查一下 #93 是否已删干净"))
        assertTrue(text.contains("接着加载闹钟工具"))
        assertFalse(text.contains("已确认不在清单里"))
        assertFalse(ChatTools.hasIncompleteToolCall(reply))
    }

    @Test
    fun parse_inlineMarkerDirectlyBeforeJsonIsTreatedAsCall() {
        val (text, calls) = ChatTools.parse("我直接[TOOL]{\"name\":\"get_time\",\"args\":{}}")
        assertEquals("我直接", text)
        assertEquals(listOf("get_time"), calls.map { it.name })
    }

    @Test
    fun visibleTextRemovesLeakedProtocolButKeepsNaturalText() {
        val leaked = "已经处理。 [TOOL]{\"name\":\"delete_todo\",\"args\":{\"id\":93}}\n接下来查一下。"
        val visible = ChatTools.visibleText(leaked)
        assertEquals("已经处理。\n接下来查一下。", visible)
        assertFalse(visible.contains("[TOOL]"))
        assertFalse(visible.contains("delete_todo"))
        assertEquals("普通回复", ChatTools.visibleText("普通回复"))
    }

    @Test
    fun dedupeOnlyIdenticalMutatingCallsAndIgnoresJsonKeyOrder() {
        val calls = ChatTools.parse(
            "处理中：" +
                "[TOOL]{\"name\":\"delete_todo\",\"args\":{\"id\":93}}\n" +
                "[TOOL]{\"name\":\"delete_todo\",\"args\":{\"id\":93}}\n" +
                "[TOOL]{\"name\":\"update_todo\",\"args\":{\"id\":95,\"date\":\"2026-12-28\"}}\n" +
                "[TOOL]{\"name\":\"update_todo\",\"args\":{\"date\":\"2026-12-28\",\"id\":95}}\n" +
                "[TOOL]{\"name\":\"list_todos\",\"args\":{\"status\":\"all\"}}\n" +
                "[TOOL]{\"name\":\"list_todos\",\"args\":{\"status\":\"all\"}}\n" +
                "[TOOL]{\"name\":\"add_todo\",\"args\":{\"title\":\"背单词\",\"minutes\":25}}\n" +
                "[TOOL]{\"name\":\"add_todo\",\"args\":{\"title\":\"做数学\",\"minutes\":25}}"
        ).second
        // MAX_CALLS_PER_REPLY=8：8 条里含重复 delete/update，只读 list_todos 不去重，两笔不同 add_todo 都保留。
        assertEquals(8, calls.size)
        val unique = ChatTools.dedupeMutations(calls)
        assertEquals(6, unique.size)
        assertEquals(listOf("delete_todo", "update_todo", "list_todos", "list_todos", "add_todo", "add_todo"), unique.map { it.name })
        assertEquals(listOf("背单词", "做数学"), unique.filter { it.name == "add_todo" }.map { it.str("title") })
        assertTrue(ChatTools.mutationFingerprint(calls[2]) == ChatTools.mutationFingerprint(calls[3]))
        assertEquals("", ChatTools.mutationFingerprint(calls[4])) // 只读查询不去重
    }

    // ———————— 0.2.19：DSH 式工具行的折叠摘要与缩进输入 ————————

    @Test
    fun traceSummaryAndPrettyInputAreConciseForToolRows() {
        fun call(name: String, args: String) = ChatTools.parse("""[TOOL]{"name":"$name","args":$args}""").second[0]
        val update = call("update_todo", """{"id":71,"date":"2026-12-28"}""")
        assertEquals("#71 · 日期 2026-12-28", ChatTools.traceSummary(update))
        val input = ChatTools.traceInput(update)
        assertTrue(input.contains("\n"))
        assertTrue(input.contains("\"date\": \"2026-12-28\""))
        assertEquals("「背单词」 · 预计 20 分钟", ChatTools.traceSummary(call("add_todo", """{"title":"背单词","minutes":20}""")))
        assertEquals("#71", ChatTools.traceSummary(call("complete_todo", """{"id":71}""")))
        assertEquals("查询待办 · 进行中", ChatTools.traceSummary(call("list_todos", """{"status":"active"}""")))
        assertEquals("查询待办 · 全部 · 「数学」", ChatTools.traceSummary(call("list_todos", """{"status":"all","keyword":"数学"}""")))
    }

    // ———————— 0.3.0：AI 讲题工具 ————————

    @Test
    fun teachProblemToolIsKnownUiToolWithTraceDetail() {
        assertTrue(ChatTools.isKnownTool(ChatTools.TEACH_PROBLEM))
        assertTrue(ChatTools.isUiTool(ChatTools.TEACH_PROBLEM))
        assertFalse(ChatTools.isReadOnly(ChatTools.TEACH_PROBLEM))
        assertTrue(ChatTools.PROMPT.contains("teach_problem"))
        assertTrue(ChatTools.PROMPT.contains("AI 讲题页"))
        val reply = "我来帮你讲这道题。\n[TOOL]{\"name\":\"teach_problem\",\"args\":{\"question\":\"求 x^2-4x+3 的最小值\",\"subject\":\"高中数学\"}}"
        val (text, calls) = ChatTools.parse(reply)
        assertEquals("我来帮你讲这道题。", text)
        assertEquals(1, calls.size)
        val call = calls.single()
        assertEquals(ChatTools.TEACH_PROBLEM, call.name)
        assertEquals("求 x^2-4x+3 的最小值", call.str("question"))
        assertTrue(ChatTools.traceSummary(call).contains("AI 讲题"))
        assertTrue(ChatTools.traceSummary(call).contains("x^2"))
        assertTrue(ChatTools.traceInput(call).contains("\"question\""))
    }
}
