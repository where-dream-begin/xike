package com.tomato.clock.domain.goal

import java.util.Calendar

/** 0.4.6：目标 AI 在生成每日计划后，把用户的学习习惯时间落到待办上。 */
object GoalHabitSchedule {
    const val DEADLINE_HOUR = 21

    /** "HH:mm" / "H:mm" / "HH：mm" → 当天第几分钟；非法返回 null。 */
    fun parseClock(text: String): Int? {
        val m = Regex("^(\\d{1,2})[:：](\\d{2})$").find(text.trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || min !in 0..59) return null
        return h * 60 + min
    }

    fun formatClock(minuteOfDay: Int): String {
        val m = minuteOfDay.coerceIn(0, 23 * 60 + 59)
        return "%02d:%02d".format(m / 60, m % 60)
    }

    /** 校验时段是否可用；返回可展示的错误文案，null = 合法。 */
    fun validate(hasHabit: Boolean, startMinute: Int, endMinute: Int, dailyMinutes: Int): String? {
        if (!hasHabit) return null
        if (startMinute !in 0 until 24 * 60 || endMinute !in 0 until 24 * 60) return "时间格式应为 HH:mm"
        if (endMinute <= startMinute) return "结束时间要晚于开始时间（同一日内）"
        if (endMinute - startMinute < dailyMinutes) {
            return "每日可投入 ${dailyMinutes} 分钟，超过了你选的 ${endMinute - startMinute} 分钟学习时段"
        }
        return null
    }

    /**
     * 有习惯时间：同一天的任务从 startMinute 起顺排（最晚到 endMinute），startTime 即开始提醒。
     * 无习惯时间：保持原本的分日顺序（to-do 归到那一日），startReminder=false，deadlineAt=当天21:00。
     */
    fun apply(draft: GoalPlanDraft, hasHabit: Boolean, startMinute: Int, endMinute: Int, now: Long): GoalPlanDraft {
        if (draft.todos.isEmpty()) return draft
        val out = draft.todos.toMutableList()
        val byDay = draft.todos.withIndex().groupBy { it.value.dayOffset }.toSortedMap()
        for ((day, items) in byDay) {
            val ordered = items.sortedWith(compareBy({ it.value.startAt ?: Long.MAX_VALUE }, { it.index }))
            val first = ordered.first().value
            val dayBase = startOfDay(first.startAt ?: (startOfDay(now) + day * DAY_MS))
            if (hasHabit) {
                var cursor = dayBase + startMinute * 60_000L
                ordered.forEach { (index, t) ->
                    out[index] = t.copy(startAt = cursor, deadlineAt = null, startReminder = true)
                    cursor += t.estimatedMinutes * 60_000L
                }
            } else {
                val deadline = dayBase + DEADLINE_HOUR * 3_600_000L
                ordered.forEach { (index, t) ->
                    out[index] = t.copy(
                        startAt = t.startAt ?: dayBase,
                        deadlineAt = deadline,
                        startReminder = false
                    )
                }
            }
        }
        return draft.copy(todos = out)
    }

    private const val DAY_MS = 86_400_000L

    private fun startOfDay(millis: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = millis
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }
}
