package com.tomato.clock.domain.chat

/** @ 引用的两类新对象：文件（workspace docs）与学科。待办沿用 MentionParser 的 @[标题](id)。 */
data class ChatFileReference(val id: Long, val title: String)

data class ChatReferencesResult(
    val files: List<ChatFileReference>,
    val subjects: List<String>,
    /** 0.4.6：智能管家里 @预算AI 引入预算 AI 的完整月度预算上下文 */
    val budgetAi: Boolean = false
)

/**
 * 用户在输入框里用 @ 选择的引用 token：
 * - 文件：@文件[标题](docId)
 * - 学科：@学科[学科名]
 * - 待办：@[标题](todoId)（沿用 021 MentionParser，不改旧格式）
 * token 在发送时解析，facts 由 ChatViewModel 按当前对话层级过滤后注入。
 */
object ChatReferences {
    private val FILE_PATTERN = Regex("@文件\\[([^\\]]+)\\]\\((\\d+)\\)")
    private val SUBJECT_PATTERN = Regex("@学科\\[([^\\]]+)\\]")

    fun parse(text: String): ChatReferencesResult {
        val files = LinkedHashMap<Long, String>()
        for (m in FILE_PATTERN.findAll(text)) {
            val id = m.groupValues[2].toLongOrNull() ?: continue
            if (!files.containsKey(id)) files[id] = m.groupValues[1]
        }
        val subjects = LinkedHashSet<String>()
        for (m in SUBJECT_PATTERN.findAll(text)) {
            val name = m.groupValues[1].trim()
            if (name.isNotEmpty()) subjects += name
        }
        return ChatReferencesResult(
            files.map { ChatFileReference(it.key, it.value) }, subjects.toList(),
            budgetAi = text.contains(BUDGET_AI_TOKEN)
        )
    }

    const val BUDGET_AI_TOKEN = "@预算AI"

    fun fileToken(title: String, id: Long): String = "@文件[${label(title)}]($id)"
    fun subjectToken(name: String): String = "@学科[${label(name)}]"
    fun todoToken(title: String, id: Long): String = "@[${label(title)}]($id)"

    /** token 内不能出现半角方括号 / 换行，避免破坏解析 */
    private fun label(raw: String): String = raw.replace("[", "［").replace("]", "］").replace("\n", " ").trim()
}
