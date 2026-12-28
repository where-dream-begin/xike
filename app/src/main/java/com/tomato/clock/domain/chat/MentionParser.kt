package com.tomato.clock.domain.chat

/** 021 §3.3：@[标题](id) 提及解析（纯函数） */
object MentionParser {
    val PATTERN = Regex("@\\[([^\\]]*)\\]\\((\\d+)\\)")

    /** @return (id,title) 列表（去重保序）+ 去除提及后的正文（空白折叠、去首尾） */
    fun parse(text: String): Pair<List<Pair<Long, String>>, String> {
        val mentions = LinkedHashMap<Long, String>()
        for (m in PATTERN.findAll(text)) {
            val id = m.groupValues[2].toLongOrNull() ?: continue
            if (!mentions.containsKey(id)) mentions[id] = m.groupValues[1]
        }
        val rest = PATTERN.replace(text, " ").replace(Regex("\\s+"), " ").trim()
        return mentions.map { it.key to it.value } to rest
    }

    fun render(title: String, id: Long): String = "@[$title]($id)"
}