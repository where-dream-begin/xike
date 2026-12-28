package com.tomato.clock.domain.analyze

import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.ai.FakeAiClient
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.SleepLogEntity
import com.tomato.clock.data.db.StudyReportEntity
import com.tomato.clock.data.db.TodoEntity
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
 * 以手写 fake 固证（000 §6.5 ViewModel 层口径；spec §6 T7 另有 StatusClassifierTest ≥7）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModelTest {

    private lateinit var todoRepo: FakeTodoRepository
    private lateinit var pomodoroRepo: FakePomodoroRepository
    private lateinit var reportRepo: FakeStudyReportRepository
    private lateinit var settingsRepo: FakeSettingsRepository
    private lateinit var sleepRepo: FakeSleepRepository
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
        fakeAi = FakeAiClient()
        settingsRepo.preset(AppSettings(aiEnabled = aiEnabled))
        vm = ReviewViewModel(
            todoRepository = todoRepo,
            pomodoroRepository = pomodoroRepo,
            studyReportRepository = reportRepo,
            settingsRepository = settingsRepo,
            sleepRepository = sleepRepo,
            assistant = ReviewAssistant(fakeAi),
            now = { fixedNow }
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

    @Test
    fun disabled_usesFallbackQuestionAndSkipsAi() = runTest {
        createVm(aiEnabled = false)
        vm.startReview(1L)
        val s = vm.reviewState.value
        assertTrue(s is ReviewState.QuestionReady)
        s as ReviewState.QuestionReady
        assertFalse(s.fromAi)
        assertTrue(s.question in ReviewAssistant.FALLBACK_QUESTIONS)
        assertEquals(0, fakeAi.requestCount)
    }

    @Test
    fun submitSavesLocalReportWhenDisabled() = runTest {
        createVm(aiEnabled = false)
        vm.startReview(1L)
        vm.submitAnswers("还行吧")
        val s = vm.reviewState.value
        assertTrue(s is ReviewState.Analyzed)
        s as ReviewState.Analyzed
        assertFalse(s.fromAi)
        assertTrue(s.label in StatusClassifier.VALID_CLASSES)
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
        val s = vm.reviewState.value as ReviewState.Analyzed
        assertFalse(s.fromAi)
        assertEquals(2, fakeAi.requestCount)
        assertEquals(1, reportRepo.rows.size)
        assertFalse(reportRepo.rows.values.first().aiGenerated)
    }

    @Test
    fun aiSuccess_usesAiClassification() = runTest {
        createVm(aiEnabled = true)
        fakeAi.nextResult = AiResult.Success(ChatResponse("今天哪里最费劲？", 10, 20))
        fakeAi.nextJsonObject = AiResult.Success(
            JsonObject(
                mapOf(
                    "classification" to JsonPrimitive("高效专注"),
                    "score" to JsonPrimitive(88)
                )
            )
        )
        vm.startReview(1L)
        val q = vm.reviewState.value as ReviewState.QuestionReady
        assertTrue(q.fromAi)
        assertEquals("今天哪里最费劲？", q.question)
        vm.submitAnswers("都挺顺")
        val s = vm.reviewState.value as ReviewState.Analyzed
        assertTrue(s.fromAi)
        assertEquals("高效专注", s.label)
        assertEquals(88, s.score)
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
        val s = vm.reviewState.value as ReviewState.Analyzed
        assertFalse(s.fromAi)
        assertTrue(s.label in StatusClassifier.VALID_CLASSES)
        assertFalse(reportRepo.rows.values.first().aiGenerated)
    }

    @Test
    fun sameDateSecondReview_overwritesSingleRow() = runTest {
        createVm(aiEnabled = false)
        todoRepo.seed(listOf(completedTodo(1, fixedNow)))
        vm.startReview(1L)
        vm.submitAnswers("第一次")
        val firstScore = reportRepo.rows.values.first().score
        // 同日再完成一个待办 → 完成数 1→2，分数应变化且同 date 行覆盖
        todoRepo.seed(listOf(completedTodo(1, fixedNow), completedTodo(2, fixedNow)))
        vm.startReview(2L)
        vm.submitAnswers("第二次")
        assertEquals(2, reportRepo.upsertCount)
        assertEquals(1, reportRepo.rows.size)
        val row = reportRepo.rows.values.first()
        assertEquals(expectedDate(), row.date)
        assertTrue(row.score != firstScore)
        assertTrue(row.score >= firstScore)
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
