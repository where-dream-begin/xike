package com.tomato.clock.domain.analyze

import com.tomato.clock.data.repository.TodoRepository

/**
 * 025 §3.2 计划调整执行器（仅在用户确认后调用；拒绝=不调用/丢弃，不落库）。
 * - kind=0 改期：todoRepository.reschedule(todoId, newStartAt)
 * - kind=1 拆分：原待办保持 status=0，新建子待办 parentId=todoId、goalId=原待办 goalId、estimatedMinutes=subMinutes
 */
class AdjustmentExecutor(private val todoRepository: TodoRepository) {

    suspend fun apply(items: List<PlanAdjustment>, now: Long): List<Boolean> = items.map { applyOne(it, now) }

    private suspend fun applyOne(a: PlanAdjustment, now: Long): Boolean {
        val todo = todoRepository.get(a.todoId) ?: return false
        return when (a.kind) {
            0 -> {
                val at = a.newStartAt ?: return false
                todoRepository.reschedule(todo.id, at, now)
                true
            }
            1 -> {
                val titles = a.subTitles.map { it.trim() }.filter { it.isNotEmpty() }
                if (titles.isEmpty()) return false
                val minutes = titles.indices.map { i -> (a.subMinutes.getOrNull(i) ?: 25).coerceIn(5, 120) }
                titles.forEachIndexed { i, title ->
                    todoRepository.addSubTodo(
                        parentId = todo.id,
                        goalId = todo.goalId,
                        title = title.take(40),
                        estimatedMinutes = minutes[i],
                        now = now
                    )
                }
                true
            }
            else -> false
        }
    }
}
