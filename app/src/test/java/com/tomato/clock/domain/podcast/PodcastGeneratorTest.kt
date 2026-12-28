package com.tomato.clock.domain.podcast

import com.tomato.clock.ai.AiResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastGeneratorTest {

    private fun obj(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun parseScriptKeepsChaptersAndDropsShortNoise() {
        val r = PodcastGenerator.parseScript(obj("""
            {"title":"今天的导数","summary":"两句话简介","chapters":[
              {"title":"开场","text":"今天我们从导数开始，把今天最难的切线问题讲清楚，然后给你三个可执行的小动作。"},
              {"title":"噪音","text":"太短"},
              {"title":"","text":"资料里说导数表示瞬时变化率，做题时先看题目要求的是平均变化率还是瞬时变化率，再选择对应的公式。"}
            ]}
        """.trimIndent()), 123L) as AiResult.Success
        val s = r.data
        assertEquals("今天的导数", s.title)
        assertEquals(2, s.chapters.size)
        assertEquals("第 3 段", s.chapters[1].title)
        assertEquals(123L, s.generatedAt)
        assertTrue(s.estimatedMinutes >= 1)
    }

    @Test
    fun parseScriptRejectsEmptyOrGarbage() {
        assertTrue(PodcastGenerator.parseScript(obj("{\"chapters\":[]}"), 1L) is AiResult.Failure.Parse)
        assertTrue(PodcastGenerator.parseScript(obj("{}"), 1L) is AiResult.Failure.Parse)
    }
}
