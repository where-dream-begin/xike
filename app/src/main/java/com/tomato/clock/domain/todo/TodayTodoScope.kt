package com.tomato.clock.domain.todo

import com.tomato.clock.data.db.TodoEntity
import java.time.Instant
import java.time.ZoneId

/**
 * 「今日待办」的统一口径（待办页今日 tab 与严格模式解锁共用）：
 * - 正在进行中的任务（可能昨天开始但延续至今）算今日；
 * - startTime 落在今天的任务算今日；
 * - 没有排时间的任务，若创建于今天，也算今日（快速添加后能直接在今日清单看到）。
 */
object TodayTodoScope {
    const val DAY_MS = 86_400_000L

    fun dayRange(now: Long, zone: ZoneId = ZoneId.systemDefault()): LongRange {
        val start = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .atStartOfDay(zone).toInstant().toEpochMilli()
        return start until (start + DAY_MS)
    }

    fun isToday(todo: TodoEntity, range: LongRange): Boolean {
        return isToday(todo.status, todo.startTime, todo.createdAt, range)
    }

    fun isToday(status: Int, startTime: Long?, createdAt: Long, range: LongRange): Boolean {
        if (status == 1) return true
        return if (startTime != null) startTime in range else createdAt in range
    }

    fun filter(todos: List<TodoEntity>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<TodoEntity> {
        val range = dayRange(now, zone)
        return todos.filter { isToday(it, range) }
    }
}
