package com.tomato.clock.domain.conflict

/**
 * 冲突检测（需求 #10；000 §1.4 范围=仅待办间）：
 * 区间定义 [startTimeMillis, startTimeMillis + estimatedMinutes*60000)；endTime 用 estimatedMinutes 估算。
 * 仅检测未完成待办（status 0/1）；startTimeMillis=null 的待办不参与。
 * 017 §3.4 落盘硬性要求：输入为 domain 投影 TodoConflictInput（ui 禁 import data.db 实体）。
 */

/** 冲突检测输入投影（由 TodoUiItem 内联映射，字段见 017 §3.4） */
data class TodoConflictInput(
    val id: Long,
    val title: String,
    val priority: Int,
    val estimatedMinutes: Int,
    val startTimeMillis: Long?,
    val status: Int
)

object ConflictDetector {

    data class ConflictGroup(
        val todos: List<TodoConflictInput>,      // 组内互斥的待办（≥2），按 startTimeMillis 升序
        val suggestion: List<TodoConflictInput>  // 顺延方案（同 id，startTimeMillis 已重排）
    )

    fun endAt(todo: TodoConflictInput): Long =
        todo.startTimeMillis!! + todo.estimatedMinutes * 60_000L

    /** 重叠判定：区间 [aS,aE) 与 [bS,bE) 相交（端点相接不算重叠） */
    fun overlaps(a: TodoConflictInput, b: TodoConflictInput): Boolean {
        val aS = a.startTimeMillis ?: return false
        val bS = b.startTimeMillis ?: return false
        return aS < endAt(b) && bS < endAt(a)
    }

    /** 检测全部冲突组（分组：重叠连通分量；无重叠返回空列表） */
    fun detect(todos: List<TodoConflictInput>): List<ConflictGroup> {
        val active = todos.filter { (it.status == 0 || it.status == 1) && it.startTimeMillis != null }
            .sortedBy { it.startTimeMillis }
        val groups = mutableListOf<ConflictGroup>()
        val used = mutableSetOf<Long>()
        active.forEach { seed ->
            if (seed.id in used) return@forEach
            val cluster = mutableListOf(seed)
            used.add(seed.id)
            var grew = true
            while (grew) {
                grew = false
                active.forEach { candidate ->
                    if (candidate.id in used) return@forEach
                    if (cluster.any { overlaps(it, candidate) }) {
                        cluster.add(candidate); used.add(candidate.id); grew = true
                    }
                }
            }
            val sorted = cluster.sortedBy { it.startTimeMillis }
            if (sorted.size >= 2) {
                groups.add(ConflictGroup(todos = sorted, suggestion = suggest(sorted)))
            }
        }
        return groups
    }

    /**
     * 顺延方案（000 §1.4：按优先级与截止时间给出方案）：
     * 1) 优先级 1 优先保持原时间；同级中 startTimeMillis 早者保持；
     * 2) 其余按 (priority 升序, 原 startTimeMillis 升序) 排队，依次贴排：
     *    newStart = max(原 startTimeMillis, 前一个的 newEnd)；无缝隙则紧贴。
     */
    fun suggest(group: List<TodoConflictInput>): List<TodoConflictInput> {
        if (group.size < 2) return group
        val keeper = group.minWithOrNull(compareBy({ it.priority }, { it.startTimeMillis })) ?: return group
        val rest = group.filter { it.id != keeper.id }
            .sortedWith(compareBy({ it.priority }, { it.startTimeMillis }))
        val out = mutableListOf(keeper)
        var cursorEnd = endAt(keeper)
        rest.forEach { todo ->
            val originalStart = todo.startTimeMillis!!
            val newStart = maxOf(originalStart, cursorEnd)
            val shifted = todo.copy(startTimeMillis = newStart)
            out.add(shifted)
            cursorEnd = newStart + todo.estimatedMinutes * 60_000L
        }
        return out.sortedBy { it.startTimeMillis!! }
    }
}
