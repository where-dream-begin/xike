package com.tomato.clock.domain.chat

import com.tomato.clock.data.db.ChatMessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.2.17：单气泡 Agent 回合分组 / 工具轨迹编解码 / 折叠思维链实时预览 */
class ChatTimelineTest {

    private fun msg(id: Long, role: Int, text: String, reasoning: String = "", trace: String = "") =
        ChatMessageEntity(
            id = id, scopeType = 0, scopeId = 0, role = role, content = text,
            compressed = false, createdAt = id, reasoning = reasoning, toolTrace = trace
        )

    @Test
    fun contiguousAssistantMessagesBecomeOneBubble() {
        val timeline = buildChatTimeline(listOf(
            msg(1, ChatRoles.USER, "r1"),
            msg(2, ChatRoles.ASSISTANT, "a1"),
            msg(3, ChatRoles.ASSISTANT, "a2"),
            msg(4, ChatRoles.ASSISTANT, "a3"),
            msg(5, ChatRoles.USER, "r2"),
            msg(6, ChatRoles.ASSISTANT, "a4")
        ))
        assertEquals(listOf("user-1", "assistant-2", "user-5", "assistant-6"), timeline.map { it.key })
        val group = timeline[1] as ChatTimelineEntry.Assistant
        assertEquals(listOf(2L, 3L, 4L), group.messages.map { it.id })
        val single = timeline[3] as ChatTimelineEntry.Assistant
        assertEquals(listOf(6L), single.messages.map { it.id })
    }

    @Test
    fun groupingKeepsUserTerminalAndDropsInvisibleAssistantPlaceholders() {
        val timeline = buildChatTimeline(listOf(
            msg(1, ChatRoles.USER, "问"),
            msg(2, ChatRoles.ASSISTANT, "看清单"),
            msg(3, ChatRoles.TOOL, "{\"status\":\"planning\"}"),
            msg(4, ChatRoles.ASSISTANT, ""),
            msg(5, ChatRoles.ASSISTANT, "最后的总结"),
            msg(6, ChatRoles.ASSISTANT, "纯思考", reasoning = "想了想"),
            msg(7, ChatRoles.ASSISTANT, "", trace = ChatToolTraces.encode(listOf(ChatToolTraceEntry("list_todos", true))))
        ))
        assertEquals(4, timeline.size)
        assertTrue(timeline[0] is ChatTimelineEntry.User)
        assertTrue(timeline[1] is ChatTimelineEntry.Assistant)
        assertTrue(timeline[2] is ChatTimelineEntry.Terminal)
        val afterTool = timeline[3] as ChatTimelineEntry.Assistant
        assertEquals(listOf(5L, 6L, 7L), afterTool.messages.map { it.id })
        assertFalse(afterTool.messages.any { it.content.isBlank() && it.reasoning.isBlank() && it.toolTrace.isBlank() })
    }

    @Test
    fun toolTraceRoundTripAndGroupedCounts() {
        val entries = listOf(
            ChatToolTraceEntry("list_todos", true),
            ChatToolTraceEntry("list_todos", true),
            ChatToolTraceEntry("add_todo", null),
            ChatToolTraceEntry("web_search", false)
        )
        val encoded = ChatToolTraces.encode(entries)
        assertEquals(entries, ChatToolTraces.decode(encoded))
        val grouped = ChatToolTraces.grouped(entries)
        assertEquals(3, grouped.size)
        assertEquals(ChatToolTraceEntry("list_todos", true) to 2, grouped[0])
        assertEquals(ChatToolTraceEntry("add_todo", null) to 1, grouped[1])
        assertEquals(ChatToolTraceEntry("web_search", false) to 1, grouped[2])
    }

    @Test
    fun invalidToolTraceDegradesToEmpty() {
        assertTrue(ChatToolTraces.decode("").isEmpty())
        assertTrue(ChatToolTraces.decode("not json").isEmpty())
        assertTrue(ChatToolTraces.decode("[{\"x\":1}]").isEmpty())
        assertTrue(ChatToolTraces.decode("{\"name\":\"x\"}").isEmpty())
    }

    @Test
    fun reasoningPreviewShowsLatestNonEmptyLineAndTail() {
        assertEquals("再核对清单。", reasoningPreview("先看目标。\n\n再核对清单。\n"))
        assertEquals("单行思考", reasoningPreview("  单行思考  "))
        assertEquals("", reasoningPreview("  \n \n"))
        val long = "这是一段非常长的实时思考内容".repeat(4)
        val preview = reasoningPreview(long, maxChars = 20)
        assertTrue(preview.startsWith("…"))
        assertEquals(20, preview.length)
        assertTrue(long.endsWith(preview.removePrefix("…")))
    }

    // ———————— 0.2.19：DSH 式工具轨迹（摘要/输入/输出）+ 旧回执折叠 ————————

    @Test
    fun richToolTraceRoundTripsAndKeepsDistinctDetails() {
        val a = ChatToolTraceEntry(
            name = "update_todo", ok = true,
            summary = "修改待办 #71：日期 2026-12-28",
            input = "{\n    \"id\": 71,\n    \"date\": \"2026-12-28\"\n}",
            output = "#71「数学卷」已更新：日期 2026-12-28"
        )
        val b = a.copy(summary = "修改待办 #72：日期 2026-12-29", output = "#72「英语卷」已更新：日期 2026-12-29")
        val encoded = ChatToolTraces.encode(listOf(a, b))
        assertEquals(listOf(a, b), ChatToolTraces.decode(encoded))
        assertTrue(a.hasDetail)
        assertFalse(ChatToolTraceEntry("list_todos", true).hasDetail)
        // 带明细的逐条记录不合并：每个工具调用都有自己的 disclosure 行
        assertEquals(2, ChatToolTraces.grouped(listOf(a, b)).size)
    }

    @Test
    fun legacyReceiptFoldsIntoPreviousTraceAndLeavesNoWallOfText() {
        val legacyTrace = ChatToolTraces.encode(listOf(
            ChatToolTraceEntry("update_todo", true),
            ChatToolTraceEntry("update_todo", true)
        ))
        val receipt = "已执行 2/2 项：\n- 成功：#71「数学卷」已更新：日期 2026-12-28\n- 成功：#72「英语卷」已更新：日期 2026-12-29"
        val source = msg(2, ChatRoles.ASSISTANT, "开始批量改日期。", trace = legacyTrace)
        val original = listOf(
            msg(1, ChatRoles.USER, "改日期"),
            source,
            msg(3, ChatRoles.ASSISTANT, receipt),
            msg(4, ChatRoles.ASSISTANT, "都改好了。")
        )
        val timeline = buildChatTimeline(original)
        assertEquals(2, timeline.size)
        val group = timeline[1] as ChatTimelineEntry.Assistant
        assertEquals(listOf(2L, 4L), group.messages.map { it.id })
        assertTrue(group.messages.none { it.content.contains("已执行 2/2 项") })
        val merged = ChatToolTraces.decode(group.messages.first().toolTrace)
        assertEquals(2, merged.size)
        assertTrue(merged.all { it.ok == true && it.hasDetail })
        assertEquals("#71「数学卷」已更新：日期 2026-12-28", merged[0].output)
        assertEquals("#72「英语卷」已更新：日期 2026-12-29", merged[1].output)
        // 纯函数不改入参实体
        assertEquals(receipt, original[2].content)
        assertEquals(legacyTrace, original[1].toolTrace)
    }

    @Test
    fun legacyReceiptWithoutTraceBecomesFoldableSyntheticToolCall() {
        val receipt = "已执行 1/2 项：\n- 成功：#71「数学卷」已更新：日期 2026-12-28\n- 失败：没找到要修改的待办"
        val timeline = buildChatTimeline(listOf(
            msg(1, ChatRoles.ASSISTANT, receipt),
            msg(2, ChatRoles.ASSISTANT, "还有一条没改成。")
        ))
        val group = timeline.single() as ChatTimelineEntry.Assistant
        assertEquals(2, group.messages.size)
        assertEquals("", group.messages[0].content)
        val synthetic = ChatToolTraces.decode(group.messages[0].toolTrace).single()
        assertEquals("工具执行", synthetic.name)
        assertEquals("已执行 1/2 项", synthetic.summary)
        assertEquals(false, synthetic.ok)
        assertTrue(synthetic.output.contains("#71"))
        assertTrue(synthetic.output.contains("失败：没找到要修改的待办"))
        assertEquals("还有一条没改成。", group.messages[1].content)
    }

    @Test
    fun legacyLeakedToolProtocolIsHiddenButOriginalEntityUntouched() {
        val raw = "已经处理。 [TOOL]{\"name\":\"delete_todo\",\"args\":{\"id\":93}}"
        val onlyProtocol = "[TOOL]{\"name\":\"get_time\",\"args\":{}}"
        val original = listOf(msg(1, ChatRoles.ASSISTANT, raw), msg(2, ChatRoles.ASSISTANT, onlyProtocol))
        val group = buildChatTimeline(original).single() as ChatTimelineEntry.Assistant
        // 只协议、没有可见文字的消息不生成空气泡；残留 JSON 不展示。
        assertEquals(1, group.messages.size)
        assertEquals("已经处理。", group.messages.single().content)
        assertFalse(group.messages.single().content.contains("[TOOL]"))
        // 纯函数不修改原始消息，回退/审计仍可按 id 找到原文。
        assertEquals(raw, original[0].content)
        assertEquals(onlyProtocol, original[1].content)
    }

    @Test
    fun malformedOrModelWrittenReceiptIsNotFolded() {
        val bad = "已执行 2/2 项：\n- 成功：只有一条"
        assertTrue(parseLegacyToolReceipt(bad) == null)
        val untouched = listOf(msg(1, ChatRoles.ASSISTANT, bad))
        assertEquals(bad, foldLegacyToolReceipts(untouched).single().content)
        // 模型自己写出的相似总结（有 token）也应保持正文，只折叠本地零 token 回执
        val receipt = "已执行 2/2 项：\n- 成功：#71「数学卷」已更新：日期 2026-12-28\n- 成功：#72「英语卷」已更新：日期 2026-12-29"
        val trace = ChatToolTraces.encode(listOf(ChatToolTraceEntry("update_todo", true), ChatToolTraceEntry("update_todo", true)))
        val timeline = buildChatTimeline(listOf(
            msg(2, ChatRoles.ASSISTANT, "改好了。", trace = trace),
            msg(3, ChatRoles.ASSISTANT, receipt).copy(completionTokens = 88)
        ))
        val group = timeline.single() as ChatTimelineEntry.Assistant
        assertEquals(2, group.messages.size)
        assertEquals(receipt, group.messages[1].content)
        assertTrue(ChatToolTraces.decode(group.messages[0].toolTrace).none { it.hasDetail })
    }
}
