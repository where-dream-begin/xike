package com.tomato.clock.domain.chat

import com.tomato.clock.data.repository.ChatScope

enum class ChatTriggerKind { AT, SLASH }

/** 输入框末尾的 @ / 触发片段：start = 触发字符在原文中的下标，query = 之后的过滤词 */
data class ChatTrigger(val kind: ChatTriggerKind, val query: String, val start: Int)

private val TRIGGER_REGEX = Regex("(^|[\\s，。！？；：、])([@/])([^\\s@/]*)$")

/** 与 DSH/Trae 相同：只有在行首或空白/中文标点之后、且位于文本末尾的 @ / 才弹选择器 */
fun detectChatTrigger(text: String): ChatTrigger? {
    // 部分中文输入法会在 / 后自动补空格：先裁尾空白再判断（start 仍指向原文下标）
    val m = TRIGGER_REGEX.find(text.trimEnd()) ?: return null
    val mark = m.groupValues[2]
    val query = m.groupValues[3]
    // 已经是选完插入的 token（用户删掉尾随空格时）不要再弹选择器
    if (query.startsWith("[") || query.startsWith("文件[") || query.startsWith("学科[")) return null
    if (mark == "/" && ChatSkills.isCompleteToken(query)) return null
    return ChatTrigger(
        kind = if (mark == "@") ChatTriggerKind.AT else ChatTriggerKind.SLASH,
        query = query,
        start = m.groups[2]!!.range.first
    )
}

/** 用选中的 token / 指令替换掉末尾的 @query 或 /query（含其后空白），保留前面的正文 */
fun replaceChatTrigger(text: String, trigger: ChatTrigger, replacement: String): String =
    text.substring(0, trigger.start.coerceIn(0, text.length)) + replacement

enum class ChatSkillAction { INSERT_PROMPT, OPEN_COMMAND_DECK, OPEN_LECTURE, OPEN_PODCAST }

data class ChatSkill(
    val id: String,
    val glyph: String,
    val title: String,
    val hint: String,
    val prompt: String,
    val scopes: Set<Int>,
    val action: ChatSkillAction = ChatSkillAction.INSERT_PROMPT
)

/**
 * / 技能菜单：选择后在输入框里留下可高亮的 `/技能名` token（可补充文字后发送），
 * 发送时 INSERT_PROMPT 技能的 prompt 展开；`/终端命令` 则由对话页拦截，交给 Termux AI 规划/确认/执行。
 * 技能只负责组织指令，不绕过各层级 AI 的上下文权限。
 */
object ChatSkills {
    private val ALL = setOf(ChatScope.USER, ChatScope.GOAL, ChatScope.SUBJECT, ChatScope.TODO)
    private val NOT_TODO = setOf(ChatScope.USER, ChatScope.GOAL, ChatScope.SUBJECT)

    val all: List<ChatSkill> = listOf(
        ChatSkill(
            id = "plan", glyph = "划", title = "今日规划",
            hint = "按今天的状态安排学习顺序与时间块",
            prompt = "请根据我今天的待办、专注记录和作息情况，帮我排出接下来这段时间的学习顺序与时间块，并说明理由。",
            scopes = NOT_TODO
        ),
        ChatSkill(
            id = "decompose", glyph = "拆", title = "拆解任务",
            hint = "把当前任务拆成 3–5 个能马上开始的小步骤",
            prompt = "请把当前要推进的任务拆成 3–5 个可以马上开始的小步骤，并给每一步写上预计用时和完成标准。",
            scopes = ALL
        ),
        ChatSkill(
            id = "explain", glyph = "讲", title = "费曼讲解",
            hint = "用大白话把一个难点讲清楚",
            prompt = "请用费曼学习法把当前最重要的知识点讲清楚：先用大白话解释，再举一个例子，最后指出一个常见误区。",
            scopes = ALL
        ),
        // 0.3.0：AI 讲题技能——选中后发送即打开讲题页（不把题目当普通聊天发出去）
        ChatSkill(
            id = "lecture", glyph = "题", title = "AI 讲题",
            hint = "拍题或输入题目：读题 → 规范题 → 联网检索 → 备课 → 动画+语音讲解",
            prompt = "",
            scopes = ALL,
            action = ChatSkillAction.OPEN_LECTURE
        ),
        // 0.4.6：学习播客技能——由 AI 工具调用，读取当前对话与所在 space 的上下文
        ChatSkill(
            id = "podcast", glyph = "播", title = "学习播客",
            hint = "把当前对话与 space 的资料做成一男一女对谈播客",
            prompt = "",
            scopes = ALL,
            action = ChatSkillAction.OPEN_PODCAST
        ),
        ChatSkill(
            id = "quiz", glyph = "测", title = "出题自测",
            hint = "就当前资料出 3 道自测题并附答案",
            prompt = "请根据当前上下文里的资料出 3 道由浅入深的自测题。先只列题目，最后再统一给出答案与解析。",
            scopes = ALL
        ),
        ChatSkill(
            id = "outline", glyph = "纲", title = "知识大纲",
            hint = "把资料与笔记整理成可复习的提纲",
            prompt = "请把当前相关的资料与笔记整理成一份结构化知识大纲，标出重点、易错点，以及我还需要补的地方。",
            scopes = ALL
        ),
        ChatSkill(
            id = "review", glyph = "盘", title = "学习复盘",
            hint = "回顾进展、薄弱点和下一步重点",
            prompt = "请复盘当前范围内的学习情况：已经推进了什么、薄弱点在哪里、下一步最该做什么？",
            scopes = ALL
        ),
        ChatSkill(
            id = "clarify", glyph = "问", title = "信息补全",
            hint = "信息不全时先主动反问关键问题（A-D 选项 + E 其他），补齐后再继续",
            prompt = com.tomato.clock.domain.clarify.ClarifyEngine.protocol() +
                "请先列出你还需要确认的信息并提问，等我回答后再继续。",
            scopes = ALL
        ),
        ChatSkill(
            id = "command", glyph = ">_", title = "终端命令",
            hint = "告诉 AI 用 Termux 完成任务：打开应用、提醒喝水等，先分级、确认后执行",
            prompt = "",
            scopes = setOf(ChatScope.USER),
            action = ChatSkillAction.OPEN_COMMAND_DECK
        )
    )

    fun forScope(scopeType: Int): List<ChatSkill> = all.filter { scopeType in it.scopes }

    fun filtered(scopeType: Int, query: String): List<ChatSkill> {
        val q = query.trim()
        if (q.isEmpty()) return forScope(scopeType)
        return forScope(scopeType).filter {
            it.title.contains(q, ignoreCase = true) ||
                it.hint.contains(q, ignoreCase = true) ||
                it.id.contains(q, ignoreCase = true)
        }
    }

    /** 选择器插入输入框的紧凑 token：/技能名（显示只显示名称，发送时展开） */
    fun tokenFor(skill: ChatSkill): String = "/" + skill.title

    /** 输入框里 / 后面的完整文本是否已经是某个技能 token（不再重复弹选择器） */
    fun isCompleteToken(queryAfterSlash: String): Boolean = TOKEN_ALIASES.containsKey("/" + queryAfterSlash)

    private val TOKEN_ALIASES: Map<String, ChatSkill> by lazy {
        val m = LinkedHashMap<String, ChatSkill>()
        all.forEach { skill ->
            m["/" + skill.title] = skill
            m["/" + skill.id] = skill
        }
        m
    }

    /** 只匹配完整技能 token：前面不是 ASCII 字母数字/下划线，按最长别名优先 */
    private val TOKEN_REGEX: Regex by lazy {
        val alts = TOKEN_ALIASES.keys.sortedByDescending { it.length }.joinToString("|") {
            Regex.escape(it.removePrefix("/"))
        }
        Regex("(?<![A-Za-z0-9_])/(?:$alts)")
    }

    /** 输入框中所有已选技能 token 及其范围（高亮用） */
    fun findSkillTokens(text: String): List<Pair<IntRange, ChatSkill>> =
        TOKEN_REGEX.findAll(text).mapNotNull { m -> TOKEN_ALIASES[m.value]?.let { m.range to it } }.toList()

    /**
     * 发送前展开 /技能 token → prompt：仅展开当前 scope 可用且 prompt 非空的技能。
     * `/终端命令` 不展开（由对话页拦截进 Termux 流程）。连续正文保持原样。
     */
    fun expandSkillTokens(text: String, scopeType: Int): String {
        if (text.isEmpty()) return text
        return TOKEN_REGEX.replace(text) { m ->
            val skill = TOKEN_ALIASES[m.value]
            if (skill != null && skill.action == ChatSkillAction.INSERT_PROMPT &&
                scopeType in skill.scopes && skill.prompt.isNotBlank()
            ) skill.prompt else m.value
        }
    }

    /** 输入含 `/终端命令` token 时返回去掉 token 后的任务描述（可为空串）；否则 null。仅 USER scope 应调用。 */
    fun commandIntent(text: String): String? {
        if (findSkillTokens(text).none { it.second.id == "command" }) return null
        return TOKEN_REGEX.replace(text) { m ->
            if (TOKEN_ALIASES[m.value]?.id == "command") " " else m.value
        }.replace(Regex("\\s+"), " ").trim()
    }

    /**
     * 0.3.0：输入含 `/AI 讲题` 技能 token 时返回去掉 token 后的问题文本（可为空串）；否则 null。
     * 选中这个技能发送后直接进入 AI 讲题页；问题文本非空时自动开始读题流程。
     */
    fun lectureIntent(text: String): String? {
        if (findSkillTokens(text).none { it.second.id == "lecture" }) return null
        return TOKEN_REGEX.replace(text) { m ->
            if (TOKEN_ALIASES[m.value]?.id == "lecture") " " else m.value
        }.replace(Regex("\\s+"), " ").trim()
    }

    /** 0.4.6：输入含 `/学习播客` 技能 token 时返回去掉 token 后的主题文本（可为空串）；否则 null。 */
    fun podcastIntent(text: String): String? {
        if (findSkillTokens(text).none { it.second.id == "podcast" }) return null
        return TOKEN_REGEX.replace(text) { m ->
            if (TOKEN_ALIASES[m.value]?.id == "podcast") " " else m.value
        }.replace(Regex("\\s+"), " ").trim()
    }
}