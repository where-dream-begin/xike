package com.tomato.clock.domain.chat

import com.tomato.clock.data.db.ChatMessageEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 0.2.17：DSH/Trae 式「一个回合一个对话气泡」的展示分组。
 * - 同一个 USER 之后的连续 ASSISTANT 消息（多轮工具调用产生的多段文本/回执）合并为一个 Assistant 组；
 * - TOOL（终端工具卡）保持独立卡片；USER 保持独立气泡。
 * 纯函数，便于 JVM 单测；不改数据库顺序和 id。
 */
sealed interface ChatTimelineEntry {
    val key: String
    data class User(val message: ChatMessageEntity) : ChatTimelineEntry {
        override val key: String get() = "user-${message.id}"
    }
    data class Assistant(val messages: List<ChatMessageEntity>) : ChatTimelineEntry {
        override val key: String get() = "assistant-${messages.first().id}"
    }
    data class Terminal(val message: ChatMessageEntity) : ChatTimelineEntry {
        override val key: String get() = "terminal-${message.id}"
    }
}

/** assistant 消息是否有可展示内容：正文、思维链、工具调用轨迹任一非空 */
internal fun assistantHasVisibleContent(m: ChatMessageEntity): Boolean =
    m.content.isNotBlank() || m.reasoning.isNotBlank() || m.toolTrace.isNotBlank()

fun buildChatTimeline(messages: List<ChatMessageEntity>): List<ChatTimelineEntry> {
    val out = mutableListOf<ChatTimelineEntry>()
    var i = 0
    while (i < messages.size) {
        val m = messages[i]
        when (m.role) {
            ChatRoles.USER -> { out += ChatTimelineEntry.User(m); i++ }
            ChatRoles.TOOL -> { out += ChatTimelineEntry.Terminal(m); i++ }
            ChatRoles.ASSISTANT -> {
                val group = mutableListOf<ChatMessageEntity>()
                while (i < messages.size && messages[i].role == ChatRoles.ASSISTANT) {
                    val raw = messages[i]
                    // 0.4.14：旧版漏解析的 [TOOL] JSON 不进展示（也避免只有协议噪音的空气泡）。
                    val display = if (raw.content.isNotBlank()) raw.copy(content = ChatTools.visibleText(raw.content)) else raw
                    if (assistantHasVisibleContent(display)) group += display
                    i++
                }
                val folded = foldLegacyToolReceipts(group)
                if (folded.isNotEmpty()) out += ChatTimelineEntry.Assistant(folded)
            }
            else -> i++
        }
    }
    return out
}

/**
 * 一次工具调用记录：ok=null 表示尚未执行/等待确认；true/false 已执行。
 * 0.2.19：向 DSH 工具行靠拢——除 name/ok 外保存折叠摘要、输入 JSON、实际输出，
 * 让「工具调用结果」折叠在工具调用里；旧版只有 name/ok 的记录保持兼容（字段默认空）。
 */
data class ChatToolTraceEntry(
    val name: String,
    val ok: Boolean? = null,
    /** 折叠态一行摘要，如「修改待办 #71：日期 2026-12-28」；空 = 旧版轨迹 */
    val summary: String = "",
    /** 展开态「输入」卡片；空 = 旧版轨迹未记录参数 */
    val input: String = "",
    /** 展开态「输出」卡片：工具实际回传的结果文本（不再当独立正文气泡展示） */
    val output: String = ""
) {
    /** 是否带有 DSH 式可展开明细 */
    val hasDetail: Boolean get() = summary.isNotBlank() || input.isNotBlank() || output.isNotBlank()
}

object ChatToolTraces {
    fun encode(entries: List<ChatToolTraceEntry>): String = buildJsonArray {
        entries.forEach { e ->
            add(buildJsonObject {
                put("name", e.name)
                if (e.ok != null) put("ok", e.ok)
                if (e.summary.isNotEmpty()) put("summary", e.summary)
                if (e.input.isNotEmpty()) put("input", e.input)
                if (e.output.isNotEmpty()) put("output", e.output)
            })
        }
    }.toString()

    fun decode(raw: String): List<ChatToolTraceEntry> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            (Json.parseToJsonElement(raw) as? JsonArray).orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val name = (o["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (name.isEmpty()) null
                else ChatToolTraceEntry(
                    name = name,
                    ok = (o["ok"] as? JsonPrimitive)?.booleanOrNull,
                    summary = (o["summary"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty(),
                    input = (o["input"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty(),
                    output = (o["output"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                )
            }
        }.getOrDefault(emptyList())
    }

    /** 0.2.19：一次工具执行结果 → 可折叠的 DSH 式轨迹（摘要 / 输入 / 输出一次写全） */
    fun fromResults(results: List<ChatToolResult>): List<ChatToolTraceEntry> = results.map { r ->
        ChatToolTraceEntry(
            name = r.call.name,
            ok = r.ok,
            summary = ChatTools.traceSummary(r.call),
            input = ChatTools.traceInput(r.call),
            output = r.message
        )
    }

    /** UI 折叠摘要用：同状态同名合并 → list_todos×2 / add_todo 等（保留首次出现顺序） */
    fun grouped(entries: List<ChatToolTraceEntry>): List<Pair<ChatToolTraceEntry, Int>> {
        val counts = LinkedHashMap<ChatToolTraceEntry, Int>()
        entries.forEach { counts[it] = (counts[it] ?: 0) + 1 }
        return counts.map { it.key to it.value }
    }
}

/** 0.2.19：旧版 confirmToolPlan 落库的独立「已执行 N/N 项」回执（用于历史数据展示时折叠回工具调用） */
data class LegacyToolReceiptItem(val ok: Boolean, val message: String)

data class LegacyToolReceipt(val okCount: Int, val total: Int, val items: List<LegacyToolReceiptItem>)

/** 解析旧回执正文；格式不符（模型自己写的总结等）返回 null，不误折叠。 */
internal fun parseLegacyToolReceipt(content: String): LegacyToolReceipt? {
    val head = Regex("^已执行 (\\d+)/(\\d+) 项：\\n").find(content) ?: return null
    val okCount = head.groupValues[1].toIntOrNull() ?: return null
    val total = head.groupValues[2].toIntOrNull() ?: return null
    if (total <= 0 || okCount !in 0..total) return null
    val body = content.substring(head.range.last + 1)
    val itemRegex = Regex("(?m)^- (成功|失败)：")
    val matches = itemRegex.findAll(body).toList()
    if (matches.isEmpty() || matches.first().range.first != 0) return null
    val items = mutableListOf<LegacyToolReceiptItem>()
    matches.forEachIndexed { idx, m ->
        val start = m.range.last + 1
        val end = if (idx + 1 < matches.size) matches[idx + 1].range.first - 1 else body.length
        if (end < start) return null
        val message = body.substring(start, end).trimEnd('\n')
        if (message.isBlank()) return null
        items += LegacyToolReceiptItem(ok = m.groupValues[1] == "成功", message = message)
    }
    if (items.size != total || items.count { it.ok } != okCount) return null
    return LegacyToolReceipt(okCount, total, items)
}

/**
 * 0.2.19：把 0.2.17/0.2.18 留进历史的「已执行 N/N 项」长回执折叠进它前面的工具轨迹。
 * - 找到前面最近一条带工具轨迹的 assistant 消息，数量对得上 → 把每条 message 写进对应 trace 的 output，清空回执正文；
 * - 找不到可对应的轨迹 → 把回执本身变成一条可展开的「工具执行」轨迹，确保旧数据也不再铺成长文；
 * - 只处理 completionTokens=0、无 reasoning 的本地回执，模型自己写的总结不误伤。
 * 纯函数；不修改入参实体，只在内存中生成展示用副本。
 */
internal fun foldLegacyToolReceipts(messages: List<ChatMessageEntity>): List<ChatMessageEntity> {
    if (messages.isEmpty()) return messages
    val out = messages.toMutableList()
    for (i in out.indices) {
        val m = out[i]
        if (m.role != ChatRoles.ASSISTANT || m.content.isBlank()) continue
        if (m.reasoning.isNotBlank() || m.completionTokens != 0 || m.reasoningTokens != 0) continue
        val receipt = parseLegacyToolReceipt(m.content) ?: continue
        val prevTraceIdx = (i - 1 downTo 0).firstOrNull { j ->
            out[j].role == ChatRoles.ASSISTANT && ChatToolTraces.decode(out[j].toolTrace).isNotEmpty()
        }
        val prevEntries = prevTraceIdx?.let { ChatToolTraces.decode(out[it].toolTrace) }
        if (prevTraceIdx != null && prevEntries != null && prevEntries.size == receipt.items.size) {
            if (prevEntries.none { it.output.isNotBlank() }) {
                val merged = prevEntries.mapIndexed { idx, e ->
                    e.copy(ok = receipt.items[idx].ok, output = receipt.items[idx].message)
                }
                out[prevTraceIdx] = out[prevTraceIdx].copy(toolTrace = ChatToolTraces.encode(merged))
            }
            out[i] = m.copy(content = "")
        } else {
            val synthetic = ChatToolTraceEntry(
                name = "工具执行",
                ok = receipt.okCount == receipt.total,
                summary = "已执行 ${receipt.okCount}/${receipt.total} 项",
                output = receipt.items.joinToString("\n") {
                    (if (it.ok) "成功：" else "失败：") + it.message
                }
            )
            out[i] = m.copy(content = "", toolTrace = ChatToolTraces.encode(listOf(synthetic)))
        }
    }
    return out.filter {
        it.role != ChatRoles.ASSISTANT || it.content.isNotBlank() || it.reasoning.isNotBlank() || it.toolTrace.isNotBlank()
    }
}

/**
 * 折叠态思维链的一行实时预览：取最后一个非空行（通常就是模型此刻最新的念头），
 * 多空白折叠为单空格；超过 maxChars 时保留尾部并以省略号开头，随流式增量实时变化。
 */
fun reasoningPreview(text: String, maxChars: Int = 64): String {
    val line = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.lastOrNull() ?: return ""
    val compact = line.replace(Regex("\\s+"), " ")
    if (compact.length <= maxChars) return compact
    val keep = (maxChars - 1).coerceAtLeast(1)
    return "…" + compact.takeLast(keep)
}
