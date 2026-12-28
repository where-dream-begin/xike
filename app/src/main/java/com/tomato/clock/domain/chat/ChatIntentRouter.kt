package com.tomato.clock.domain.chat

/** 0.4.6：统一意图路由——把「用户明说的讲题/播客请求」直接从聊天分派到对应 AI 工具视图。 */
sealed interface ChatIntent {
    data class Lecture(val question: String) : ChatIntent
    data class Podcast(val topic: String) : ChatIntent
}

object ChatIntentRouter {
    private val LECTURE_WORDS = Regex("讲题|讲一讲这道|讲一下这道|讲讲这道|讲解一下|讲解这道|这道题怎么做|这题怎么做|这道题怎么解|这题怎么解|帮我讲解|帮我讲|详细讲解|给我讲讲")
    private val PODCAST_VERBS = Regex("生成|做一|做期|做成|来做|来一|来点|听一|听听|录一|转成|变成|讲成|输出|整一|要一")

    /** 解析用户原话：/学习播客 token 优先，其次自然语言；不属于这两种返回 null 交给模型自己判断。 */
    fun detect(raw: String): ChatIntent? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        ChatSkills.lectureIntent(text)?.let { return ChatIntent.Lecture(it) }
        ChatSkills.podcastIntent(text)?.let { return ChatIntent.Podcast(it) }
        // 明确选了别的 / 技能（如 /拆解任务）时，不让句子里的「讲一下这道题」抢走意图
        if (ChatSkills.findSkillTokens(text).isNotEmpty()) return null
        naturalLecture(text)?.let { return ChatIntent.Lecture(it) }
        naturalPodcast(text)?.let { return ChatIntent.Podcast(it) }
        return null
    }

    /** 明确说「讲题 / 这题怎么做 / 帮我讲讲这道题」时自动进入 AI 讲题，不需要用户自己打 /AI 讲题。 */
    fun naturalLecture(text: String): String? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 1600) return null
        val bare = t.replace(Regex("[\\s，。！？!?；;：:/]"), "")
        if (bare in setOf("讲题", "AI讲题", "讲一下题", "帮我讲题", "我要讲题", "开始讲题")) return ""
        if (t.length < 3) return null
        if (!LECTURE_WORDS.containsMatchIn(t)) return null
        if (!Regex("题").containsMatchIn(t)) return null
        return t
    }

    /** 用户说「生成播客 / 做一期播客 / 听播客 / 把这段内容做成播客」时触发学习播客工具。 */
    fun naturalPodcast(text: String): String? {
        val t = text.trim()
        if (t.length < 2 || t.length > 600) return null
        if (!t.contains("播客")) return null
        if (t.replace(Regex("[\\s，。！？!?；;：:]"), "") in setOf("播客", "学习播客", "AI播客", "来一期播客", "生成播客", "听播客")) return ""
        if (PODCAST_VERBS.containsMatchIn(t)) return t
        return null
    }
}
