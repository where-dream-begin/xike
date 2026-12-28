package com.tomato.clock.domain.strict

import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.domain.todo.TodayTodoScope

/**
 * 0.4.4 严格模式的解锁判定（纯函数，便于单测）。
 *
 * 口径（用户反馈修正）：只看「今日待办」——与待办页的今日清单相同；
 * 今天之前的遗留待办不拦人。今日待办全部为已完成/已取消/已过期即可解锁；
 * 待办与进行中 continue 计入，仍未清空则保持锁定。
 */
object StrictModeGate {

    const val STATUS_PENDING = 0
    const val STATUS_DOING = 1
    const val STATUS_DONE = 2
    const val STATUS_CANCELLED = 3
    const val STATUS_EXPIRED = 4

    /** 今天还欠着的待办（口径见 [TodayTodoScope]） */
    fun pending(todos: List<TodoEntity>, now: Long = System.currentTimeMillis()): List<TodoEntity> {
        val range = TodayTodoScope.dayRange(now)
        return todos.filter {
            (it.status == STATUS_PENDING || it.status == STATUS_DOING) && TodayTodoScope.isToday(it, range)
        }
    }

    /** 今日待办清空 → 解锁（往期遗留不再拦截） */
    fun isUnlocked(todos: List<TodoEntity>, now: Long = System.currentTimeMillis()): Boolean = pending(todos, now).isEmpty()

    /** 首页 / 设置卡片上的一句话说明 */
    fun summary(todos: List<TodoEntity>, now: Long = System.currentTimeMillis()): String {
        val pending = pending(todos, now)
        return when {
            pending.isEmpty() -> "今日待办已全部完成，严格模式不会拦住你"
            pending.size == 1 -> "今日还剩 1 条未完成：" + pending.first().title.take(16)
            else -> "今日还剩 " + pending.size + " 条待办未完成"
        }
    }
}
