package com.tomato.clock.domain.analyze

import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.ai.FakeAiClient
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.db.AiMemoryEntity
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.SleepLogEntity
import com.tomato.clock.data.db.StudyReportEntity
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.AiMemoryRepository
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.data.repository.StudyReportRepository
import com.tomato.clock.domain.todo.FakeSettingsRepository
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 011 补充单测：真机文本注入被云真机拦截（E-025），submit→落库→同日覆盖链路
 * 0.4.63：升级为教练式两轮复盘（关键问题 → 追问 → 建议 + 行动规则）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModelTest {

    private lateinit var todoRepo: FakeTodoRepository
    private lateinit var pomodoroRepo: FakePomodoroRepository
    private lateinit var reportRepo: FakeStudyReportRepository
    private lateinit var settingsRepo: FakeSettingsRepository
    private lateinit var sleepRepo: FakeSleepRepository
    private lateinit var memoryRepo: FakeAiMemoryRepository
    private lateinit var fakeAi: FakeAiClient
    private lateinit var vm: ReviewViewModel

    private val fixedNow = 1_700_000_000_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createVm(aiEnabled: Boolean) {
        todoRepo = FakeTodoRepository()
        pomodoroRepo = FakePomodoroRepository()
        reportRepo = FakeStudyReportRepository()
        settingsRepo = FakeSettingsRepository()
        sleepRepo = FakeSleepRepository()
        memoryRepo = FakeAiMemoryRepository()
        fakeAi = FakeAiClient()
        settingsRepo.preset(AppSettings(aiEnabled = aiEnabled))
        vm = ReviewViewModel(
            todoRepository = todoRepo,
            pomodoroRepository = pomodoroRepo,
            studyReportRepository = reportRepo,
            settingsRepository = settingsRepo,
            sleepRepository = sleepRepo,
            assistant = ReviewAssistant(fakeAi),
            now = { fixedNow },
            memoryRepository = memoryRepo
        )
    }

    private fun completedTodo(id: Long, completedAt: Long) = TodoEntity(
        id = id, title = "任务$id", subject = "", detail = "", priority = 2,
        estimatedMinutes = 30, startTime = null, status = 2, aiGenerated = false,
        sortWeight = 0.0, createdAt = completedAt, updatedAt = completedAt,
        completedAt = completedAt
    )

    private fun expectedDate(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(fixedNow))

    /** 教练式两轮：首问 → 回答 → 追问 → 回答 → 复盘结果 */
    private fun completeCoach(todoId: Long, first: String = "状态还不错", follow: String = "先列三个待办") {
        vm.startReview(todoId)
        vm.submitAnswers(first + "（回答一）")
        vm.submitAnswers(follow + "（回答二）")
    }

    @Test
    fun disabled_usesFallbackQuestionAndSkipsAi() = runTest {
        createVm(aiEnabled = false)
        vm.startReview(1L)
        val s = vm.reviewState.value
        assertTrue(s is ReviewState.QuestionReady)
        s as ReviewState.QuestionReady
        assertFalse(s.fromAi)
        assertEquals(1, s.round)
        assertEquals(ReviewScenario.COMPLETED_SMOOTH, s.scenario)
        assertEquals(ReviewCoach.firstQuestion(s.scenario), s.question)
        assertTrue(s.observation.contains("完成了"))
        assertEquals(0, fakeAi.requestCount)
    }

    @Test
    fun coachAskFollowUpThenGenerateAdviceAndRuleWhenDisabled() = runTest {
        createVm(aiEnabled = false)
        vm.startReview(1L)
        vm.submitAnswers("今天状态还不错")
        val follow = vm.reviewState.value
        assertTrue(follow is ReviewState.QuestionReady)
        follow as ReviewState.QuestionReady
        assertEquals(2, follow.round)
        assertTrue(follow.question.isNotBlank())
        assertEquals("今天状态还不错", follow.previousAnswer)
        assertEquals(0, fakeAi.requestCount)

        vm.submitAnswers("先列三个待办再开始")
        val s = vm.reviewState.value
        assertTrue(s is ReviewState.Analyzed)
        s as ReviewState.Analyzed
        assertFalse(s.fromAi)
        assertTrue(s.label in StatusClassifier.VALID_CLASSES)
        assertTrue(s.observation.isNotBlank())
        assertTrue(s.advice.isNotBlank())
        assertTrue(s.rule.startsWith("规则"))
        assertTrue(s.ruleSaved)
        // 行动规则已存入长期记忆，供下次 AI 规划待办注入
        assertEquals(1, memoryRepo.rows.size)
        assertTrue(memoryRepo.rows.values.first().key.startsWith(ActionRuleStore.KEY_PREFIX))
        assertEquals(s.rule, memoryRepo.rows.values.first().content)

        assertEquals(1, reportRepo.rows.size)
        val row = reportRepo.rows.values.first()
        assertEquals(expectedDate(), row.date)
        assertEquals(s.score, row.score)
        assertEquals(s.label, row.classification)
        assertFalse(row.aiGenerated)
        assertEquals("[]", row.subjectSummaries)
        assertEquals("", row.overallSummary)
    }

    @Test
    fun aiFailure_fallsBackToLocalAndStillSaves() = runTest {
        createVm(aiEnabled = true)
        fakeAi.nextResult = AiResult.Failure.Network(IOException("offline"))
        fakeAi.nextJsonObject = null   // completeJsonObject 默认返回 Disabled
        vm.startReview(1L)
        val q = vm.reviewState.value
        assertTrue(q is ReviewState.QuestionReady)
        assertFalse((q as ReviewState.QuestionReady).fromAi)
        vm.submitAnswers("网络断了也要有报告")
        val follow = vm.reviewState.value as ReviewState.QuestionReady
        assertEquals(2, follow.round)
        assertFalse(follow.fromAi)
        vm.submitAnswers("继续推进十分钟")
        val s = vm.reviewState.value as ReviewState.Analyzed
        assertFalse(s.fromAi)
        // 首问、追问、结果判定共 3 次 AI 调用，全部失败后自动兜底
        assertEquals(3, fakeAi.requestCount)
        assertEquals(1, reportRepo.rows.size)
        assertFalse(reportRepo.rows.values.first().aiGenerated)
        assertTrue(s.advice.isNotBlank())
        assertTrue(s.rule.startsWith("规则"))
    }

    @Test
    fun aiSuccess_usesAiQuestionFollowUpAndClassification() = runTest {
        createVm(aiEnabled = true)
        fakeAi.nextResult = AiResult.Success(ChatResponse("今天哪里最费劲？", 10, 20))
        fakeAi.nextJsonObject = AiResult.Success(
            JsonObject(
                mapOf(
                    "classification" to JsonPrimitive("高效专注"),
                    "score" to JsonPrimitive(88),
                    "advice" to JsonPrimitive("今天节奏很好，下次沿用 25 分钟专注段。"),
                    "rule" to JsonPrimitive("规则：写代码类任务，先列 3 个 TODO，再开始写。")
                )
            )
        )
        vm.startReview(1L)
        val q = vm.reviewState.value as ReviewState.QuestionReady
        assertTrue(q.fromAi)
        assertEquals("今天哪里最费劲？", q.question)
        vm.submitAnswers("开始阶段有点拖")
        val follow = vm.reviewState.value as ReviewState.QuestionReady
        assertEquals(2, follow.round)
        assertTrue(follow.fromAi)
        vm.submitAnswers("拆成两个小任务")
        val s = vm.reviewState.value as ReviewState.Analyzed
        assertTrue(s.fromAi)
        assertEquals("高效专注", s.label)
        assertEquals(88, s.score)
        assertEquals("今天节奏很好，下次沿用 25 分钟专注段。", s.advice)
        assertEquals("规则：写代码类任务，先列 3 个 TODO，再开始写。", s.rule)
        assertTrue(s.ruleSaved)
        assertTrue(reportRepo.rows.values.first().aiGenerated)
    }

    @Test
    fun invalidAiClassification_fallsBackToLocal() = runTest {
        createVm(aiEnabled = true)
        fakeAi.nextResult = AiResult.Success(ChatResponse("复盘一下？", 1, 1))
        fakeAi.nextJsonObject = AiResult.Success(
            JsonObject(
                mapOf(
                    "classification" to JsonPrimitive("神级"),
                    "score" to JsonPrimitive(999)
                )
            )
        )
        vm.startReview(1L)
        vm.submitAnswers("答")
        vm.submitAnswers("再答")
        val s = vm.reviewState.value as ReviewState.Analyzed
        assertFalse(s.fromAi)
        assertTrue(s.label in StatusClassifier.VALID_CLASSES)
        assertFalse(reportRepo.rows.values.first().aiGenerated)
        assertTrue(s.rule.startsWith("规则"))
    }

    @Test
    fun sameDateSecondReview_overwritesSingleRow() = runTest {
        createVm(aiEnabled = false)
        todoRepo.seed(listOf(completedTodo(1, fixedNow)))
        completeCoach(1L, "第一次", "第一次追问")
        val firstScore = reportRepo.rows.values.first().score
        // 同日再完成一个待办 → 完成数 1→2，分数应变化且同 date 行覆盖
        todoRepo.seed(listOf(completedTodo(1, fixedNow), completedTodo(2, fixedNow)))
        completeCoach(2L, "第二次", "第二次追问")
        assertEquals(2, reportRepo.upsertCount)
        assertEquals(1, reportRepo.rows.size)
        val row = reportRepo.rows.values.first()
        assertEquals(expectedDate(), row.date)
        assertTrue(row.score != firstScore)
        assertTrue(row.score >= firstScore)
        // 两条待办的行动规则分别沉淀
        assertEquals(2, memoryRepo.rows.size)
    }

    @Test
    fun draggedScenarioUsesDraggedTemplatesAndMinimalStepAdvice() = runTest {
        createVm(aiEnabled = false)
        // 预估 30 分钟，实际专注 60 分钟 → 场景 2「完成但过程很拖」
        val todo = TodoEntity(
            id = 7, title = "完成课程设计", subject = "专业课", detail = "", priority = 2,
            estimatedMinutes = 30, startTime = null, status = 2, aiGenerated = false,
            sortWeight = 0.0, createdAt = fixedNow - 3_600_000L, updatedAt = fixedNow,
            completedAt = fixedNow
        )
        todoRepo.seed(listOf(todo))
        pomodoroRepo.sessions = listOf(
            PomodoroSessionEntity(
                id = 1, todoId = 7, plannedMinutes = 30,
                startedAt = fixedNow - 3_600_000L, endedAt = fixedNow, completed = true
            )
        )
        vm.startReview(7L)
        val q = vm.reviewState.value as ReviewState.QuestionReady
        assertEquals(ReviewScenario.COMPLETED_DRAGGED, q.scenario)
        assertTrue(q.observation.contains("多花了"))
        assertEquals(ReviewCoach.firstQuestion(ReviewScenario.COMPLETED_DRAGGED), q.question)
        vm.submitAnswers("一开始就不想打开电脑，拖了很久")
        val follow = vm.reviewState.value as ReviewState.QuestionReady
        assertTrue(follow.question.contains("打开文件") || follow.question.contains("缩小"))
        vm.submitAnswers("可以，拆成两个")
        val s = vm.reviewState.value as ReviewState.Analyzed
        assertEquals(ReviewScenario.COMPLETED_DRAGGED, s.scenario)
        assertTrue(s.advice.contains("拆成两个小待办"))
        assertTrue(s.rule.contains("拆成两个待办"))
        assertTrue(s.ruleSaved)
    }
}

/** 手写 fake：内存版，按 002 契约最小实现 */
private class FakePomodoroRepository : PomodoroRepository {
    var sessions: List<PomodoroSessionEntity> = emptyList()
    override fun observeSessions(): Flow<List<PomodoroSessionEntity>> = MutableStateFlow(sessions)
    override fun observeSessionsInRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>> =
        MutableStateFlow(sessions.filter { it.startedAt in dayStart until dayEnd })
    override suspend fun get(id: Long): PomodoroSessionEntity? = sessions.firstOrNull { it.id == id }
    override suspend fun getOngoing(): PomodoroSessionEntity? = sessions.firstOrNull { it.endedAt == null }
    override suspend fun start(todoId: Long?, plannedMinutes: Int, startedAt: Long): Long = 0L
    override suspend fun finish(id: Long, endedAt: Long, completed: Boolean) = Unit
    override suspend fun closeStaleSessions() = Unit
}

private class FakeStudyReportRepository : StudyReportRepository {
    /** date 键唯一（模拟 upsertByDate 幂等契约） */
    val rows = linkedMapOf<String, StudyReportEntity>()
    var upsertCount = 0
        private set
    override suspend fun getByDate(date: String): StudyReportEntity? = rows[date]
    override fun observeLatest(): Flow<StudyReportEntity?> =
        MutableStateFlow(rows.values.maxByOrNull { it.generatedAt })
    override fun observeAll(): Flow<List<StudyReportEntity>> =
        MutableStateFlow(rows.values.sortedByDescending { it.generatedAt })
    override suspend fun upsertByDate(report: StudyReportEntity): Long {
        upsertCount++
        rows[report.date] = report
        return report.id
    }
}

private class FakeSleepRepository : SleepRepository {
    var logs: List<SleepLogEntity> = emptyList()
    override suspend fun punchSleep(sleepAt: Long): Long = 0L
    override suspend fun punchWake(wakeAt: Long, quality: Int): Boolean = false
    override suspend fun getOpenLog(): SleepLogEntity? = logs.firstOrNull { it.wakeAt == null }
    override fun observeRecent(limit: Int): Flow<List<SleepLogEntity>> =
        MutableStateFlow(logs.take(limit))
    override suspend fun upsertExternal(sleepAt: Long, wakeAt: Long, quality: Int): Boolean = true
}

private class FakeAiMemoryRepository : AiMemoryRepository {
    val rows = linkedMapOf<String, AiMemoryEntity>()
    override suspend fun save(scopeType: Int, scopeId: Long, key: String, content: String, now: Long): Boolean {
        val exists = rows.containsKey(key)
        rows[key] = AiMemoryEntity(
            scopeType = scopeType, scopeId = scopeId, key = key,
            content = content, createdAt = now, updatedAt = now
        )
        return exists
    }
    override suspend fun search(scopeType: Int, scopeId: Long, query: String, limit: Int): List<AiMemoryEntity> =
        rows.values.filter { it.key.contains(query) || it.content.contains(query) }.take(limit)
    override suspend fun recent(scopeType: Int, scopeId: Long, limit: Int): List<AiMemoryEntity> =
        rows.values.sortedByDescending { it.updatedAt }.take(limit)
    override suspend fun clear() = rows.clear()
}
