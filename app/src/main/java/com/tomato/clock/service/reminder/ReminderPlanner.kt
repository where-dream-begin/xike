package com.tomato.clock.service.reminder

import com.tomato.clock.data.db.TodoEntity

/** 0.4.6：把待办元数据换算成原定提醒——每项只靠纯函数推导，便于单测。 */
enum class ReminderKind { START, DEADLINE }

data class TodoReminder(
    val todoId: Long,
    val title: String,
    val triggerAt: Long,
    val kind: ReminderKind
)

object ReminderPlanner {
    fun plan(todos: List<TodoEntity>, now: Long): List<TodoReminder> {
        val out = ArrayList<TodoReminder>()
        todos.asSequence().filter { it.status == 0 || it.status == 1 }.forEach { t ->
            if (t.startReminder) {
                val st = t.startTime
                if (st != null && st > now) out += TodoReminder(t.id, t.title, st, ReminderKind.START)
            }
            val deadline = t.deadlineAt
            if (deadline != null && deadline > now) out += TodoReminder(t.id, t.title, deadline, ReminderKind.DEADLINE)
        }
        return out
    }
}
