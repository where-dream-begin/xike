package com.tomato.clock.domain.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.15：模型把工具参数写成畸形 <{...} 时不能泄漏到最终回复或流式气泡。 */
class ChatMalformedToolDisplayTest {
    private val broken = "明白，问题在单次时长——确实太重。先确认你要的粒度，我再批量改：" +
        "<{\"questions\":[{\"question\":\"单次学习块希望压到多长？\",\"options\":[{\"label\":\"50 分钟一块\"}]}]}" +
        "}]}]}]}_EXTRA_ — 实际按下方 JSON："

    @Test
    fun malformedQuestionsPayloadIsRemovedFromPersistedVisibleText() {
        val visible = ChatTools.visibleText(broken)
        assertEquals("明白，问题在单次时长——确实太重。先确认你要的粒度，我再批量改：", visible)
        assertFalse(visible.contains("questions"))
        assertFalse(visible.contains("_EXTRA_"))
    }

    @Test
    fun partialMalformedPayloadStaysHiddenWhileStreaming() {
        val prefix = "明白，先确认："
        assertEquals(prefix, ChatTools.streamingText(prefix + "<"))
        assertEquals(prefix, ChatTools.streamingText(prefix + "<{\"ques"))
        assertEquals(prefix, ChatTools.streamingText(prefix + "<{\"questions\":[{\"question\":\"多长\""))
        val partly = ChatTools.streamingText("我先查一下清单\n[TOOL]{\"name\":\"list_todos\"").trim()
        assertEquals("我先查一下清单", partly)
        val xmlPartly = ChatTools.streamingText("我先查一下清单\n<tool_cl").trim()
        assertEquals("我先查一下清单", xmlPartly)
    }

    @Test
    fun legitimateProseAndNormalToolCallStillParse() {
        val raw = "我先查一下。 [TOOL]{\"name\":\"list_todos\",\"args\":{\"status\":\"active\"}}"
        val (visible, calls) = ChatTools.parse(raw)
        assertEquals("我先查一下。", visible)
        assertEquals("list_todos", calls.single().name)
        assertEquals("1 < 2 是正确的不等式。", ChatTools.visibleText("1 < 2 是正确的不等式。"))
        assertTrue(ChatTools.streamingText("正在计算 1 < 2，结果正确").contains("结果正确"))
    }
}
