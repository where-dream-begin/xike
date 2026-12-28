package com.tomato.clock.domain.goal

import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.FakeAiClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** 020 T7：GoalDecomposer + GoalAiAssistant 校验（spec §6 用例要求 ≥7） */
class GoalDecomposerTest {

    private val day = 86_400_000L
    // 固定「今天中午」
    private val now: Long = startOfDay(1_700_000_000_000L) + 12 * 3_600_000L

    private fun task(minutes: Int, startAt: Long? = null, title: String = "子任务") =
        PlannedTodo(title = title, estimatedMinutes = minutes, startAt = startAt, priority = 2, difficulty = 2)

    private fun input(
        title: String = "过级考试",
        daily: Int = 60,
        deadline: Long? = null
    ) = DecomposeInput(title, "", deadline, daily, now)

    @Test
    fun schedule_exactFitBeforeDeadline() {
        val deadline = startOfDay(now) + day + 86_399_999L   // 明天 23:59:59.999
        val out = GoalDecomposer.scheduleByDeadline(
            listOf(task(60), task(60)), dailyMinutes = 60, deadlineAt = deadline, now = now
        )
        assertEquals(startOfDay(now), out[0].startAt)
        assertEquals(startOfDay(now) + day, out[1].startAt)
        assertTrue(out.all { it.startAt != null && it.startAt!! < deadline })
    }

    @Test
    fun schedule_overloadTruncatedAtDeadline() {
        val deadline = startOfDay(now) + 86_399_999L            // 今天 23:59:59.999
        val out = GoalDecomposer.scheduleByDeadline(
            listOf(task(60), task(60), task(60)), dailyMinutes = 60, deadlineAt = deadline, now = now
        )
        assertEquals(startOfDay(now), out[0].startAt)
        assertNull(out[1].startAt)   // 超载截断
        assertNull(out[2].startAt)
    }

    @Test
    fun schedule_noDeadlineKeepsAiStartAtAndPacksNulls() {
        val aiPlaced = startOfDay(now) + 3 * day
        val out = GoalDecomposer.scheduleByDeadline(
            listOf(task(60, startAt = aiPlaced), task(30)), dailyMinutes = 60, deadlineAt = null, now = now
        )
        assertEquals(aiPlaced, out[0].startAt)                  // 保留 AI dayOffset 排的位置
        assertEquals(startOfDay(now), out[1].startAt)           // 未排的从今天逐日装填
    }

    @Test
    fun localFallback_emptyTitleReturnsEmpty() {
        assertTrue(GoalDecomposer.localFallback(input(title = "   ")).isEmpty())
    }

    @Test
    fun localFallback_nonPositiveDailyStillValidMinutes() {
        val out = GoalDecomposer.localFallback(input(daily = 0))
        assertEquals(3, out.size)
        assertTrue(out.all { it.estimatedMinutes in 5..480 })
        assertTrue(out.all { it.title.contains("理解") || it.title.contains("练习") || it.title.contains("复盘") })
    }

    @Test
    fun localFallback_pastDeadlineLeavesUnscheduled() {
        val past = startOfDay(now) - day
        val out = GoalDecomposer.localFallback(input(deadline = past))
        assertEquals(3, out.size)
        assertTrue(out.all { it.startAt == null })
    }

    @Test
    fun decompose_withoutAiUsesLocalFallback() = runTest {
        val r = GoalDecomposer.decompose(input(), ai = null)
        assertTrue(r is AiResult.Success)
        assertEquals(3, (r as AiResult.Success).data.size)
        assertTrue(r.data.first().title.contains("理解"))
    }

    @Test
    fun aiValidation_badMinutesFallsBackToLocal() = runTest {
        val fake = FakeAiClient().apply {
            nextJsonObject = AiResult.Success(
                Json.parseToJsonElement("{\"subtasks\":[{\"title\":\"x\",\"minutes\":3}]}").jsonObject
            )
        }
        val assistant = GoalAiAssistant(fake)
        // 助手层：校验违例 → Parse
        assertTrue(assistant.decompose(input()) is AiResult.Failure.Parse)
        // 引擎层：任何失败 → 本地回退 Success
        val r = GoalDecomposer.decompose(input(), ai = assistant)
        assertTrue(r is AiResult.Success)
        assertEquals(3, (r as AiResult.Success).data.size)
    }

    @Test
    fun aiValidation_emptySubtasksReturnsParse() = runTest {
        val fake = FakeAiClient().apply {
            nextJsonObject = AiResult.Success(
                Json.parseToJsonElement("{\"subtasks\":[]}").jsonObject
            )
        }
        assertTrue(GoalAiAssistant(fake).decompose(input()) is AiResult.Failure.Parse)
    }

    private fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}