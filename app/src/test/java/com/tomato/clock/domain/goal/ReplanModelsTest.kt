package com.tomato.clock.domain.goal

import com.tomato.clock.ai.AiResult
import com.tomato.clock.domain.clarify.ClarifyAnswer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 v10：追问后重排（本地兜底 + AI 结果解析） */
class ReplanModelsTest {

    @Test
    fun draftsPackIntoDailyBudget() {
        val candidates = listOf(
            ReplanCandidate(1, "任务一", 30),
            ReplanCandidate(2, "任务二", 30),
            ReplanCandidate(3, "任务三", 30)
        )
        val drafts = LocalReplan.draftsFromRemaining(candidates, 60)
        assertEquals(listOf(0, 0, 1), drafts.map { it.dayOffset })
        assertEquals(30, drafts.first().minutes)
    }

    @Test
    fun singleLargeTaskStillScheduled() {
        val drafts = LocalReplan.draftsFromRemaining(listOf(ReplanCandidate(1, "大任务", 120)), 45)
        assertEquals(1, drafts.size)
        assertEquals(0, drafts.first().dayOffset)
    }

    @Test
    fun dailyMinutesInferredFromAnswers() {
        val answer = listOf(ClarifyAnswer("q", "每天能投入多久？", "30-60 分钟"))
        assertEquals(45, LocalReplan.dailyMinutesFrom(answer, 60))

        val big = listOf(ClarifyAnswer("q", "每天能投入多久？", "2 小时以上"))
        assertEquals(120, LocalReplan.dailyMinutesFrom(big, 60))

        assertEquals(60, LocalReplan.dailyMinutesFrom(emptyList(), 60))
    }

    @Test
    fun plannedTodosStartAtSequentialTimes() {
        val now = 1_700_000_000_000L
        val drafts = listOf(
            ReplanDraft("A", 25, 0),
            ReplanDraft("B", 25, 0),
            ReplanDraft("C", 25, 1)
        )
        val todos = LocalReplan.toPlannedTodos(drafts, now)
        val dayBase = GoalPlanner.startOfDay(now)
        assertEquals(dayBase, todos[0].startAt)
        assertEquals(dayBase + 25 * 60_000L, todos[1].startAt)
        assertEquals(dayBase + GoalPlanner.DAY_MS, todos[2].startAt)
        assertEquals(1, todos[2].dayOffset)
    }

    @Test
    fun parseReplanAcceptsValidDrafts() {
        val root = Json.parseToJsonElement(
            """{"note":"先补薄弱项","todos":[
               {"title":"复习函数","minutes":25,"dayOffset":0,"priority":1,"knowledgePoint":"函数"},
               {"title":"做递归练习","minutes":40,"dayOffset":1,"priority":2,"knowledgePoint":"不存在"}]}"""
        ).jsonObject
        val result = ai().parseReplan(root, setOf("函数", "递归"))
        assertTrue(result is AiResult.Success)
        val data = (result as AiResult.Success).data
        assertEquals("先补薄弱项", data.note)
        assertEquals(2, data.drafts.size)
        assertEquals("函数", data.drafts[0].knowledgePoint)
        // 未知识别点被清空，避免脏关联
        assertEquals("", data.drafts[1].knowledgePoint)
        assertEquals(25, data.drafts[0].minutes)
    }

    @Test
    fun parseReplanClampsOutOfRangeValues() {
        val root = Json.parseToJsonElement(
            """{"todos":[{"title":"极端值","minutes":9999,"dayOffset":-5,"priority":9}]}"""
        ).jsonObject
        val result = ai().parseReplan(root, emptySet())
        val draft = (result as AiResult.Success).data.drafts.first()
        assertEquals(240, draft.minutes)
        assertEquals(0, draft.dayOffset)
        assertEquals(3, draft.priority)
    }

    @Test
    fun parseReplanRejectsEmpty() {
        val root = Json.parseToJsonElement("""{"todos":[]}""").jsonObject
        assertTrue(ai().parseReplan(root, emptySet()) is AiResult.Failure)
    }

    /** parseReplan 是纯解析，不需要真实网络客户端 */
    private fun ai() = GoalPlanAi(com.tomato.clock.ai.FakeAiClient())
}
