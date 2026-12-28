package com.tomato.clock.domain.clarify

import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.FakeAiClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 v10：AI 主动追问（本地规则 + 解析 + 状态机） */
class ClarifyEngineTest {

    private fun engine(configured: Boolean = false): Pair<ClarifyEngine, FakeAiClient> {
        val fake = FakeAiClient().apply { this.configured = configured }
        return ClarifyEngine(fake) to fake
    }

    @Test
    fun localQuestionsAskedFirstTime() = runBlocking {
        val (engine, _) = engine(configured = false)
        val decision = engine.ask(ClarifyScene.GOAL_REPLAN, "学 Kotlin", "剩余 5 项", ClarifyState(ClarifyScene.GOAL_REPLAN))
        assertFalse(decision.sufficient)
        assertTrue(decision.questions.isNotEmpty())
        assertTrue(decision.questions.size <= 3)
    }

    @Test
    fun localBecomesSufficientAfterAllTemplatesAsked() {
        val (engine, _) = engine(configured = false)
        val state = ClarifyState(ClarifyScene.GOAL_REPLAN)
        val asked = engine.localQuestions(ClarifyScene.GOAL_REPLAN).map {
            ClarifyAnswer(it.id, it.text, "已答")
        }
        val decision = engine.localDecision(ClarifyScene.GOAL_REPLAN, state.copy(history = asked, round = 2))
        assertTrue(decision.sufficient)
        assertTrue(decision.questions.isEmpty())
    }

    @Test
    fun maxRoundsStopsAsking() = runBlocking {
        val (engine, _) = engine(configured = true)
        val state = ClarifyState(ClarifyScene.GENERAL, round = 3, maxRounds = 3)
        val decision = engine.ask(ClarifyScene.GENERAL, "随便聊聊", "", state)
        assertTrue(decision.sufficient)
    }

    @Test
    fun parseAiQuestionsWithOptionKeys() {
        val (engine, _) = engine(configured = true)
        val root = Json.parseToJsonElement(
            """{"sufficient":false,"reason":"缺时间","questions":[
               {"question":"每天能投入多久？","options":["30 分钟","1 小时","2 小时"]}]}"""
        ).jsonObject
        val decision = engine.parse(root, ClarifyState(ClarifyScene.GOAL_REPLAN))
        assertNotNull(decision)
        assertEquals(1, decision!!.questions.size)
        assertEquals(listOf("A", "B", "C"), decision.questions.first().options.map { it.key })
    }

    @Test
    fun parseSkipsQuestionsAlreadyAsked() {
        val (engine, _) = engine(configured = true)
        val root = Json.parseToJsonElement(
            """{"sufficient":false,"questions":[{"question":"每天能投入多久？","options":["A","B"]}]}"""
        ).jsonObject
        val state = ClarifyState(
            ClarifyScene.GOAL_REPLAN,
            history = listOf(ClarifyAnswer("x", "每天能投入多久？", "1 小时"))
        )
        val decision = engine.parse(root, state)
        // 唯一问题已问过 → 由上层回退本地规则
        assertEquals(null, decision)
    }

    @Test
    fun parseSufficientReturnsNoQuestions() {
        val (engine, _) = engine(configured = true)
        val root = Json.parseToJsonElement("""{"sufficient":true,"reason":"够了"}""").jsonObject
        val decision = engine.parse(root, ClarifyState(ClarifyScene.GENERAL))
        assertTrue(decision!!.sufficient)
        assertTrue(decision.questions.isEmpty())
    }

    @Test
    fun aiSuccessPathIsUsedWhenConfigured() = runBlocking {
        val (engine, fake) = engine(configured = true)
        fake.nextJsonObject = AiResult.Success(
            Json.parseToJsonElement(
                """{"sufficient":false,"questions":[{"question":"截止时间？","options":["今天","本周"]}]}"""
            ).jsonObject
        )
        val decision = engine.ask(ClarifyScene.TODO_CREATE, "写论文", "", ClarifyState(ClarifyScene.TODO_CREATE))
        assertFalse(decision.sufficient)
        assertEquals("截止时间？", decision.questions.first().text)
        assertEquals(1, fake.requestCount)
    }

    @Test
    fun aiFailureFallsBackToLocalRules() = runBlocking {
        val (engine, fake) = engine(configured = true)
        fake.nextJsonObject = AiResult.Failure.Parse("bad json")
        val decision = engine.ask(ClarifyScene.SUBJECT_STUDY, "线性代数", "", ClarifyState(ClarifyScene.SUBJECT_STUDY))
        assertFalse(decision.sufficient)
        assertTrue(decision.questions.isNotEmpty())
    }
}
