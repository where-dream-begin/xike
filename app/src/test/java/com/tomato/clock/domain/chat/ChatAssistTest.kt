package com.tomato.clock.domain.chat

import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.db.WorkspaceDocEntity
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.ui.screens.chat.buildAtPickerGroups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** @ / 触发、引用 token、层级别可见域、/ 技能清单的纯函数测试 */
class ChatAssistTest {

    @Test
    fun atAndSlashTriggersDetectOnlyAtEndAfterBoundary() {
        assertEquals(ChatTrigger(ChatTriggerKind.AT, "高数", 3), detectChatTrigger("看看 @高数"))
        assertEquals(ChatTrigger(ChatTriggerKind.SLASH, "复", 2), detectChatTrigger("带 /复"))
        assertEquals(ChatTrigger(ChatTriggerKind.AT, "开头", 0), detectChatTrigger("@开头"))
        assertEquals(ChatTrigger(ChatTriggerKind.AT, "文件", 2), detectChatTrigger("看，@文件"))
        assertNull(detectChatTrigger("a@b.com"))
        assertNull(detectChatTrigger("普通的一句话"))
        // 部分中文输入法在 / 后自动补空格，仍应触发技能选择；替换时把尾空白一并去掉
        assertEquals(ChatTrigger(ChatTriggerKind.SLASH, "", 0), detectChatTrigger("/ "))
        assertEquals(ChatTrigger(ChatTriggerKind.AT, "高数", 3), detectChatTrigger("看看 @高数  "))
        // 选完插入的 token 不能再弹选择器
        assertNull(detectChatTrigger("@文件[高数笔记](3)"))
        assertNull(detectChatTrigger("@学科[高等数学]"))
        assertNull(detectChatTrigger("@[复习](3)"))
    }

    @Test
    fun replaceTriggerReplacesOnlyTrailingToken() {
        val text = "帮我看看 @高数"
        val trigger = detectChatTrigger(text)!!
        val out = replaceChatTrigger(text, trigger, ChatReferences.fileToken("高数笔记", 12)) + " "
        assertEquals("帮我看看 @文件[高数笔记](12) ", out)
        assertNull(detectChatTrigger(out))
        val slash = detectChatTrigger("请 /复盘")!!
        assertEquals("请 你复盘一下", replaceChatTrigger("请 /复盘", slash, "你复盘一下"))
        val spaced = detectChatTrigger("请 / ")!!
        assertEquals("请 你复盘一下", replaceChatTrigger("请 / ", spaced, "你复盘一下"))
    }

    @Test
    fun referencesParseFilesSubjectsAndKeepLegacyTodoMentions() {
        val raw = "看 @文件[高数笔记](12) 和 @文件[高数笔记](12) 和 @学科[高等数学] @学科[高等数学] @[复习](3)"
        val refs = ChatReferences.parse(raw)
        assertEquals(listOf(ChatFileReference(12, "高数笔记")), refs.files)
        assertEquals(listOf("高等数学"), refs.subjects)
        assertEquals(listOf(3L to "复习"), MentionParser.parse(raw).first)
    }

    @Test
    fun referenceTokensRoundTripAndSanitizeBrackets() {
        val file = ChatReferences.fileToken("错题[一]", 42)
        val subject = ChatReferences.subjectToken("高数")
        assertEquals(listOf(ChatFileReference(42, "错题［一］")), ChatReferences.parse(file).files)
        assertEquals(listOf("高数"), ChatReferences.parse(subject).subjects)
        assertEquals(listOf(7L to "任务［A］"), MentionParser.parse(ChatReferences.todoToken("任务[A]", 7)).first)
    }

    @Test
    fun butlerAtPickerExposesBudgetAiOnlyInUserScope() {
        val groups = buildAtPickerGroups(ChatScope.USER, 0L, "", emptyList(), emptyList(), "")
        assertTrue(groups.any { g -> g.rows.any { it.token == ChatReferences.BUDGET_AI_TOKEN } })
        assertTrue(buildAtPickerGroups(ChatScope.TODO, 1L, "", emptyList(), emptyList(), "")
            .none { g -> g.rows.any { it.token == ChatReferences.BUDGET_AI_TOKEN } })
        assertTrue(ChatReferences.parse("@预算AI 本月还剩多少钱").budgetAi)
    }

    @Test
    fun slashSkillsAreScopedAndFilterable() {
        assertTrue(ChatSkills.forScope(ChatScope.USER).any { it.id == "command" })
        assertFalse(ChatSkills.forScope(ChatScope.TODO).any { it.id == "command" })
        assertFalse(ChatSkills.forScope(ChatScope.TODO).any { it.id == "plan" })
        assertTrue(ChatSkills.forScope(ChatScope.GOAL).any { it.id == "plan" })
        assertEquals(listOf("review"), ChatSkills.filtered(ChatScope.TODO, "复盘").map { it.id })
        assertTrue(ChatSkills.all.filter { it.action == ChatSkillAction.INSERT_PROMPT }.all { it.prompt.isNotBlank() })
        assertEquals(ChatSkillAction.OPEN_COMMAND_DECK, ChatSkills.all.first { it.id == "command" }.action)
    }

    @Test
    fun skillTokenIsCompactAndCompleteTokenDoesNotRetrigger() {
        val skill = ChatSkills.all.first { it.id == "decompose" }
        assertEquals("/拆解任务", ChatSkills.tokenFor(skill))
        assertNull(detectChatTrigger(ChatSkills.tokenFor(skill) + " "))
        assertEquals(ChatTrigger(ChatTriggerKind.SLASH, "拆", 0), detectChatTrigger("/拆"))
        assertFalse(ChatSkills.isCompleteToken("拆"))
        assertTrue(ChatSkills.isCompleteToken("拆解任务"))
    }

    @Test
    fun slashSkillTokenExpandsOnlyForCurrentScope() {
        val prompt = ChatSkills.all.first { it.id == "decompose" }.prompt
        assertEquals(prompt, ChatSkills.expandSkillTokens("/拆解任务", ChatScope.USER))
        assertEquals(prompt + " 高数练习", ChatSkills.expandSkillTokens("/拆解任务 高数练习", ChatScope.USER))
        assertEquals("普通的一句话", ChatSkills.expandSkillTokens("普通的一句话", ChatScope.USER))
        // 其它 scope 不可用（/今日规划 不在 TODO）不能靠手打 token 绕过
        assertEquals("/今日规划", ChatSkills.expandSkillTokens("/今日规划", ChatScope.TODO))
        // /终端命令 不展开：由对话页拦截交给 Termux AI 规划
        assertEquals("/终端命令", ChatSkills.expandSkillTokens("/终端命令", ChatScope.USER))
    }

    @Test
    fun lectureSkillOpensLectureIntentAndStripsToken() {
        val lecture = ChatSkills.all.first { it.id == "lecture" }
        assertEquals(ChatSkillAction.OPEN_LECTURE, lecture.action)
        assertEquals("/AI 讲题", ChatSkills.tokenFor(lecture))
        assertTrue(ChatSkills.forScope(ChatScope.USER).any { it.id == "lecture" })
        assertTrue(ChatSkills.forScope(ChatScope.TODO).any { it.id == "lecture" })
        assertEquals("", ChatSkills.lectureIntent("/AI 讲题"))
        assertEquals(
            "求函数 f(x)=x^2-4x+3 的最小值",
            ChatSkills.lectureIntent("/AI 讲题  求函数 f(x)=x^2-4x+3 的最小值")
        )
        assertNull(ChatSkills.lectureIntent("帮我讲这道题"))
        assertNull(ChatSkills.lectureIntent("/拆解任务 讲一下这道题"))
        // 讲题技能不展开成提示词，发送后由 ChatViewModel 打开讲题页
        assertEquals("/AI 讲题", ChatSkills.expandSkillTokens("/AI 讲题", ChatScope.USER))
    }

    @Test
    fun commandIntentStripsTermuxSkillTokenAndKeepsTask() {
        assertEquals("打开微信提醒喝水", ChatSkills.commandIntent("/终端命令 打开微信提醒喝水"))
        assertEquals("打开微信 提醒喝水", ChatSkills.commandIntent("/终端命令 打开微信 提醒喝水"))
        assertEquals("", ChatSkills.commandIntent("/终端命令"))
        assertNull(ChatSkills.commandIntent("打开微信提醒喝水"))
        assertNull(ChatSkills.commandIntent("/拆解任务 打开微信"))
    }

    @Test
    fun tokenSpansHighlightOnlyCompleteAtAndSlashTokens() {
        val text = "@文件[高数笔记](12) 和 @学科[高等数学] @[复习](3) /拆解任务 还有 /terminal"
        val spans = findChatTokenSpans(text)
        assertEquals(4, spans.size)
        assertEquals(listOf(ChatTokenKind.REFERENCE, ChatTokenKind.REFERENCE, ChatTokenKind.REFERENCE, ChatTokenKind.SKILL), spans.map { it.kind })
        assertEquals("@文件[高数笔记](12)", text.substring(spans[0].start, spans[0].endExclusive))
        assertEquals("@学科[高等数学]", text.substring(spans[1].start, spans[1].endExclusive))
        assertEquals("@[复习](3)", text.substring(spans[2].start, spans[2].endExclusive))
        assertEquals("/拆解任务", text.substring(spans[3].start, spans[3].endExclusive))
        assertTrue(findChatTokenSpans("看看 @高数 /拆 和 /terminal").isEmpty())
    }

    private fun todo(id: Long, title: String, subject: String, goalId: Long?, status: Int = 0) = TodoEntity(
        id = id, title = title, subject = subject, detail = "", priority = 2, estimatedMinutes = 25,
        startTime = null, status = status, aiGenerated = false, sortWeight = 0.0,
        createdAt = 1L, updatedAt = 1L, completedAt = null, goalId = goalId
    )

    private fun doc(id: Long, title: String, subject: String, todoId: Long?, goalId: Long?) = WorkspaceDocEntity(
        id = id, kind = "summary", todoId = todoId, goalId = goalId, subject = subject,
        title = title, content = "内容", tags = "学科:$subject", sourceName = "",
        createdAt = 1L, updatedAt = 1L
    )

    @Test
    fun refScopeFiltersTodosDocsAndSubjectsByLevel() {
        val todos = listOf(
            todo(1, "线代复习", "数学", goalId = 10),
            todo(2, "阅读", "英语", goalId = 10),
            todo(3, "数学作业", "数学", goalId = 20),
            todo(4, "无科任务", "", goalId = null)
        )
        val docs = listOf(
            doc(100, "数学总结", "数学", todoId = 1, goalId = 10),
            doc(101, "英语笔记", "英语", todoId = 2, goalId = 10),
            doc(102, "另一目标数学", "数学", todoId = 3, goalId = 20),
            doc(103, "全局数学资料", "数学", todoId = null, goalId = null)
        )

        assertEquals(listOf(1L), ChatRefScope.accessibleTodos(ChatScope.TODO, 1, "数学", todos).map { it.id })
        assertEquals(listOf(100L), ChatRefScope.accessibleDocs(ChatScope.TODO, 1, "数学", docs, todos).map { it.id })
        assertEquals(listOf("数学"), ChatRefScope.accessibleSubjects(ChatScope.TODO, 1, "数学", docs, todos))

        assertEquals(listOf(1L, 2L), ChatRefScope.accessibleTodos(ChatScope.GOAL, 10, "", todos).map { it.id })
        assertEquals(listOf(100L, 101L), ChatRefScope.accessibleDocs(ChatScope.GOAL, 10, "", docs, todos).map { it.id })
        assertEquals(setOf("数学", "英语"), ChatRefScope.accessibleSubjects(ChatScope.GOAL, 10, "", docs, todos).toSet())

        assertEquals(listOf(1L, 3L), ChatRefScope.accessibleTodos(ChatScope.SUBJECT, 0, "数学", todos).map { it.id })
        assertEquals(setOf(100L, 102L, 103L), ChatRefScope.accessibleDocs(ChatScope.SUBJECT, 0, "数学", docs, todos).map { it.id }.toSet())

        assertEquals(4, ChatRefScope.accessibleTodos(ChatScope.USER, 0, "", todos).size)
        assertEquals(4, ChatRefScope.accessibleDocs(ChatScope.USER, 0, "", docs, todos).size)
        assertEquals(setOf("数学", "英语"), ChatRefScope.accessibleSubjects(ChatScope.USER, 0, "", docs, todos).toSet())
    }
}
