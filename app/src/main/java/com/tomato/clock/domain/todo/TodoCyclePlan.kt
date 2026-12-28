package com.tomato.clock.domain.todo

import kotlin.math.ceil

/** 一条过长待办拆分出的番茄循环计划。 */
data class TodoCyclePlan(
    val totalMinutes: Int,
    val focusMinutes: Int,
    val breakMinutes: Int,
    /** 每轮专注分钟数；除了最后一段（可能更短）以外都等于 focusMinutes。 */
    val chunks: List<Int>
) {
    val rounds: Int get() = chunks.size
    val lastRoundMinutes: Int get() = chunks.lastOrNull() ?: 0
}

/**
 * 0.4.15 长待办 → 番茄循环的纯规则：总时长 170、每轮上限 50 → [50,50,50,20] 四轮。
 * 不丢一分钟：每段之和恒等于原预估时长；中间休息只发生在相邻两轮之间，最后一段结束不强塞休息。
 */
object TodoCycleSplitter {
    const val MIN_FOCUS_MINUTES = 10
    const val MAX_BREAK_MINUTES = 180
    const val MAX_ROUNDS = 24

    fun plan(totalMinutes: Int, focusMinutes: Int, breakMinutes: Int): Result<TodoCyclePlan> = runCatching {
        require(totalMinutes > 0) { "这条待办没有预估时长，无法拆解" }
        require(focusMinutes >= MIN_FOCUS_MINUTES) { "每轮专注至少 $MIN_FOCUS_MINUTES 分钟" }
        require(breakMinutes in 0..MAX_BREAK_MINUTES) { "每轮休息需在 0–$MAX_BREAK_MINUTES 分钟之间" }
        require(totalMinutes > focusMinutes) { "这条待办只有 $totalMinutes 分钟，不超过每轮 $focusMinutes 分钟，无需拆解" }
        val rounds = ceil(totalMinutes.toDouble() / focusMinutes.toDouble()).toInt()
        require(rounds <= MAX_ROUNDS) { "将拆成 $rounds 轮，超过最多 $MAX_ROUNDS 轮；请增大每轮专注时长" }
        val chunks = ArrayList<Int>(rounds)
        var left = totalMinutes
        repeat(rounds) {
            val take = minOf(focusMinutes, left)
            chunks += take
            left -= take
        }
        TodoCyclePlan(totalMinutes, focusMinutes, breakMinutes, chunks)
    }

    /** 给模型/用户看的简短摘要。 */
    fun describe(plan: TodoCyclePlan): String =
        "共 ${plan.rounds} 轮：" + plan.chunks.joinToString(" + ") + " 分钟；" +
            if (plan.breakMinutes > 0) "每轮之间休息 ${plan.breakMinutes} 分钟" else "中间不安排休息"
}

/** 0.4.22：待办列表的一行展示单元——普通待办单卡，循环组堆叠为一张卡。 */
sealed interface TodoDisplayEntry {
    val key: String

    data class Single(val item: TodoUiItem) : TodoDisplayEntry {
        override val key: String get() = "todo-${item.id}"
    }

    data class CycleGroup(
        val groupId: Long,
        val members: List<TodoUiItem>,
        /** 堆叠卡正面展示的当前轮：优先第一个未完成/进行中的轮次，全部完成时展示最后一轮。 */
        val current: TodoUiItem
    ) : TodoDisplayEntry {
        override val key: String get() = "cycle-$groupId"
    }
}

/** 循环组在待办列表里的真实进度（按实际存在的轮次统计）。 */
data class CycleGroupProgress(
    val total: Int,
    val completed: Int,
    val remaining: Int
) {
    val ratio: Float get() = if (total <= 0) 0f else (completed.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * 0.4.21 循环待办列表专属规则（纯函数，便于单测）：
 *  - 同组轮次在列表中连续展示，按轮次升序，不被其它待办穿插；
 *  - 进度按组内待办的真实状态计算，删掉某一轮后不会把已删轮次算进「还剩」；
 *  - 番茄推进时若下一轮被删/被手动完成，自动顺延到后面最近的未完成轮次。
 */
object TodoCycleRules {
    private val ROUND_SUFFIX = Regex("""\s*·\s*第\d+/\d+轮$""")

    /** 去掉循环轮次后缀，得到原始任务名。 */
    fun stripRoundSuffix(title: String): String = title.replace(ROUND_SUFFIX, "").trim().ifBlank { title }

    /** 循环组的列表排序：未完成在前，再按轮次升序。 */
    fun groupSort(items: List<TodoUiItem>): List<TodoUiItem> =
        items.sortedWith(compareBy<TodoUiItem>({ it.status == 2 }, { it.cycleIndex }, { it.id }))

    /** 把同一循环组的轮次聚拢到该组首次出现的位置，保持其它待办的原排序。 */
    fun clusterRounds(items: List<TodoUiItem>): List<TodoUiItem> {
        val out = ArrayList<TodoUiItem>(items.size)
        val emitted = HashSet<Long>()
        for (item in items) {
            val gid = item.cycleGroupId
            if (gid == null || item.cycleTotal <= 1) {
                out += item
                continue
            }
            if (!emitted.add(gid)) continue
            out += groupSort(items.filter { it.cycleGroupId == gid && it.cycleTotal > 1 })
        }
        return out
    }

    /** 统计某个循环组当前的完成/剩余轮数。 */
    fun progress(groupId: Long?, items: List<TodoUiItem>): CycleGroupProgress {
        val members = if (groupId == null) emptyList() else items.filter { it.cycleGroupId == groupId }
        val total = maxOf(members.maxOfOrNull { it.cycleTotal } ?: 0, members.size)
        val completed = members.count { it.status == 2 }
        val remaining = members.count { it.status == 0 || it.status == 1 }
        return CycleGroupProgress(total = total, completed = completed, remaining = remaining)
    }

    /** 当前轮结束后应进入的下一轮：取轮次更靠后的最近未开始待办（容忍中间轮被删除/手动完成）。 */
    fun nextPendingRound(groupId: Long?, afterIndex: Int, items: List<TodoUiItem>): TodoUiItem? {
        if (groupId == null) return null
        return items.filter {
            it.cycleGroupId == groupId && it.cycleIndex > afterIndex && it.status == 0
        }.minByOrNull { it.cycleIndex }
    }

    /**
     * 0.4.22：把排序后的待办折叠成列表展示单元——
     * 同一循环组的全部轮次合并为一个 [TodoDisplayEntry.CycleGroup]（堆叠显示），普通待办保持单条。
     */
    fun buildDisplayEntries(items: List<TodoUiItem>): List<TodoDisplayEntry> {
        val ordered = clusterRounds(items)
        val out = ArrayList<TodoDisplayEntry>(ordered.size)
        var i = 0
        while (i < ordered.size) {
            val item = ordered[i]
            val gid = item.cycleGroupId
            if (gid == null || item.cycleTotal <= 1) {
                out += TodoDisplayEntry.Single(item)
                i++
                continue
            }
            val members = ArrayList<TodoUiItem>()
            while (i < ordered.size) {
                val next = ordered[i]
                if (next.cycleGroupId != gid || next.cycleTotal <= 1) break
                members += next
                i++
            }
            val current = members.firstOrNull { it.status == 0 || it.status == 1 } ?: members.last()
            out += TodoDisplayEntry.CycleGroup(groupId = gid, members = members, current = current)
        }
        return out
    }
}
