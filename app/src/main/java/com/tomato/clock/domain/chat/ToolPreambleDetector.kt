package com.tomato.clock.domain.chat

/**
 * 0.4.73：识别「模型说了要去查/要去讲题，但没有真正发出 [TOOL] 调用」的承诺句。
 *
 * 0.2.16 起系统靠它触发自动续写催促；旧词表只覆盖「拉取待办/清单」等少数说法，
 * 真机上模型说「我先读文档确认第10题原题」「我打开讲题页」时匹配不到，回合直接空转结束，
 * 表现为「AI 讲过一次题后，再说讲题/读资料就拉不起工具」。这里补全动词与名词表，
 * 并单独识别讲题类承诺。
 */
internal object ToolPreambleDetector {

    private const val LEAD = """(?:我先|让我|我来|接下来|下面|先|现在|马上|这就)"""

    private val VERB_THEN_NOUN = Regex(
        LEAD + """[^。！？\n]{0,30}?""" +
            """(?:拉取|拉出来|拉出|拉|获取|查询|查看|读取|读|列出|核对|检查|调取|取回|检索|查|看|找|""" +
            """打开|调出|加载|载入|解析|翻看|翻开|翻出|确认|定位)""" +
            """[^。！？\n]{0,30}?(?:待办|清单|明细|详情|细节|资料|数据|列表|记录|笔记|日程|记忆|历史|""" +
            """文档|文件|原题|题目|试卷|原文|材料|课件|附件|图片)"""
    )

    private val NOUN_THEN_VERB = Regex(
        LEAD + """[^。！？\n]{0,30}?""" +
            """(?:待办|清单|明细|详情|细节|资料|数据|列表|记录|笔记|日程|记忆|历史|""" +
            """文档|文件|原题|题目|试卷|原文|材料|课件|附件)""" +
            """[^。！？\n]{0,30}?(?:拉取|拉出来|拉出|拉|获取|查询|查看|读取|读|列出|核对|检查|调取|取回|检索|查|看|找)"""
    )

    /** 「我打开讲题页 / 我直接讲解 / 我这就开讲」——讲题承诺，但没有 teach_problem */
    private val LECTURE = Regex(
        """(?:我|先|直接|马上|现在|这就)[^。！？\n]{0,12}?""" +
            """(?:打开|进入|切到|切换到|调出|启动|调用|开)[^。！？\n]{0,12}?""" +
            """(?:讲题|讲题页|讲题视图|teach_problem|讲解视图)""" +
            """|(?:我|先|直接|马上|现在|这就)?(?:来|去)?(?:讲题|开讲|讲解这道|讲解这题|按步骤讲)"""
    )

    private val EN = Regex(
        """(?is)(?:let me|i'll|i will|i'm going to|i am going to|first,? i(?:'ll| will)?)\s+""" +
            """(?:fetch|get|list|query|check|read|look up|load|pull|retrieve|gather)\b""" +
            """[^.\n!?]{0,40}?(?:todo|list|detail|details|item|items|data|tool|tools|document|file)"""
    )

    private val INTENT_REASONING = Regex(
        """(?is)(?:let me|i'll|i will|i need to|i should|i have to|first,? i(?:'ll)?|let's)\s+""" +
            """(?:call|fetch|get|list|query|check|read|look up|load|pull|retrieve|use)\b""" +
            """[^.\n!?]{0,60}?(?:todo|list|detail|tool|schedule|memory|calendar|history)""" +
            """|(?:我先|让我|需要先|要先|应当先|先)[^。！？\n]{0,24}?""" +
            """(?:调用|查询|获取|拉取|查看|读取|列出|核对|检查|使用)[^。！？\n]{0,24}?""" +
            """(?:list_todos|teach_problem|read_document|待办|清单|明细|详情|细节|资料|数据|工具|日程|记忆|历史|""" +
            """讲题|讲题页|讲题视图|题目|原题|文档|文件)"""
    )

    private val DECLINED = Regex("""(?i)(?:don't|do not|no need|not necessary|无需|不用|不需要|不必).{0,24}(?:call|use|调用|工具|tool)""")

    fun looksLike(visible: String, reasoning: String): Boolean {
        val full = visible.trim()
        if (full.isEmpty() || full.length > 200) return false
        // 只看最后一个句子/冒号后的最后一段：避免完整续写（「先…：续写正文。」）被误判为还在承诺
        val lastSentence = full.trimEnd('。', '！', '？', '!', '?', '.', '…')
            .split(Regex("[。！？!?.：:\\n]")).lastOrNull()?.trim().orEmpty().ifEmpty { full }
        if (VERB_THEN_NOUN.containsMatchIn(lastSentence) || NOUN_THEN_VERB.containsMatchIn(lastSentence)) return true
        if (LECTURE.containsMatchIn(lastSentence)) return true
        if (EN.containsMatchIn(lastSentence)) return true
        val tail = reasoning.takeLast(400)
        if (tail.isBlank() || DECLINED.containsMatchIn(tail)) return false
        return INTENT_REASONING.containsMatchIn(tail)
    }
}
