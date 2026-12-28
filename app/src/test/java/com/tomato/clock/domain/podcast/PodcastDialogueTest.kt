package com.tomato.clock.domain.podcast

import com.tomato.clock.ai.AiResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastDialogueTest {
    private fun obj(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test fun parsesTwoHostDialogueLinesAndKeepsSpeakerRoles() {
        val r = PodcastGenerator.parseScript(obj("""
            {"title":"双人聊导数","summary":"女男对谈","chapters":[
              {"title":"开场","lines":[
                {"speaker":"女","text":"欢迎来到今天的学习播客，我们一小时把导数最重要的一件事聊明白。"},
                {"speaker":"男","text":"我来先问一句：切线斜率和瞬时变化率到底是不是同一个东西呢？"}
              ]},
              {"title":"例子","lines":["女：先看函数图像，再想想割线逼近切线的过程。","男：所以导数的几何意义就是这点切线的斜率。"]}
            ]}
        """.trimIndent()), 99L) as AiResult.Success
        val s = r.data
        assertTrue(s.isDialogue)
        assertEquals(2, s.chapters.size)
        assertEquals(PodcastSpeakerRole.FEMALE, s.chapters[0].lines[0].speaker)
        assertEquals(PodcastSpeakerRole.MALE, s.chapters[0].lines[1].speaker)
        assertEquals(PodcastSpeakerRole.FEMALE, s.chapters[1].lines[0].speaker)
        assertEquals(PodcastSpeakerRole.MALE, s.chapters[1].lines[1].speaker)
        assertTrue(s.totalChars > 80)
        assertTrue(s.estimatedMinutes >= 1)
    }

    @Test fun legacyMonologueStillParsesAsSingleFemaleLine() {
        val r = PodcastGenerator.parseScript(obj("""
            {"title":"旧稿","chapters":[{"title":"一段","text":"这是一段旧版播客独白文字稿，长度超过二十个字，用于验证向后兼容。"},{"title":"二段","text":"这是第二段旧版播客独白文字稿，同样用于验证旧数据向后兼容不会被丢弃。"}]}
        """.trimIndent()), 1L) as AiResult.Success
        assertFalse(r.data.isDialogue)
        assertEquals(1, r.data.chapters[0].dialogue().size)
        assertEquals(PodcastSpeakerRole.FEMALE, r.data.chapters[0].dialogue()[0].speaker)
        assertEquals(2, r.data.chapters.size)
    }

    @Test fun speakerAliasesMapToMaleAndFemale() {
        assertEquals(PodcastSpeakerRole.FEMALE, PodcastSpeakerRole.parse("女声"))
        assertEquals(PodcastSpeakerRole.MALE, PodcastSpeakerRole.parse("男声"))
        assertEquals(PodcastSpeakerRole.FEMALE, PodcastSpeakerRole.parse("female"))
        assertEquals(PodcastSpeakerRole.MALE, PodcastSpeakerRole.parse("主持人B"))
    }
}
