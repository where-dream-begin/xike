package com.tomato.clock.domain.clarify

import com.tomato.clock.data.repository.ChatScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 v10.1：自动追问触发规则（避免打扰） */
class ClarifyTriggerTest {

    @Test
    fun todoWithoutTimeAsksForClarify() {
        assertTrue(ClarifyTrigger.shouldAsk(ClarifyScene.TODO_CREATE, "背单词"))
    }

    @Test
    fun todoWithTimeDoesNotAsk() {
        assertFalse(ClarifyTrigger.shouldAsk(ClarifyScene.TODO_CREATE, "明天上午背 50 个单词"))
        assertFalse(ClarifyTrigger.shouldAsk(ClarifyScene.TODO_CREATE, "每天复习高数 30 分钟"))
    }

    @Test
    fun longTodoDoesNotAsk() {
        val text = "把这周的课程笔记全部整理成可复习的提纲并标注易错点"
        assertFalse(ClarifyTrigger.shouldAsk(ClarifyScene.TODO_CREATE, text))
    }

    @Test
    fun subjectPlanWithoutLevelAsks() {
        assertTrue(ClarifyTrigger.shouldAsk(ClarifyScene.SUBJECT_STUDY, "怎么学线性代数"))
    }

    @Test
    fun subjectPlanWithLevelDoesNotAsk() {
        assertFalse(ClarifyTrigger.shouldAsk(ClarifyScene.SUBJECT_STUDY, "我零基础，怎么学线性代数"))
        assertFalse(ClarifyTrigger.shouldAsk(ClarifyScene.SUBJECT_STUDY, "考研数学怎么复习"))
    }

    @Test
    fun nonStudySubjectMessageDoesNotAsk() {
        assertFalse(ClarifyTrigger.shouldAsk(ClarifyScene.SUBJECT_STUDY, "帮我看看这道题错哪了"))
    }

    @Test
    fun butlerOnlyAsksForVeryShortInput() {
        assertTrue(ClarifyTrigger.shouldAsk(ClarifyScene.BUTLER_REVIEW, "累了"))
        assertFalse(ClarifyTrigger.shouldAsk(ClarifyScene.BUTLER_REVIEW, "我最近总是晚睡，想调一下作息"))
    }

    @Test
    fun skillTokensAreNeverInterrupted() {
        assertFalse(ClarifyTrigger.shouldAsk(ClarifyScene.TODO_CREATE, "/信息补全"))
        assertFalse(ClarifyTrigger.shouldAsk(ClarifyScene.GOAL_REPLAN, "重新排一下"))
    }

    @Test
    fun enrichAppendsAnswers() {
        val state = ClarifyState(
            ClarifyScene.TODO_CREATE,
            history = listOf(ClarifyAnswer("q", "截止时间是？", "三天内"))
        )
        val text = ClarifyTrigger.enrich("背单词", state)
        assertTrue(text.startsWith("背单词"))
        assertTrue(text.contains("截止时间是？"))
        assertTrue(text.contains("三天内"))
    }

    @Test
    fun enrichWithoutAnswersKeepsOriginal() {
        assertEquals("背单词", ClarifyTrigger.enrich("背单词", ClarifyState(ClarifyScene.TODO_CREATE)))
    }

    @Test
    fun sceneMappingFollowsChatScope() {
        assertEquals(ClarifyScene.TODO_CREATE, ClarifyTrigger.sceneFor(ChatScope.TODO))
        assertEquals(ClarifyScene.SUBJECT_STUDY, ClarifyTrigger.sceneFor(ChatScope.SUBJECT))
        assertEquals(ClarifyScene.GOAL_REPLAN, ClarifyTrigger.sceneFor(ChatScope.GOAL))
        assertEquals(ClarifyScene.BUTLER_REVIEW, ClarifyTrigger.sceneFor(ChatScope.USER))
    }
}
