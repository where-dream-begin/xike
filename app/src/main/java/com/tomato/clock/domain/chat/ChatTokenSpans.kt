package com.tomato.clock.domain.chat

enum class ChatTokenKind { REFERENCE, SKILL }

/** 一个可高亮的输入 token 范围：[start, endExclusive) */
data class ChatTokenSpan(val start: Int, val endExclusive: Int, val kind: ChatTokenKind)

private val FILE_TOKEN = Regex("@文件\\[[^\\]]+\\]\\(\\d+\\)")
private val SUBJECT_TOKEN = Regex("@学科\\[[^\\]]+\\]")

/**
 * 输入框底纹高亮范围：@ 文件 / 学科 / 待办（沿用 MentionParser 的 @[标题](id)）与已选技能 /名称。
 * 纯函数供 Compose VisualTransformation 使用；未选完的 @query / `/query` 不命中。
 */
fun findChatTokenSpans(text: String): List<ChatTokenSpan> {
    val out = mutableListOf<ChatTokenSpan>()
    FILE_TOKEN.findAll(text).forEach {
        out += ChatTokenSpan(it.range.first, it.range.last + 1, ChatTokenKind.REFERENCE)
    }
    SUBJECT_TOKEN.findAll(text).forEach {
        out += ChatTokenSpan(it.range.first, it.range.last + 1, ChatTokenKind.REFERENCE)
    }
    MentionParser.PATTERN.findAll(text).forEach {
        out += ChatTokenSpan(it.range.first, it.range.last + 1, ChatTokenKind.REFERENCE)
    }
    ChatSkills.findSkillTokens(text).forEach { (range, _) ->
        out += ChatTokenSpan(range.first, range.last + 1, ChatTokenKind.SKILL)
    }
    return out.sortedBy { it.start }
}
