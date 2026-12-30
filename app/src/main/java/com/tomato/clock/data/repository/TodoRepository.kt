package com.tomato.clock.data.repository

import androidx.room.withTransaction
import com.tomato.clock.data.db.*
import com.tomato.clock.domain.todo.TodoCyclePlan
import com.tomato.clock.domain.todo.TodoCycleRules
import com.tomato.clock.domain.todo.TodoCycleSplitter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** 0.4.15：把一条过长待办拆成多轮番茄循环的结果。 */
data class TodoCycleSplitResult(
    val ok: Boolean,
    val message: String,
    /** 第 1 轮沿用原待办 id，后面为新建短待办 id。 */
    val ids: List<Long> = emptyList(),
    val plan: TodoCyclePlan? = null
)

interface TodoRepository {
    fun observeTodos(): Flow<List<TodoEntity>>
    suspend fun get(id: Long): TodoEntity?
    suspend fun getByStatus(status: Int): List<TodoEntity>
    /** 020 授权追加：按宏观目标读取子待办树 */
    suspend fun getByGoal(goalId: Long): List<TodoEntity>
    /** 021 授权追加：对话确认的新待办（目标对话内自动带 goalId） */
    suspend fun addFromChat(title: String, estimatedMinutes: Int, startTime: Long?, goalId: Long?, now: Long): Long
    /** 021 授权追加：进度评估写入 progressPercent（0-100 钳制） */
    suspend fun setProgress(id: Long, percent: Int, now: Long)
    /** 025 授权追加：计划调整「拆分」建子待办（parentId=todoId、goalId=原待办 goalId） */
    suspend fun addSubTodo(parentId: Long, goalId: Long?, title: String, estimatedMinutes: Int, now: Long): Long
    suspend fun getByCompletedRange(dayStart: Long, dayEnd: Long): List<TodoEntity>
    suspend fun add(title: String, subject: String, detail: String, priority: Int,
                    estimatedMinutes: Int, startTime: Long?, aiGenerated: Boolean,
                    sortWeight: Double, now: Long): Long
    suspend fun changeStatus(id: Long, status: Int, now: Long)
    suspend fun reschedule(id: Long, newStartTime: Long, now: Long)

    /** 2026-12-27 v10：重排生成的目标待办（带 goalId，可选父任务）；默认 0 便于既有测试替身 */
    suspend fun addGoalTodo(
        goalId: Long,
        title: String,
        detail: String,
        minutes: Int,
        startTime: Long?,
        priority: Int,
        now: Long
    ): Long = 0L
    /** 2026-12-27：每日总结负反馈修正预估时长（分钟钳制 5..480） */
    suspend fun adjustMinutes(id: Long, minutes: Int, now: Long)
    suspend fun setSortWeight(id: Long, sortWeight: Double, now: Long)
    suspend fun remove(id: Long)
    suspend fun expireOverdue(now: Long): Int

    /** 2026-12-27 0.2.6：对话工具改标题（默认空实现，便于既有测试替身） */
    suspend fun rename(id: Long, title: String, now: Long) {}

    /**
     * 0.4.15：把一条过长待办替换成 N 轮短待办（第 1 轮复用原 id，其余新建），保留学科/目标/优先级。
     * 默认失败，旧测试替身无需实现；真实仓储在一个 Room 事务里写入。
     */
    suspend fun splitIntoCycles(todoId: Long, focusMinutes: Int, breakMinutes: Int, now: Long): TodoCycleSplitResult =
        TodoCycleSplitResult(false, "当前待办存储不支持番茄循环拆解")

    /** 0.4.21：删除整个循环组；默认实现兼容旧测试替身。 */
    suspend fun removeCycle(groupId: Long) {
        observeTodos().first().filter { it.cycleGroupId == groupId }.forEach { remove(it.id) }
    }
}

class TodoRepositoryImpl(
    private val dao: TodoDao,
    /** 生产环境传数据库以启用事务；旧单测只传 dao 仍可工作。 */
    private val database: AppDatabase? = null
) : TodoRepository {

    override fun observeTodos(): Flow<List<TodoEntity>> = dao.observeAll()

    override suspend fun get(id: Long): TodoEntity? = dao.getById(id)

    override suspend fun getByStatus(status: Int): List<TodoEntity> = dao.getByStatus(status)

    override suspend fun getByGoal(goalId: Long): List<TodoEntity> = dao.getByGoal(goalId)

    override suspend fun addFromChat(
        title: String, estimatedMinutes: Int, startTime: Long?, goalId: Long?, now: Long
    ): Long = dao.insert(
        TodoEntity(
            title = title, subject = "", detail = "", priority = 2,
            estimatedMinutes = estimatedMinutes, startTime = startTime,
            status = 0, aiGenerated = false, sortWeight = 0.0,
            createdAt = now, updatedAt = now, completedAt = null,
            goalId = goalId, parentId = null, progressPercent = 0
        )
    )

    override suspend fun setProgress(id: Long, percent: Int, now: Long) =
        dao.updateProgress(id, percent.coerceIn(0, 100), now)

    override suspend fun addSubTodo(parentId: Long, goalId: Long?, title: String, estimatedMinutes: Int, now: Long): Long =
        dao.insert(
            TodoEntity(
                title = title, subject = "", detail = "", priority = 2,
                estimatedMinutes = estimatedMinutes, startTime = null,
                status = 0, aiGenerated = false, sortWeight = 0.0,
                createdAt = now, updatedAt = now, completedAt = null,
                goalId = goalId, parentId = parentId, progressPercent = 0
            )
        )

    override suspend fun getByCompletedRange(dayStart: Long, dayEnd: Long): List<TodoEntity> =
        dao.getByCompletedRange(dayStart, dayEnd)

    override suspend fun add(title: String, subject: String, detail: String, priority: Int,
                             estimatedMinutes: Int, startTime: Long?, aiGenerated: Boolean,
                             sortWeight: Double, now: Long): Long =
        dao.insert(
            TodoEntity(
                title = title, subject = subject, detail = detail, priority = priority,
                estimatedMinutes = estimatedMinutes, startTime = startTime,
                aiGenerated = aiGenerated, sortWeight = sortWeight,
                status = 0, createdAt = now, updatedAt = now, completedAt = null
            )
        )

    override suspend fun changeStatus(id: Long, status: Int, now: Long) {
        dao.updateStatus(id, status, completedAt = if (status == 2) now else null, updatedAt = now)
    }

    override suspend fun reschedule(id: Long, newStartTime: Long, now: Long) {
        val entity = dao.getById(id) ?: return
        dao.update(entity.copy(startTime = newStartTime, updatedAt = now))
    }

    override suspend fun addGoalTodo(
        goalId: Long,
        title: String,
        detail: String,
        minutes: Int,
        startTime: Long?,
        priority: Int,
        now: Long
    ): Long = dao.insert(
        TodoEntity(
            title = title.take(50), subject = "", detail = detail.take(120), priority = priority.coerceIn(1, 3),
            estimatedMinutes = minutes.coerceIn(5, 240), startTime = startTime,
            status = 0, aiGenerated = true, sortWeight = 0.0,
            createdAt = now, updatedAt = now, completedAt = null,
            goalId = goalId, parentId = null, progressPercent = 0
        )
    )

    override suspend fun adjustMinutes(id: Long, minutes: Int, now: Long) {
        dao.updateEstimatedMinutes(id, minutes.coerceIn(5, 480), now)
    }

    override suspend fun setSortWeight(id: Long, sortWeight: Double, now: Long) {
        val entity = dao.getById(id) ?: return
        dao.update(entity.copy(sortWeight = sortWeight, updatedAt = now))
    }

    override suspend fun splitIntoCycles(
        todoId: Long, focusMinutes: Int, breakMinutes: Int, now: Long
    ): TodoCycleSplitResult {
        val original = dao.getById(todoId)
            ?: return TodoCycleSplitResult(false, "没找到要拆解的待办 #$todoId")
        if (original.status != 0) return TodoCycleSplitResult(false, "只能拆解未开始的待办（这条当前不是待办状态）")
        if (original.cycleTotal > 0 || original.cycleGroupId != null) {
            return TodoCycleSplitResult(false, "这条待办已经属于循环任务，不能重复拆解")
        }
        val plan = TodoCycleSplitter.plan(original.estimatedMinutes, focusMinutes, breakMinutes)
            .getOrElse { return TodoCycleSplitResult(false, it.message ?: "无法拆解这条待办") }
        val rounds = plan.rounds
        val base = original.title.trim().ifBlank { "未命名待办" }
        fun titleFor(i: Int): String {
            val suffix = " · 第${i}/${rounds}轮"
            return base.take((50 - suffix.length).coerceAtLeast(1)) + suffix
        }
        val first = original.copy(
            title = titleFor(1), estimatedMinutes = plan.chunks.first(),
            cycleGroupId = original.id, cycleIndex = 1, cycleTotal = rounds,
            cycleBreakMinutes = plan.breakMinutes, progressPercent = 0, updatedAt = now
        )
        val extra = ArrayList<TodoEntity>(rounds - 1)
        var nextStart: Long? = original.startTime
        for (i in 2..rounds) {
            val prevMinutes = plan.chunks[i - 2]
            nextStart = nextStart?.let { it + (prevMinutes + plan.breakMinutes) * 60_000L }
            extra += TodoEntity(
                title = titleFor(i), subject = original.subject, detail = original.detail,
                priority = original.priority, estimatedMinutes = plan.chunks[i - 1],
                startTime = nextStart, status = 0, aiGenerated = true,
                sortWeight = original.sortWeight, createdAt = now, updatedAt = now, completedAt = null,
                goalId = original.goalId, parentId = original.parentId, progressPercent = 0,
                deadlineAt = original.deadlineAt, startReminder = original.startReminder,
                cycleGroupId = original.id, cycleIndex = i, cycleTotal = rounds,
                cycleBreakMinutes = plan.breakMinutes
            )
        }
        val ids = ArrayList<Long>(rounds)
        ids += original.id
        try {
            val write: suspend () -> Unit = {
                dao.update(first)
                for (todo in extra) ids += dao.insert(todo)
            }
            if (database != null) database.withTransaction { write() } else write()
        } catch (e: Exception) {
            return TodoCycleSplitResult(false, "拆解失败：${e.message ?: "数据库写入异常"}")
        }
        val lines = ids.mapIndexed { i, id -> "#$id 第${i + 1}/${rounds}轮 · ${plan.chunks[i]} 分钟" }.joinToString("\n")
        val message = buildString {
            appendLine("已把 #$todoId「$base」拆成 $rounds 轮番茄循环（总计 ${plan.totalMinutes} 分钟，每轮最多 ${plan.focusMinutes} 分钟" + (if (plan.breakMinutes > 0) "，轮间休息 ${plan.breakMinutes} 分钟" else "，轮间不另设休息") + "）：")
            appendLine(lines)
            append("从第 1 轮开始：专注完成会自动休息并进入下一轮；休息时可退出循环，已完成的轮数会保留，剩余轮次仍是独立短待办。")
        }
        return TodoCycleSplitResult(true, message, ids, plan)
    }

    /**
     * 0.4.21：删除循环中的一轮时自动重排剩余轮次编号与 cycleTotal；
     * 只剩最后一轮时清掉循环元数据并恢复成普通待办，避免列表出现断号/悬挂分组。
     */
    override suspend fun remove(id: Long) {
        val entity = dao.getById(id) ?: return
        val groupId = entity.cycleGroupId
        if (groupId == null || entity.cycleTotal <= 1) {
            // 0.4.68（E-232）：随待办一起清理其 todospace 文档（含引用副本，summary 总结保留全局可查）
            val write: suspend () -> Unit = {
                dao.deleteById(id)
                database?.workspaceDao()?.deleteSourcesForTodo(id)
            }
            if (database != null) database.withTransaction { write() } else write()
            return
        }
        val write: suspend () -> Unit = {
            dao.deleteById(id)
            database?.workspaceDao()?.deleteSourcesForTodo(id)
            val remaining = dao.getByCycleGroupId(groupId)
            val now = System.currentTimeMillis()
            when {
                remaining.isEmpty() -> Unit
                remaining.size == 1 -> {
                    val only = remaining.first()
                    dao.update(
                        only.copy(
                            title = TodoCycleRules.stripRoundSuffix(only.title).take(50),
                            cycleGroupId = null, cycleIndex = 0, cycleTotal = 0, cycleBreakMinutes = 0,
                            updatedAt = now
                        )
                    )
                }
                else -> {
                    val newTotal = remaining.size
                    remaining.forEachIndexed { idx, todo ->
                        val base = TodoCycleRules.stripRoundSuffix(todo.title)
                        val suffix = " · 第${idx + 1}/${newTotal}轮"
                        val newTitle = base.take((50 - suffix.length).coerceAtLeast(1)) + suffix
                        dao.update(todo.copy(title = newTitle, cycleIndex = idx + 1, cycleTotal = newTotal, updatedAt = now))
                    }
                }
            }
        }
        if (database != null) database.withTransaction { write() } else write()
    }

    override suspend fun removeCycle(groupId: Long) {
        // 0.4.68（E-232）：整组删除同样级联清理每轮待办的 todospace 文档
        val write: suspend () -> Unit = {
            val ids = dao.getByCycleGroupId(groupId).map { it.id }
            dao.deleteByCycleGroupId(groupId)
            ids.forEach { database?.workspaceDao()?.deleteSourcesForTodo(it) }
        }
        if (database != null) database.withTransaction { write() } else write()
    }

    override suspend fun rename(id: Long, title: String, now: Long) {
        val entity = dao.getById(id) ?: return
        dao.update(entity.copy(title = title.trim().take(50), updatedAt = now))
    }

    override suspend fun expireOverdue(now: Long): Int = dao.markExpired(now)
}
