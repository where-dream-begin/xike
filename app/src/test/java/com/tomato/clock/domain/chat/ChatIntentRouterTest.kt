package com.tomato.clock.domain.chat

import com.tomato.clock.data.repository.ChatScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatIntentRouterTest {
    @Test fun slashPodcastTokenIsRecognizedAndStripsTopic() {
        assertEquals("聊聊导数", ChatSkills.podcastIntent("/学习播客 聊聊导数"))
        assertNull(ChatSkills.podcastIntent("今天天气"))
        assertEquals(ChatIntent.Podcast(""), ChatIntentRouter.detect("/学习播客"))
        assertTrue(ChatSkills.forScope(ChatScope.TODO).any { it.id == "podcast" })
    }

    @Test fun naturalLectureRequestAutoRoutesWithoutSlash() {
        assertEquals(ChatIntent.Lecture("帮我讲这道题"), ChatIntentRouter.detect("帮我讲这道题"))
        assertEquals(ChatIntent.Lecture("这题怎么做"), ChatIntentRouter.detect("这题怎么做"))
        assertEquals(ChatIntent.Lecture(""), ChatIntentRouter.detect("讲题"))
        // 现在的自然语言也能触发；旧 lectureIntent（只认 slash token）语义不变
        assertNull(ChatSkills.lectureIntent("帮我讲这道题"))
        assertTrue(ChatIntentRouter.detect("这道题怎么做") is ChatIntent.Lecture)
    }

    @Test fun naturalPodcastRequestAutoRoutes() {
        assertTrue(ChatIntentRouter.detect("生成播客") is ChatIntent.Podcast)
        assertTrue(ChatIntentRouter.detect("把这段资料做成播客吧") is ChatIntent.Podcast)
        assertEquals(ChatIntent.Podcast(""), ChatIntentRouter.detect("生成播客"))
        assertTrue(ChatIntentRouter.detect("/学习播客 积分") is ChatIntent.Podcast)
    }

    @Test fun unrelatedChatAndOtherSkillAreNotHijacked() {
        assertNull(ChatIntentRouter.detect("今天不想学习，想休息一下"))
        assertNull(ChatIntentRouter.detect("我昨天听了一个挺有意思的节目"))
        assertNull(ChatIntentRouter.detect("这个播客真好玩"))
        // 明确选择 /拆解任务 时，句子里的讲题字眼不再抢走该技能
        assertNull(ChatIntentRouter.detect("/拆解任务 讲一下这道题"))
    }

    @Test fun budgetAiReferenceTokenParses() {
        assertTrue(ChatReferences.parse("@预算AI 这个月花得怎么样").budgetAi)
        assertEquals(false, ChatReferences.parse("这个月花得怎么样").budgetAi)
    }
}
