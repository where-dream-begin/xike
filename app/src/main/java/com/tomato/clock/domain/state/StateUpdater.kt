package com.tomato.clock.domain.state

import com.tomato.clock.data.repository.AiMemoryRepository
import com.tomato.clock.data.repository.BudgetRepository
import com.tomato.clock.data.repository.KnowledgeRepository
import com.tomato.clock.data.repository.ReviewCardRepository
import com.tomato.clock.data.repository.ReviewLogRepository
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.GoalRepository
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.domain.chat.ChatRoles
import com.tomato.clock.data.repository.UserStateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Calendar
import java.util.Locale

/**
 * 022 §3.3 画像更新器：本地确定性规则（无网络），onEvent 幂等可重放。
 * - TodoCompleted → done7d + strongPoints（学科频次）
 * - FocusEnded → focus 近 7 日 dailyAvg / completionRate / planVsActual / peakHours
 * - ChatCompressed → weakPoints 并集
 * - CommandResult 失败 → constraints.deviceLimits 去重追加
 * - DailyReview → 覆盖 performance/constraints（summaryJson 中出现的字段）
 * - SuggestSplit → 仅发 suggestEvents（不弹窗、不落库）
 */
class StateUpdater(
    private val userStateRepository: UserStateRepository,
    private val todoRepository: TodoRepository,
    private val pomodoroRepository: PomodoroRepository,
    /** 025 T4：A6 被动触发检测需读待办/总管家对话近 10 条（测试可空） */
    private val chatRepository: ChatRepository? = null,
    /** 0.4.10：画像重建的事实源（目标 / 作息 / 预算；null = 旧测试构造，对应维度保留 base） */
    private val goalRepository: GoalRepository? = null,
    private val sleepRepository: SleepRepository? = null,
    private val budgetRepository: BudgetRepository? = null,
    /** 0.4.12：记忆 / 能力 / 综合评定的新事实源 */
    private val knowledgeRepository: KnowledgeRepository? = null,
    private val reviewCardRepository: ReviewCardRepository? = null,
    private val reviewLogRepository: ReviewLogRepository? = null,
    private val memoryRepository: AiMemoryRepository? = null,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    private val _suggestEvents = MutableSharedFlow<StateEvent.SuggestSplit>(extraBufferCapacity = 8)
    val suggestEvents: Flow<StateEvent.SuggestSplit> = _suggestEvents

    /**
     * 025 T4 / 022 §3.5 A6 被动触发：扫描未完成待办（最近 2 次番茄未达标 / 近 10 条对话 ≥3 条弱表达），
     * 命中则发 SuggestSplit 仅内存横幅（不弹窗、不落库）。由复盘页/总管家页组合时调用。
     */
    suspend fun detectPassiveTriggers(now: Long): List<StateEvent.SuggestSplit> {
        val chat = chatRepository ?: return emptyList()
        val sessions = pomodoroRepository.observeSessions().first().sortedBy { it.startedAt }
        val todos = todoRepository.getByStatus(0)
        val userTexts = chat.observeMessages(ChatScope.USER, 0L, 10).first()
            .filter { it.role == ChatRoles.USER }.map { it.content }
        val hits = mutableListOf<StateEvent.SuggestSplit>()
        for (todo in todos) {
            val mine = sessions.filter { it.todoId == todo.id }.takeLast(2)
            val recentFocus = mine.map { s ->
                val actual = (((s.endedAt ?: s.startedAt) - s.startedAt) / 60_000L).toInt().coerceAtLeast(0)
                actual to s.plannedMinutes
            }
            val todoTexts = chat.observeMessages(ChatScope.TODO, todo.id, 10).first()
                .filter { it.role == ChatRoles.USER }.map { it.content }
            val (hit, reason) = PassiveTriggerDetector.shouldSuggestSplit(recentFocus, (todoTexts + userTexts).takeLast(10))
            if (hit) hits += StateEvent.SuggestSplit(todo.id, reason, now)
        }
        hits.forEach { _suggestEvents.tryEmit(it) }
        return hits
    }

    suspend fun ensureInitialized() {
        if (userStateRepository.get() == null) {
            userStateRepository.save(UserStateJson.empty().copy(updatedAt = now()).toJson(), now())
        }
        // 0.4.10：启动即按事实源重建，画像从第一刻起就是当前状态的投影（不等事件）
        refresh()
    }

    /** 0.4.10：从事实源重建六维画像并落库——实时动态更新的统一入口。 */
    suspend fun refresh(at: Long = now()) {
        val base = load()
        val next = UserStateModeler.build(
            base, todoRepository, pomodoroRepository, goalRepository, sleepRepository, budgetRepository, at,
            knowledgeRepository = knowledgeRepository, reviewCardRepository = reviewCardRepository,
            reviewLogRepository = reviewLogRepository, memoryRepository = memoryRepository
        )
        userStateRepository.save(next.copy(updatedAt = at).toJson(), at)
    }

    suspend fun onEvent(e: StateEvent) {
        if (e is StateEvent.SuggestSplit) {
            _suggestEvents.tryEmit(e)
            return
        }
        val at = when (e) {
            is StateEvent.TodoCompleted -> e.at
            is StateEvent.FocusEnded -> e.at
            is StateEvent.ChatCompressed -> e.at
            is StateEvent.DailyReview -> e.at
            is StateEvent.CommandResult -> e.at
            is StateEvent.SuggestSplit -> e.at
        }
        val cur = load()
        val applied = when (e) {
            is StateEvent.TodoCompleted -> applyTodoCompleted(cur, e)
            is StateEvent.FocusEnded -> applyFocusEnded(cur, e)
            is StateEvent.ChatCompressed -> cur.copy(
                performance = cur.performance.copy(
                    weakPoints = (cur.performance.weakPoints + e.weakPoints.map { it.trim() }.filter { it.isNotEmpty() })
                        .distinct().take(20)
                )
            )
            is StateEvent.CommandResult -> applyCommandResult(cur, e)
            is StateEvent.DailyReview -> applyDailyReview(cur, e)
            is StateEvent.SuggestSplit -> cur
        }
        // 0.4.10：事件处理完再按事实源整体重建——目标风险 / 逾期 / 反复跳过 / 偏难偏易 /
        // 睡眠 / 月支出这些维度随事件实时刷新，不再是从未写入的死字段。
        val next = UserStateModeler.build(
            applied, todoRepository, pomodoroRepository, goalRepository, sleepRepository, budgetRepository, at,
            knowledgeRepository = knowledgeRepository, reviewCardRepository = reviewCardRepository,
            reviewLogRepository = reviewLogRepository, memoryRepository = memoryRepository
        )
        userStateRepository.save(next.copy(updatedAt = at).toJson(), at)
    }

    private suspend fun load(): UserStateJson =
        userStateRepository.get()?.stateJson?.let { UserStateJson.parseOrNull(it) } ?: UserStateJson.empty()

    private suspend fun applyTodoCompleted(cur: UserStateJson, e: StateEvent.TodoCompleted): UserStateJson {
        val completed = todoRepository.getByCompletedRange(e.at - 7 * DAY_MS, e.at + 1)
        val bySubject = completed.filter { it.subject.isNotBlank() }
            .groupBy { it.subject }.mapValues { it.value.size }
        val ranked = bySubject.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key }
        val strong = (cur.performance.strongPoints + ranked.take(2)).distinct().take(10)
        return cur.copy(
            todoState = cur.todoState.copy(done7d = completed.size),
            performance = cur.performance.copy(strongPoints = strong)
        )
    }

    private suspend fun applyFocusEnded(cur: UserStateJson, e: StateEvent.FocusEnded): UserStateJson {
        val dayStart = startOfDay(e.at)
        val sessions = pomodoroRepository.observeSessionsInRange(dayStart - 6 * DAY_MS, dayStart + DAY_MS).first()
        if (sessions.isEmpty()) return cur
        val completed = sessions.filter { it.completed }
        val actualMin = sessions.sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()
        val plannedMin = sessions.sumOf { it.plannedMinutes.toLong() }.toInt()
        val dailyAvg = actualMin / 7
        val completionRate = completed.size.toDouble() / sessions.size
        val planVsActual = if (plannedMin <= 0) 0.0 else (actualMin.toDouble() / plannedMin).coerceIn(0.0, 1.5)
        val byHour = sessions.groupBy { hourOf(it.startedAt) }.mapValues { it.value.size }
        val topHour = byHour.entries
            .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
            .firstOrNull()?.key
        val peak = if (topHour == null) emptyList()
        else listOf(String.format(Locale.CHINA, "%02d-%02d", topHour, topHour + 2))
        return cur.copy(
            focus = FocusStateJson(
                dailyAvgMinutes = dailyAvg,
                completionRate = completionRate,
                peakHours = peak,
                planVsActual = planVsActual
            )
        )
    }

    private fun applyCommandResult(cur: UserStateJson, e: StateEvent.CommandResult): UserStateJson {
        if (e.success) return cur
        val item = "命令失败：" + e.command.take(50) + "（${e.durationMs}ms）"
        val limits = (cur.constraints.deviceLimits + item).distinct().takeLast(10)
        return cur.copy(constraints = cur.constraints.copy(deviceLimits = limits))
    }

    private fun applyDailyReview(cur: UserStateJson, e: StateEvent.DailyReview): UserStateJson {
        val o = runCatching { Json.parseToJsonElement(e.summaryJson).jsonObject }.getOrNull() ?: return cur
        var perf = cur.performance
        var cons = cur.constraints
        strList(o, "weakPoints")?.let { perf = perf.copy(weakPoints = it) }
        strList(o, "strongPoints")?.let { perf = perf.copy(strongPoints = it) }
        o["sleepHours"]?.jsonPrimitive?.doubleOrNull?.let { cons = cons.copy(sleepHours = it) }
        o["budgetMonthCents"]?.jsonPrimitive?.longOrNull?.let { cons = cons.copy(budgetMonthCents = it) }
        strList(o, "deviceLimits")?.let { cons = cons.copy(deviceLimits = it) }
        return cur.copy(performance = perf, constraints = cons)
    }

    private fun strList(o: JsonObject, key: String): List<String>? {
        val el = o[key] ?: return null
        val arr = el as? JsonArray ?: return null
        return arr.mapNotNull { it.jsonPrimitive.contentOrNull }
    }

    private fun hourOf(millis: Long): Int {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        return cal.get(Calendar.HOUR_OF_DAY)
    }

    private fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    companion object {
        private const val DAY_MS = 86_400_000L
    }
}