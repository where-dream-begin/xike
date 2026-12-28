package com.tomato.clock.domain.workspace

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.db.WorkspaceDocEntity
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.WorkspaceRepository
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 待办完成 → 把 todospace（用户上传资料/笔记）+ 待办级对话上下文总结成一份 Markdown，
 * 存入全局 workspace（kind=summary，带学科/完成/标签）。可由 AI 润色，失败/未配置时用本地结构化总结。
 */
class TodoWorkspaceArchiver(
    private val workspaceRepository: WorkspaceRepository,
    private val todoRepository: TodoRepository,
    private val chatRepository: ChatRepository,
    private val pomodoroRepository: PomodoroRepository,
    private val aiClient: AiClient? = null
) {
    /** 幂等：同一待办重复完成会覆盖更新旧总结（不产生重复文档） */
    suspend fun archive(todoId: Long, completedAt: Long): Long? {
        val todo = todoRepository.get(todoId) ?: return null
        val sources = workspaceRepository.getByTodo(todoId).filter { it.kind != "summary" }
        val messages = chatRepository.observeMessages(ChatScope.TODO, todoId, 200).first()
            .filter { it.role != 2 && it.content.isNotBlank() && !it.compressed }
        val sessions = pomodoroRepository.observeSessions().first().filter { it.todoId == todoId && it.completed }
        val focusedMinutes = sessions.sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()
        val tags = buildTags(todo)
        val local = buildLocalMarkdown(todo, sources, messages, focusedMinutes, tags, completedAt)
        val polished = if (aiClient?.isConfigured() == true) polishWithAi(local) else null
        val content = polished?.takeIf { it.isNotBlank() } ?: local
        return workspaceRepository.saveSummary(
            todoId = todoId,
            goalId = todo.goalId,
            subject = todo.subject.trim(),
            title = "完成总结 · ${todo.title}",
            content = content,
            tags = tags,
            now = completedAt
        )
    }

    private fun buildTags(todo: TodoEntity): String {
        val subject = todo.subject.trim().ifBlank { "未分科" }
        return listOf("学科:$subject", "待办完成", todo.title.take(24)).joinToString(",")
    }

    private fun buildLocalMarkdown(
        todo: TodoEntity,
        sources: List<WorkspaceDocEntity>,
        messages: List<com.tomato.clock.data.db.ChatMessageEntity>,
        focusedMinutes: Int,
        tags: String,
        completedAt: Long
    ): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        val sb = StringBuilder()
        sb.append("# 完成总结 · ${todo.title}\n\n")
        sb.append("- 学科：${todo.subject.ifBlank { "未分科" }}\n")
        sb.append("- 状态：已完成 · 完成于 ${fmt.format(Date(completedAt))}\n")
        sb.append("- 预计 ${todo.estimatedMinutes} 分钟 · 实际专注 $focusedMinutes 分钟 · 完成度 ${todo.progressPercent}%\n")
        sb.append("- 标签：$tags\n")
        if (todo.detail.isNotBlank()) sb.append("- 补充说明：${todo.detail.take(600)}\n")
        sb.append("\n## 对话要点\n\n")
        if (messages.isEmpty()) sb.append("（本次待办没有对话记录）\n")
        else messages.takeLast(12).forEach { m ->
            val who = if (m.role == 0) "我" else "AI"
            sb.append("- **$who**：${m.content.replace("\n", " ").take(500)}\n")
        }
        sb.append("\n## 待办空间资料（todospace）\n\n")
        if (sources.isEmpty()) sb.append("（未上传文档或照片笔记）\n")
        else sources.forEach { d ->
            sb.append("### ${d.title}\n\n")
            sb.append("- 类型：${d.kind} · 来源：${d.sourceName.ifBlank { "-" }}\n\n")
            sb.append(d.content.trim().take(3000)).append("\n\n")
        }
        sb.append("## 下一步\n\n")
        sb.append("- 本文件已存入「我的文件」知识库；可在智能管家/学科 AI 中按学科与标签检索。\n")
        return sb.toString()
    }

    private suspend fun polishWithAi(raw: String): String? {
        val client = aiClient ?: return null
        val prompt = "下面是一份已完成待办的原始记录（含 todospace 资料与待办级对话）。" +
            "请把它总结成一份简洁、结构化的中文 Markdown 知识文档，用于后续 AI 检索与用户复习。" +
            "保留关键结论、方法步骤、易错点和待跟进项；不要编造；只输出 Markdown 正文（不要代码围栏）。\n\n$raw"
        return when (val r = client.complete(ChatRequest(
            messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text(prompt))),
            maxTokens = 1200
        ))) {
            is AiResult.Success -> r.data.content
            is AiResult.Failure -> null
        }
    }
}
