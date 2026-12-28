package com.tomato.clock.domain.analyze

import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.FakeAiClient
import com.tomato.clock.domain.state.FourQuestions
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 025 T5：管家复盘（本地回退 / 【管家复盘】拼接幂等 / AI 解析与 planAdjust 校验） */
class ButlerReviewTest {

    private fun facts(
        todoCompleted: Int = 2,
        focusMinutes: Int = 50,
        total: Int = 4,
        completed: Int = 3,
        sleep: Double? = 7.5,
        expense: Long = 12_000L,
        limit: Long = 100_000L,
        weak: List<String> = listOf("线代"),
        strong: List<String> = listOf("英语"),
        limits: List<String> = listOf("命令失败：termux-toast"),
        todos: List<ReviewTodo> = listOf(
            ReviewTodo(11, "复习线代", "数学", 25, null, false, 7L),
            ReviewTodo(12, "背单词", "英语", 20, 1_000L, true, null)
        )
    ) = ReviewFacts(
        date = "2026-12-26",
        todoCompleted = todoCompleted, focusMinutes = focusMinutes,
        pomodoroTotal = total, pomodoroCompleted = completed,
        sleepHours = sleep, monthExpenseCents = expense, monthBudgetLimitCents = limit,
        fourQuestions = FourQuestions("在推进 2 个目标", "还有 3 天", "先补线代", "薄弱点：线代"),
        weakPoints = weak, strongPoints = strong, deviceLimits = limits, todos = todos
    )

    @Test fun localReviewReflectsCountsAndRate() {
        val r = ButlerReviewGenerator(FakeAiClient().apply { configured = false }, facts()).localReview()
        assertTrue(r.summary.contains("完成 2 个待办"))
        assertTrue(r.summary.contains("专注 50 分钟"))
        assertTrue(r.summary.contains("番茄完成率 75%"))
        assertFalse(r.fromAi)
        assertTrue(r.planAdjust.isEmpty())
        assertTrue(r.tomorrowPlan.isNotEmpty() && r.tomorrowPlan.size <= 3)
    }

    @Test fun localReviewIncludesSleepBudgetAndDeviceLimits() {
        val r = ButlerReviewGenerator(FakeAiClient().apply { configured = false }, facts()).localReview()
        assertTrue(r.summary.contains("7.5 小时"))
        assertTrue(r.summary.contains("120.00"))
        assertTrue(r.summary.contains("1000.00"))
        assertTrue(r.summary.contains("命令失败：termux-toast"))
    }

    @Test fun localReviewWithoutDataIsStillValid() {
        val r = ButlerReviewGenerator(FakeAiClient().apply { configured = false }, emptyReviewFacts()).localReview()
        assertTrue(r.summary.isNotBlank())
        assertTrue(r.planAdjust.isEmpty())
        assertFalse(r.fromAi)
        assertEquals(0, r.tomorrowPlan.size)
    }

    @Test fun composeAppendsMarkerAndTomorrowPlan() {
        val base = "今天完成 2 个待办。"
        val review = ButlerReview("复盘正文", listOf("建议一", "建议二"), emptyList(), true)
        val out = ButlerReviewText.compose(base, review)
        assertTrue(out.startsWith(base))
        assertTrue(out.contains(ButlerReviewText.MARKER))
        assertTrue(out.contains("复盘正文"))
        assertTrue(out.contains("1. 建议一"))
        assertTrue(out.contains("2. 建议二"))
    }

    @Test fun composeIsIdempotent() {
        val review = ButlerReview("复盘正文", listOf("建议一"))
        val once = ButlerReviewText.compose("原始总结", review)
        val twice = ButlerReviewText.compose(once, review)
        assertEquals(once, twice)
        assertEquals(1, Regex(ButlerReviewText.MARKER).findAll(twice).count())
        assertEquals("原始总结", ButlerReviewText.strip(once))
        assertTrue(ButlerReviewText.reviewPart(once).contains("复盘正文"))
    }

    @Test fun composeNullReviewKeepsBase() {
        assertEquals("原始总结", ButlerReviewText.compose("原始总结", null))
    }

    @Test fun aiSuccessParsesReviewAndAdjustments() = runBlocking {
        val ai = FakeAiClient().apply {
            nextJsonObject = AiResult.Success(buildJsonObject {
                put("summary", "今天状态不错，明天先啃线代。")
                put("tomorrowPlan", buildJsonArray { add("明早先复习线代 25 分钟"); add("晚上复盘英语") })
                put("planAdjust", buildJsonArray {
                    add(buildJsonObject {
                        put("kind", 0); put("todoId", 11); put("newStartAt", 2_000_000L); put("reason", "挪到明早")
                    })
                    add(buildJsonObject {
                        put("kind", 1); put("todoId", 12); put("reason", "拆小一点")
                        put("subTitles", buildJsonArray { add("单词 1-20"); add("单词 21-40") })
                        put("subMinutes", buildJsonArray { add(15); add(20) })
                    })
                })
            })
        }
        val r = ButlerReviewGenerator(ai, facts()).generate(1_800_000_000_000L)
        assertTrue(r.fromAi)
        assertEquals("今天状态不错，明天先啃线代。", r.summary)
        assertEquals(2, r.tomorrowPlan.size)
        assertEquals(2, r.planAdjust.size)
        assertEquals(0, r.planAdjust[0].kind)
        assertEquals(11L, r.planAdjust[0].todoId)
        assertEquals(2_000_000L, r.planAdjust[0].newStartAt)
        assertEquals(1, r.planAdjust[1].kind)
        assertEquals(listOf("单词 1-20", "单词 21-40"), r.planAdjust[1].subTitles)
        assertEquals(listOf(15, 20), r.planAdjust[1].subMinutes)
    }

    @Test fun aiFailureFallsBackToLocal() = runBlocking {
        val ai = FakeAiClient().apply { nextJsonObject = AiResult.Failure.Network(RuntimeException("x")) }
        val r = ButlerReviewGenerator(ai, facts()).generate(1_800_000_000_000L)
        assertFalse(r.fromAi)
        assertTrue(r.summary.contains("完成 2 个待办"))
        assertEquals(1, ai.requestCount)
    }

    @Test fun aiNotConfiguredSkipsRequestAndFallsBack() = runBlocking {
        val ai = FakeAiClient().apply { configured = false }
        val r = ButlerReviewGenerator(ai, facts()).generate(1_800_000_000_000L)
        assertFalse(r.fromAi)
        assertEquals(0, ai.requestCount)
    }

    @Test fun aiInvalidOutputFallsBackToLocal() = runBlocking {
        val ai = FakeAiClient().apply { nextJsonObject = AiResult.Success(buildJsonObject { }) }
        val r = ButlerReviewGenerator(ai, facts()).generate(1_800_000_000_000L)
        assertFalse(r.fromAi)
        assertTrue(r.summary.contains("完成 2 个待办"))
    }

    @Test fun aiUnknownTodoIdAdjustmentIsDropped() = runBlocking {
        val ai = FakeAiClient().apply {
            nextJsonObject = AiResult.Success(buildJsonObject {
                put("summary", "有复盘")
                put("tomorrowPlan", buildJsonArray { add("建议") })
                put("planAdjust", buildJsonArray {
                    add(buildJsonObject { put("kind", 0); put("todoId", 999); put("newStartAt", 2_000_000L); put("reason", "不存在") })
                    add(buildJsonObject { put("kind", 0); put("todoId", 11); put("newStartAt", 3_000_000L); put("reason", "合法") })
                })
            })
        }
        val r = ButlerReviewGenerator(ai, facts()).generate(1_800_000_000_000L)
        assertTrue(r.fromAi)
        assertEquals(1, r.planAdjust.size)
        assertEquals(11L, r.planAdjust[0].todoId)
    }

    @Test fun promptContainsFactsFourQuestionsAndA6Instruction() = runBlocking {
        val ai = FakeAiClient().apply {
            nextJsonObject = AiResult.Success(buildJsonObject { put("summary", "ok"); put("tomorrowPlan", buildJsonArray { }); put("planAdjust", buildJsonArray { }) })
        }
        ButlerReviewGenerator(ai, facts()).generate(1_800_000_000_000L)
        val req = ai.lastRequest!!
        assertTrue(req.jsonMode)
        val sys = (req.messages[0].content as ChatContent.Text).text
        val user = (req.messages[1].content as ChatContent.Text).text
        assertTrue(sys.contains("planAdjust"))
        assertTrue(sys.contains("评估是否需要调整明日计划"))
        assertTrue(user.contains("四问"))
        assertTrue(user.contains("在推进 2 个目标"))
        assertTrue(user.contains("先补线代"))
        assertTrue(user.contains("薄弱点：线代"))
        assertTrue(user.contains("命令失败：termux-toast"))
        assertTrue(user.contains("11|复习线代"))
    }
}
