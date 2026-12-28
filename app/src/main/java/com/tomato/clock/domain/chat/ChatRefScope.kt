package com.tomato.clock.domain.chat

import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.db.WorkspaceDocEntity
import com.tomato.clock.data.repository.ChatScope

/**
 * @ 引用与上下文分级的同一套可见域规则（纯函数，UI 选择器与 ContextAssembler 都必须过这一关）：
 * 待办 AI = 当前待办 + 它的 todospace；学科 AI = 本学科待办 + subjectspace；
 * 目标 AI = 目标下待办 + 关联文档；智能管家 = 全应用。
 */
object ChatRefScope {
    fun normSubject(raw: String): String = raw.trim().ifBlank { "未分学科" }

    fun accessibleTodos(scopeType: Int, scopeId: Long, subjectName: String, allTodos: List<TodoEntity>): List<TodoEntity> =
        when (scopeType) {
            ChatScope.TODO -> allTodos.filter { it.id == scopeId }
            ChatScope.BUDGET -> emptyList()
            ChatScope.GOAL -> allTodos.filter { it.goalId == scopeId }
            ChatScope.SUBJECT -> allTodos.filter { normSubject(it.subject) == normSubject(subjectName) }
            else -> allTodos
        }

    fun accessibleDocs(
        scopeType: Int, scopeId: Long, subjectName: String,
        allDocs: List<WorkspaceDocEntity>, allTodos: List<TodoEntity>
    ): List<WorkspaceDocEntity> {
        val todoIds = accessibleTodos(scopeType, scopeId, subjectName, allTodos).map { it.id }.toSet()
        return when (scopeType) {
            ChatScope.TODO -> allDocs.filter { it.todoId == scopeId }
            ChatScope.BUDGET -> emptyList()
            ChatScope.GOAL -> allDocs.filter { it.goalId == scopeId || it.todoId in todoIds }
            ChatScope.SUBJECT -> allDocs.filter {
                it.todoId in todoIds || normSubject(it.subject) == normSubject(subjectName)
            }
            else -> allDocs
        }
    }

    fun accessibleSubjects(
        scopeType: Int, scopeId: Long, subjectName: String,
        allDocs: List<WorkspaceDocEntity>, allTodos: List<TodoEntity>
    ): List<String> {
        val raw = when (scopeType) {
            ChatScope.TODO -> listOfNotNull(allTodos.firstOrNull { it.id == scopeId }?.subject)
            ChatScope.SUBJECT -> listOf(normSubject(subjectName))
            ChatScope.BUDGET -> emptyList()
            else -> {
                val todos = if (scopeType == ChatScope.GOAL) allTodos.filter { it.goalId == scopeId } else allTodos
                val docs = accessibleDocs(scopeType, scopeId, subjectName, allDocs, allTodos)
                todos.map { it.subject } + docs.map { it.subject }
            }
        }
        return raw.map { it.trim() }
            .filter { it.isNotEmpty() && it != "未分学科" }
            .distinct()
            .sorted()
    }
}
