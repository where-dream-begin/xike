package com.tomato.clock.domain.clarify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 v10：追问状态机（选择 → 提交 → 结束） */
class ClarifyStateTest {

    private fun question(id: String = "q1") = ClarifyQuestion(
        id = id,
        text = "每天能投入多久？",
        options = listOf(ClarifyOption("A", "30 分钟"), ClarifyOption("B", "1 小时"))
    )

    @Test
    fun selectAndCommitWritesHistory() {
        var state = ClarifyState(ClarifyScene.GOAL_REPLAN, questions = listOf(question()))
        assertFalse(state.allAnswered)
        state = state.select("q1", "1 小时")
        assertTrue(state.allAnswered)
        state = state.commitRound()
        assertEquals(1, state.round)
        assertEquals(1, state.history.size)
        assertEquals("1 小时", state.history.first().answer)
        assertTrue(state.questions.isEmpty())
        assertTrue(state.selected.isEmpty())
    }

    @Test
    fun commitWithoutAnswersDoesNothing() {
        val state = ClarifyState(ClarifyScene.GOAL_REPLAN, questions = listOf(question()))
        assertEquals(state, state.commitRound())
    }

    @Test
    fun blankSelectionIsIgnored() {
        val state = ClarifyState(ClarifyScene.GOAL_REPLAN, questions = listOf(question()))
        assertEquals(state, state.select("q1", "   "))
    }

    @Test
    fun decisionInsufficientShowsQuestions() {
        val state = ClarifyState(ClarifyScene.GOAL_REPLAN)
            .withDecision(ClarifyDecision(false, listOf(question()), "缺信息"))
        assertFalse(state.finished)
        assertEquals(1, state.questions.size)
    }

    @Test
    fun decisionSufficientFinishes() {
        val state = ClarifyState(ClarifyScene.GOAL_REPLAN)
            .withDecision(ClarifyDecision(true, emptyList(), "够了"))
        assertTrue(state.finished)
        assertTrue(state.sufficient)
        assertTrue(state.questions.isEmpty())
    }

    @Test
    fun reachingMaxRoundsFinishes() {
        val state = ClarifyState(ClarifyScene.GOAL_REPLAN, round = 3, maxRounds = 3)
            .withDecision(ClarifyDecision(false, listOf(question()), "还想问"))
        assertTrue(state.finished)
        assertFalse(state.sufficient)
    }

    @Test
    fun emptyQuestionsFinish() {
        val state = ClarifyState(ClarifyScene.GENERAL)
            .withDecision(ClarifyDecision(false, emptyList(), "无问题"))
        assertTrue(state.finished)
    }

    @Test
    fun historyTextIsReadable() {
        val state = ClarifyState(
            ClarifyScene.GOAL_REPLAN,
            history = listOf(ClarifyAnswer("q1", "每天能投入多久？", "1 小时"))
        )
        assertTrue(state.historyText().contains("每天能投入多久"))
        assertTrue(state.historyText().contains("1 小时"))
    }
}
