package com.tomato.clock.domain.recommend

import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.domain.state.UserStateJson

/**
 * 023 §3.1 首页推荐规则引擎（纯函数、本地确定性、不依赖 AI、无网络）。
 * 规则优先级：逾期/临近截止(≤2 天) > 高优先 > 薄弱点匹配（subject/标题含画像 weakPoints 词） > 创建时间早；
 * 近 7 日已完成过同名待办 → 降权（避免刚做完的一项立刻又被推回首页）。
 * 仅 status==0 的待办进入候选；其余状态仅用于「近 7 日已完成」降权参考。
 */
object RecommendationEngine {

    private const val DAY_MS = 86_400_000L
    private const val DUE_SOON_MS = 2 * DAY_MS
    private const val SCORE_OVERDUE = 100
    private const val SCORE_DUE_SOON = 60
    private const val SCORE_HIGH_PRIORITY = 30
    private const val SCORE_WEAK_MATCH = 25
    private const val MAX_WEAK_TERMS = 2
    private const val SCORE_AGE_PER_DAY = 1
    private const val MAX_AGE_DAYS = 7
    private const val PENALTY_RECENT_DONE = 40

    /** 输出全部候选：score 降序 → createdAt 早者优先 → id 升序（完全确定，便于「换一个」轮换）。 */
    fun candidates(
        todos: List<TodoEntity>,
        stateJson: String?,
        deadlineByTodo: Map<Long, Long>,
        now: Long
    ): List<Recommendation> {
        val weak = weakPoints(stateJson)
        val recentDoneTitles = todos.asSequence()
            .filter { it.status == 2 && it.completedAt != null && it.completedAt in (now - 7 * DAY_MS + 1)..now }
            .map { normalizeTitle(it.title) }
            .filter { it.isNotEmpty() }
            .toSet()
        val createdAtById = todos.associate { it.id to it.createdAt }
        return todos.asSequence()
            .filter { it.status == 0 }
            .map { todo ->
                val deadlineAt = deadlineByTodo[todo.id]
                val matched = matchedWeakPoints(todo, weak)
                var score = scoreFor(todo, deadlineAt, matched, now)
                if (normalizeTitle(todo.title) in recentDoneTitles) score -= PENALTY_RECENT_DONE
                Recommendation(
                    todoId = todo.id,
                    title = todo.title,
                    estimatedMinutes = todo.estimatedMinutes,
                    reason = reasonFor(todo, stateJson, deadlineAt, now),
                    score = score
                )
            }
            .sortedWith(
                compareByDescending<Recommendation> { it.score }
                    .thenBy { createdAtById[it.todoId] ?: Long.MAX_VALUE }
                    .thenBy { it.todoId }
            )
            .toList()
    }

    /** 中文一句话推荐理由：优先讲截止压力，其次薄弱点，再其次高优先级；都没有则给中性理由。 */
    fun reasonFor(todo: TodoEntity, stateJson: String?, deadlineAt: Long?, now: Long): String {
        val weak = matchedWeakPoints(todo, weakPoints(stateJson))
        val parts = mutableListOf<String>()
        if (deadlineAt != null) {
            when {
                deadlineAt < now -> parts += "已超目标截止 ${overdueDays(deadlineAt, now)} 天，先收尾这一项"
                deadlineAt - now <= DUE_SOON_MS -> parts += dueSoonPhrase(deadlineAt, now)
            }
        }
        if (weak.isNotEmpty()) parts += "命中薄弱点「${weak.first()}」，趁热补强"
        if (todo.priority == 1) parts += "高优先级，优先处理"
        if (parts.isEmpty()) {
            parts += if (todo.subject.isNotBlank()) "「${todo.subject}」待办已就绪，适合现在专注"
            else "待办已就绪，适合现在专注"
        }
        return parts.joinToString("；")
    }

    private fun scoreFor(todo: TodoEntity, deadlineAt: Long?, matched: List<String>, now: Long): Int {
        var score = 0
        if (deadlineAt != null) {
            if (deadlineAt < now) score += SCORE_OVERDUE
            else if (deadlineAt - now <= DUE_SOON_MS) score += SCORE_DUE_SOON
        }
        if (todo.priority == 1) score += SCORE_HIGH_PRIORITY
        score += SCORE_WEAK_MATCH * matched.size.coerceAtMost(MAX_WEAK_TERMS)
        val ageDays = ((now - todo.createdAt) / DAY_MS).coerceIn(0L, MAX_AGE_DAYS.toLong()).toInt()
        score += ageDays * SCORE_AGE_PER_DAY
        return score
    }

    private fun weakPoints(stateJson: String?): List<String> =
        stateJson?.let { UserStateJson.parseOrNull(it) }?.performance?.weakPoints
            ?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: emptyList()

    private fun matchedWeakPoints(todo: TodoEntity, weak: List<String>): List<String> =
        weak.filter { wp -> todo.subject.contains(wp, ignoreCase = true) || todo.title.contains(wp, ignoreCase = true) }

    private fun normalizeTitle(title: String): String = title.trim().lowercase()

    private fun overdueDays(deadlineAt: Long, now: Long): Long =
        ((now - deadlineAt + DAY_MS - 1) / DAY_MS).coerceAtLeast(1L)

    private fun dueSoonPhrase(deadlineAt: Long, now: Long): String {
        val remain = deadlineAt - now
        return if (remain < DAY_MS) "距目标截止不足 1 天，先收尾这一项"
        else "距目标截止还有 ${((remain + DAY_MS - 1) / DAY_MS).coerceAtLeast(1L)} 天，趁早推进"
    }
}
