package com.tomato.clock.domain.todo

import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.FakeAiClient
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.db.TodoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TodoViewModelTest {

    private lateinit var repo: FakeTodoRepository
    private lateinit var settings: FakeSettingsRepository
    private lateinit var fakeAi: FakeAiClient
    private lateinit var vm: TodoViewModel

    private val fixedNow = 1_700_000_000_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createVm(presetSortMode: Int = 0) {
        repo = FakeTodoRepository()
        settings = FakeSettingsRepository()
        if (presetSortMode == 1) settings.preset(AppSettings(todoSortMode = 1))
        fakeAi = FakeAiClient()
        vm = TodoViewModel(
            todoRepository = repo,
            settingsRepository = settings,
            aiAssistant = TodoAiAssistant(fakeAi),
            now = { fixedNow }
        )
    }

    private fun entity(
        id: Long, priority: Int = 2, status: Int = 0,
        sortWeight: Double = 0.0, startTime: Long? = null
    ) = TodoEntity(
        id = id, title = "任务$id", subject = "", detail = "", priority = priority,
        estimatedMinutes = 30, startTime = startTime, status = status, aiGenerated = false,
        sortWeight = sortWeight, createdAt = 0, updatedAt = 0, completedAt = null
    )

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    private val goodTodosJson =
        """{"todos":[
            {"title":"背单词","subject":"英语","detail":"","priority":1,"estimatedMinutes":30,"startTime":null},
            {"title":"复习高数","subject":"数学","detail":"","priority":2,"estimatedMinutes":45,"startTime":null}
        ]}"""

    @Test
    fun generateSuccess_addsWithAiFlag() = runTest {
        createVm()
        fakeAi.nextJsonObject = AiResult.Success(json(goodTodosJson))

        vm.generateFromInput("明天上午背 50 个单词，复习高数第二章")

        assertTrue(vm.aiUiState.value is TodoAiState.Succeeded)
        assertEquals(2, repo.addedAiFlags.size)
        assertEquals(listOf(true, true), repo.addedAiFlags)
        assertEquals(listOf(0.0, 0.0), repo.addedSortWeights)
    }

    @Test
    fun generateDisabled_keepsDataAndShowsHint() = runTest {
        createVm()
        fakeAi.nextJsonObject = AiResult.Failure.Disabled

        vm.generateFromInput("明天背单词")

        assertTrue(repo.addedAiFlags.isEmpty())
        val state = vm.aiUiState.value
        assertTrue(state is TodoAiState.Failed)
        assertTrue((state as TodoAiState.Failed).message.contains("未配置 AI"))
    }

    @Test
    fun generateNetworkFailure_keepsData() = runTest {
        createVm()
        fakeAi.nextJsonObject = AiResult.Failure.Network(RuntimeException("offline"))

        vm.generateFromInput("明天背单词")

        assertTrue(repo.addedAiFlags.isEmpty())
        val state = vm.aiUiState.value
        assertTrue(state is TodoAiState.Failed)
        assertTrue((state as TodoAiState.Failed).message.contains("网络不可用"))
    }

    @Test
    fun applyAiSortSuccess_writesWeightsAndSwitchesMode() = runTest {
        createVm()
        repo.seed(listOf(entity(id = 1, priority = 2), entity(id = 2, priority = 1)))
        fakeAi.nextJsonObject = AiResult.Success(
            json("""{"weights":[{"id":1,"sortWeight":0.5},{"id":2,"sortWeight":9.0}]}""")
        )

        vm.applyAiSort()

        assertEquals(2, repo.setSortWeightCount)
        assertTrue(vm.aiUiState.value is TodoAiState.Succeeded)
        val todos = vm.todos.first { it.isNotEmpty() }
        assertEquals(listOf(2L, 1L), todos.map { it.id })   // 9.0 > 0.5，降序
        assertEquals(1, settings.currentSnapshot().todoSortMode)
    }

    @Test
    fun applyAiSortParseFallsBackToLocal() = runTest {
        createVm()
        repo.seed(listOf(entity(id = 1, priority = 3), entity(id = 2, priority = 1)))
        fakeAi.nextJsonObject = AiResult.Success(json("""{"weights":[{"id":1,"sortWeight":5.0}]}"""))

        vm.applyAiSort()

        assertEquals(0, repo.setSortWeightCount)
        val state = vm.aiUiState.value
        assertTrue(state is TodoAiState.Failed)
        assertTrue((state as TodoAiState.Failed).message.contains("本地规则"))
        val todos = vm.todos.first { it.isNotEmpty() }
        assertEquals(listOf(2L, 1L), todos.map { it.id })   // 本地规则：priority 升序
        assertEquals(0, settings.currentSnapshot().todoSortMode)
    }

    @Test
    fun addManual_notAiFlagged() = runTest {
        createVm()

        vm.addManual("手动任务", "英语", "", 2, 30, null)

        assertEquals(listOf(false), repo.addedAiFlags)
        assertEquals(listOf(0.0), repo.addedSortWeights)
    }

    @Test
    fun generate_invalidTitleDropped() = runTest {
        createVm()
        fakeAi.nextJsonObject = AiResult.Success(
            json("""{"todos":[{"title":"","priority":1},{"title":"合法任务","priority":1}]}""")
        )

        vm.generateFromInput("测试输入")

        assertEquals(1, repo.addedAiFlags.size)
        assertEquals(true, repo.addedAiFlags[0])
        assertTrue(vm.aiUiState.value is TodoAiState.Succeeded)
    }

    @Test
    fun initialModeLoadedFromSettings() = runTest {
        // 已完成高权重项 id1 vs 待办低权重项 id2：AI 模式按 DB 序 [1,2]，本地规则 [2,1]
        createVm(presetSortMode = 1)
        repo.seed(listOf(entity(id = 1, priority = 1, status = 2, sortWeight = 9.0), entity(id = 2, priority = 3)))

        val todos = vm.todos.first { it.isNotEmpty() }

        assertEquals(listOf(1L, 2L), todos.map { it.id })   // init 恢复 AI 模式，不套本地比较器
    }

    @Test
    fun sortModePersisted() = runTest {
        createVm()
        repo.seed(listOf(entity(id = 1), entity(id = 2)))

        fakeAi.nextJsonObject = AiResult.Success(
            json("""{"weights":[{"id":1,"sortWeight":3.0},{"id":2,"sortWeight":7.0}]}""")
        )
        vm.applyAiSort()
        assertEquals(1, settings.currentSnapshot().todoSortMode)

        fakeAi.nextJsonObject = AiResult.Success(json("""{"weights":[{"id":1,"sortWeight":3.0}]}"""))
        vm.applyAiSort()
        assertEquals(0, settings.currentSnapshot().todoSortMode)
    }

    // ===== 以下为 §1 覆盖率验收补充：TodoAiAssistant 校验/解析分支（≥80%） =====

    private fun assistant() = TodoAiAssistant(fakeAi)

    @Test
    fun assistant_generateCleansAndTruncates() = runTest {
        createVm()
        fakeAi.nextJsonObject = AiResult.Success(
            json(
                """{"todos":[
                    {"title":"合法任务","subject":"这是一个远远超过三十个字符上限的超长学科名称用来验证截断处理逻辑",
                     "detail":"${"长".repeat(250)}","priority":9,"estimatedMinutes":999,"startTime":-5},
                    {"title":"二号任务","priority":"abc","estimatedMinutes":"xx"}
                ]}"""
            )
        )

        val result = assistant().generateTodos("测试", fixedNow)

        assertTrue(result is AiResult.Success)
        val drafts = (result as AiResult.Success).data
        assertEquals(2, drafts.size)
        val first = drafts[0]
        assertEquals(2, first.priority)                    // 9 越界 → 2
        assertEquals(30, first.estimatedMinutes)           // 999 越界 → 30
        assertEquals(null, first.startTimeMillis)          // -5 负数 → null
        assertEquals(30, first.subject.length)             // 超 30 截断
        assertEquals(200, first.detail.length)             // 超 200 截断
        val second = drafts[1]
        assertEquals(2, second.priority)                   // 非 int → runCatching → 2
        assertEquals(30, second.estimatedMinutes)          // 非 int → 30
        assertEquals(null, second.startTimeMillis)         // 字段缺失 → null
    }

    @Test
    fun assistant_generateStructuralParsePaths() = runTest {
        createVm()

        // 1) 顶层缺 todos
        fakeAi.nextJsonObject = AiResult.Success(json("""{"items":[]}"""))
        assertTrue(assistant().generateTodos("x", fixedNow) is AiResult.Failure.Parse)

        // 2) 全部条目无效（空 title / 仅空白 / 缺 title 字段）→ 清洗后 0 条
        fakeAi.nextJsonObject = AiResult.Success(
            json("""{"todos":[{"title":""},{"title":"   "},{"priority":1}]}""")
        )
        assertTrue(assistant().generateTodos("x", fixedNow) is AiResult.Failure.Parse)

        // 3) 数组元素非对象 → IllegalArgumentException → catch → Parse
        fakeAi.nextJsonObject = AiResult.Success(json("""{"todos":["juststring"]}"""))
        assertTrue(assistant().generateTodos("x", fixedNow) is AiResult.Failure.Parse)
    }

    @Test
    fun assistant_sortWeightsValidationPaths() = runTest {
        createVm()
        val inputs = listOf(
            TodoSortInput(1, "任务一", "英语", 1, 30, null),
            TodoSortInput(2, "任务二", "数学", 2, 45, null)
        )

        // 1) 越界钳制：15→10.0、-3→0.0，集合一致 → Success
        fakeAi.nextJsonObject = AiResult.Success(
            json("""{"weights":[{"id":1,"sortWeight":15.0},{"id":2,"sortWeight":-3.0}]}""")
        )
        val clamped = assistant().sortWeights(inputs, fixedNow)
        assertTrue(clamped is AiResult.Success)
        assertEquals(listOf(10.0, 0.0), (clamped as AiResult.Success).data.map { it.sortWeight })

        // 2) 任一项缺 sortWeight → Parse
        fakeAi.nextJsonObject = AiResult.Success(json("""{"weights":[{"id":1,"sortWeight":1.0},{"id":2}]}"""))
        assertTrue(assistant().sortWeights(inputs, fixedNow) is AiResult.Failure.Parse)

        // 3) 多余 id → 集合不一致 → Parse
        fakeAi.nextJsonObject = AiResult.Success(
            json("""{"weights":[{"id":1,"sortWeight":1.0},{"id":2,"sortWeight":2.0},{"id":3,"sortWeight":3.0}]}""")
        )
        assertTrue(assistant().sortWeights(inputs, fixedNow) is AiResult.Failure.Parse)

        // 4) 重复 id（size 相同但集合不一致）→ Parse
        fakeAi.nextJsonObject = AiResult.Success(
            json("""{"weights":[{"id":1,"sortWeight":1.0},{"id":1,"sortWeight":2.0}]}""")
        )
        assertTrue(assistant().sortWeights(inputs, fixedNow) is AiResult.Failure.Parse)

        // 5) id 非数字 → long 解析抛异常 → catch → Parse
        fakeAi.nextJsonObject = AiResult.Success(json("""{"weights":[{"id":"abc","sortWeight":1.0}]}"""))
        assertTrue(assistant().sortWeights(inputs, fixedNow) is AiResult.Failure.Parse)

        // 6) 顶层缺 weights → Parse
        fakeAi.nextJsonObject = AiResult.Success(json("""{"items":[]}"""))
        assertTrue(assistant().sortWeights(inputs, fixedNow) is AiResult.Failure.Parse)
    }
}
