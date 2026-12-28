package com.tomato.clock.domain.conflict

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.data.repository.TodoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ConflictViewModel(
    private val todoRepository: TodoRepository,
    private val now: () -> Long
) : ViewModel() {

    private val groups = MutableStateFlow<List<ConflictDetector.ConflictGroup>>(emptyList())
    val conflictGroups: StateFlow<List<ConflictDetector.ConflictGroup>> = groups

    /** 待办流驱动重算（含新建/修改/完成后的自动刷新） */
    fun observe(todosFlow: Flow<List<TodoConflictInput>>) {
        viewModelScope.launch {
            todosFlow.collect { todos ->
                groups.value = ConflictDetector.detect(todos)
            }
        }
    }

    /** 应用方案：逐条写回 startTimeMillis（仅与建议不同的行；002 契约既有 reschedule） */
    fun applySuggestion(group: ConflictDetector.ConflictGroup) {
        viewModelScope.launch {
            group.suggestion.forEach { suggested ->
                val original = group.todos.first { it.id == suggested.id }
                if (original.startTimeMillis != suggested.startTimeMillis) {
                    todoRepository.reschedule(suggested.id, suggested.startTimeMillis!!, now())
                }
            }
            // groups 由 todosFlow 驱动自动刷新，无需手动清空
        }
    }
}
