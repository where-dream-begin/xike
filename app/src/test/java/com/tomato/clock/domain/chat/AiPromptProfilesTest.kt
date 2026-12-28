package com.tomato.clock.domain.chat

import com.tomato.clock.ai.AiTaskProfile
import com.tomato.clock.ai.ChatRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27 0.2.7 模型识别 + 缓存友好的提示词分层 */
class AiPromptProfilesTest {

    @Test
    fun familyOf_recognizesMimoAndDeepSeek() {
        assertEquals(ModelFamily.MIMO, AiPromptProfiles.familyOf("mimo-flash"))
        assertEquals(ModelFamily.MIMO, AiPromptProfiles.familyOf("MiMo-7B-Flash"))
        assertEquals(ModelFamily.MIMO, AiPromptProfiles.familyOf("xiaomi/mimo-vl"))
        assertEquals(ModelFamily.DEEPSEEK, AiPromptProfiles.familyOf("deepseek/deepseek-v4-flash"))
        assertEquals(ModelFamily.DEEPSEEK, AiPromptProfiles.familyOf("DeepSeek-R1"))
        assertEquals(ModelFamily.GENERIC, AiPromptProfiles.familyOf("gpt-4o-mini"))
        assertEquals(ModelFamily.GENERIC, AiPromptProfiles.familyOf(""))
    }

    @Test
    fun staticPrefix_isStableAndCarriesFamilyStrategy() {
        val role = "智能管家对话（可索引全应用知识库）"
        val mimo1 = AiPromptProfiles.staticPrefix(role, ModelFamily.MIMO)
        val mimo2 = AiPromptProfiles.staticPrefix(role, ModelFamily.MIMO)
        // 同一角色 + 同一家族逐字一致 → 可命中前缀缓存
        assertEquals(mimo1, mimo2)
        assertTrue(mimo1.contains("MiMo"))
        assertTrue(mimo1.contains("工具调用协议"))
        assertTrue(mimo1.contains("分层权限"))

        val deepseek = AiPromptProfiles.staticPrefix(role, ModelFamily.DEEPSEEK)
        assertTrue(deepseek.contains("DeepSeek"))
        assertNotEquals(mimo1, deepseek)
        // 不同角色也各自稳定
        assertEquals(
            AiPromptProfiles.staticPrefix("待办级对话", ModelFamily.MIMO),
            AiPromptProfiles.staticPrefix("待办级对话", ModelFamily.MIMO)
        )
    }

    @Test
    fun compose_putsStaticPrefixFirstThenDynamicData() {
        val role = "智能管家对话（可索引全应用知识库）"
        val facts = "今天是 2026-12-27，有 3 条待办。"
        val prompt = AiPromptProfiles.compose(role, ModelFamily.DEEPSEEK, facts, """{"summary":"x"}""")
        assertTrue(prompt.startsWith(AiPromptProfiles.staticPrefix(role, ModelFamily.DEEPSEEK)))
        val staticEnd = AiPromptProfiles.staticPrefix(role, ModelFamily.DEEPSEEK).length
        assertTrue(prompt.indexOf(facts) > staticEnd)
        assertTrue(prompt.contains("历史压缩态"))
        // 动态数据不进静态前缀
        assertTrue(!AiPromptProfiles.staticPrefix(role, ModelFamily.DEEPSEEK).contains(facts))
    }

    @Test
    fun chatRequest_defaultsToAutoProfile() {
        val req = ChatRequest(messages = emptyList())
        assertEquals(AiTaskProfile.AUTO, req.profile)
        assertEquals(AiTaskProfile.REASONING, req.copy(profile = AiTaskProfile.REASONING).profile)
    }
}
