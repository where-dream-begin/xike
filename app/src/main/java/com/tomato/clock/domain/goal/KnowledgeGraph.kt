package com.tomato.clock.domain.goal

/**
 * 2026-12-27 v9 知识点依赖图（纯函数，可单测）：
 * 分层拆解只在 AI 那一次输出里隐含了「先变量后函数」的顺序，重排时会被打乱。
 * 这里把前置依赖持久化为硬约束：前置知识点尚未完成时，依赖它的任务不会排到前面。
 */
object KnowledgeGraph {

    /** 解析 CSV 形式的前置 id（脏数据自动忽略） */
    fun parsePrerequisites(csv: String): List<Long> =
        csv.split(',', '，', ';', ' ')
            .mapNotNull { it.trim().toLongOrNull() }
            .filter { it > 0 }
            .distinct()

    /** 序列化为 CSV（空列表 → 空串） */
    fun toCsv(ids: List<Long>): String = ids.filter { it > 0 }.distinct().joinToString(",")

    /**
     * 稳定拓扑排序：只对 [ids] 这一批（剩余未完成的知识点）排序，
     * 前置不在本批内（已完成 / 已删除）视为满足。
     * 若存在环，剩余项按原始顺序追加，绝不丢项。
     */
    fun orderByPrerequisites(
        ids: List<Long>,
        prerequisites: Map<Long, List<Long>>
    ): List<Long> {
        val remaining = ids.distinct().toMutableList()
        val placed = mutableListOf<Long>()
        while (remaining.isNotEmpty()) {
            val remainingSet = remaining.toSet()
            val next = remaining.firstOrNull { id ->
                prerequisites[id].orEmpty().none { it in remainingSet }
            } ?: break
            placed += next
            remaining.remove(next)
        }
        placed += remaining
        return placed
    }

    /**
     * 按知识点依赖给待办排序：
     * 每个待办取它所关联知识点中最靠前的位置作为排序键，未关联的排最后。
     * 同键保持传入顺序（[todoIds] 通常已按薄弱程度排过序）。
     */
    fun orderTodos(
        todoIds: List<Long>,
        links: Map<Long, List<Long>>,
        prerequisites: Map<Long, List<Long>>
    ): List<Long> {
        val linked = links.values.flatten().distinct()
        if (linked.isEmpty()) return todoIds
        val ordered = orderByPrerequisites(linked, prerequisites)
        val position = ordered.withIndex().associate { (i, id) -> id to i }
        return todoIds.sortedWith(
            compareBy { id ->
                links[id].orEmpty().mapNotNull { position[it] }.minOrNull() ?: Int.MAX_VALUE
            }
        )
    }
}
