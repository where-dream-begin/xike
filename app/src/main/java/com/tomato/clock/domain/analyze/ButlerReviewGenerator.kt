package com.tomato.clock.domain.analyze

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.data.repository.BudgetRepository
import com.tomato.clock.data.repository.CmdAuditRepository
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.UserStateRepository
import com.tomato.clock.domain.budget.BudgetCalc
import com.tomato.clock.domain.dashboard.DashboardAggregator
import com.tomato.clock.domain.state.FourQuestions
import com.tomato.clock.domain.state.UserStateJson
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 025 §3.1 计划调整提案：kind 0=改期 1=拆分。planAdjust 不持久化（当次展示+确认） */
data class PlanAdjustment(
    val kind: Int,
    val todoId: Long,
    val newStartAt: Long? = null,
    val subTitles: List<String> = emptyList(),
    val subMinutes: List<Int> = emptyList(),
    val reason: String = ""
)

/** 025 §3.1 管家复盘（summary/tomorrowPlan 并入 overallSummary「【管家复盘】」段；planAdjust 仅内存态） */
data class ButlerReview(
    val summary: String,
    val tomorrowPlan: List<String> = emptyList(),
    val planAdjust: List<PlanAdjustment> = emptyList(),
    val fromAi: Boolean = false
)

/** 复盘用的待办投影（不把 Room 实体泄漏到生成器） */
data class ReviewTodo(
    val id: Long,
    val title: String,
    val subject: String,
    val estimatedMinutes: Int,
    val startTime: Long?,
    val overdue: Boolean,
    val goalId: Long?
)

/** 025 §3.1 只读事实快照：015 聚合 + 010 作息 + 016 支出 + 022 四问 + 024 审计（设备约束） */
data class ReviewFacts(
    val date: String,
    val todoCompleted: Int,
    val focusMinutes: Int,
    val pomodoroTotal: Int,
    val pomodoroCompleted: Int,
    val sleepHours: Double?,
    val monthExpenseCents: Long,
    val monthBudgetLimitCents: Long,
    val fourQuestions: FourQuestions,
    val weakPoints: List<String>,
    val strongPoints: List<String>,
    val deviceLimits: List<String>,
    val todos: List<ReviewTodo>
) {
    val pomodoroRate: Int get() = if (pomodoroTotal <= 0) 0 else pomodoroCompleted * 100 / pomodoroTotal
}

fun emptyReviewFacts(): ReviewFacts = ReviewFacts(
    date = "", todoCompleted = 0, focusMinutes = 0, pomodoroTotal = 0, pomodoroCompleted = 0,
    sleepHours = null, monthExpenseCents = 0, monthBudgetLimitCents = 0,
    fourQuestions = FourQuestions("", "", "", ""), weakPoints = emptyList(), strongPoints = emptyList(),
    deviceLimits = emptyList(), todos = emptyList()
)

/** 025 T3：014 生成链串接入口（由 AppContainer 注入 SummaryViewModel；测试可传假实现） */
fun interface ButlerReviewRunner {
    suspend fun generate(now: Long): ButlerReview
}

/** 025 §3.1「【管家复盘】」段拼装（幂等：重复拼接不会重复追加） */
object ButlerReviewText {
    const val MARKER = "【管家复盘】"

    fun compose(base: String, review: ButlerReview?): String {
        if (review == null) return base
        val head = base.substringBefore(MARKER).trimEnd()
        val sb = StringBuilder(head)
        if (head.isNotEmpty()) sb.append("\n\n")
        sb.append(MARKER).append("\n").append(review.summary.trim())
        if (review.tomorrowPlan.isNotEmpty()) {
            sb.append("\n明日建议：")
            review.tomorrowPlan.forEachIndexed { i, t -> sb.append("\n${i + 1}. $t") }
        }
        return sb.toString()
    }

    fun strip(text: String): String = text.substringBefore(MARKER).trimEnd()
    fun reviewPart(text: String): String = text.substringAfter(MARKER, "").trim()
}

/** 025 §3.1 感知聚合（只读，不写库；每次生成前即时采集） */
class ReviewFactsLoader(
    private val todoRepository: TodoRepository,
    private val pomodoroRepository: PomodoroRepository,
    private val sleepRepository: SleepRepository,
    private val budgetRepository: BudgetRepository,
    private val userStateRepository: UserStateRepository,
    private val cmdAuditRepository: CmdAuditRepository
) {
    suspend fun collect(now: Long): ReviewFacts {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val dayStart = cal.timeInMillis
        val dayEnd = dayStart + DAY_MS
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(now))
        val completed = todoRepository.getByCompletedRange(dayStart, dayEnd)
        val sessions = pomodoroRepository.observeSessionsInRange(dayStart, dayEnd).first()
        val openTodos = todoRepository.observeTodos().first().filter { it.status == 0 }
        val state = userStateRepository.get()?.stateJson?.let { UserStateJson.parseOrNull(it) } ?: UserStateJson.empty()
        val closedSleep = sleepRepository.observeRecent(7).first().filter { it.wakeAt != null }.maxByOrNull { it.sleepAt }
        val sleepHours = closedSleep?.let { (it.wakeAt!! - it.sleepAt) / 3_600_000.0 }
        val month = SimpleDateFormat("yyyy-MM", Locale.CHINA).format(Date(now))
        val (monthStart, monthEnd) = BudgetCalc.monthRange(now)
        val expense = budgetRepository.sumByType(true, monthStart, monthEnd)
        val limit = budgetRepository.getMonthlyPlan(month)?.monthlyLimitCents ?: 0L
        val failedAudits = runCatching {
            cmdAuditRepository.observeRecent(20).first()
                .filter { it.executed && it.success == false }
                .map { "命令失败：" + it.command.take(50) }
        }.getOrDefault(emptyList())
        val deviceLimits = (state.constraints.deviceLimits + failedAudits).distinct().takeLast(10)
        val todoFacts = openTodos
            .sortedWith(compareBy<com.tomato.clock.data.db.TodoEntity> { t ->
                !(t.startTime != null && t.startTime + t.estimatedMinutes * 60_000L <= now)
            }.thenBy { it.startTime ?: Long.MAX_VALUE }.thenBy { it.id })
            .map { t ->
                ReviewTodo(
                    id = t.id, title = t.title, subject = t.subject,
                    estimatedMinutes = t.estimatedMinutes, startTime = t.startTime,
                    overdue = t.startTime != null && t.startTime + t.estimatedMinutes * 60_000L <= now,
                    goalId = t.goalId
                )
            }
        return ReviewFacts(
            date = date,
            todoCompleted = completed.size,
            focusMinutes = DashboardAggregator.focusRangeMinutes(sessions, dayStart, dayEnd),
            pomodoroTotal = sessions.size,
            pomodoroCompleted = sessions.count { it.completed },
            sleepHours = sleepHours,
            monthExpenseCents = expense,
            monthBudgetLimitCents = limit,
            fourQuestions = FourQuestions.build(state, null, openTodos.size, now),
            weakPoints = state.performance.weakPoints,
            strongPoints = state.performance.strongPoints,
            deviceLimits = deviceLimits,
            todos = todoFacts
        )
    }

    companion object { private const val DAY_MS = 86_400_000L }
}

/** 025 §3.1 ButlerReview 生成器：AI（jsonMode）失败/未配置 → localReview() 纯规则回退 */
class ButlerReviewGenerator(
    private val aiClient: AiClient,
    private val facts: ReviewFacts
) {

    suspend fun generate(now: Long): ButlerReview {
        if (!aiClient.isConfigured()) return localReview()
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(SYSTEM_PROMPT)),
                ChatMessage(ChatRole.USER, ChatContent.Text(factsPrompt(facts, now)))
            ),
            jsonMode = true,
            maxTokens = 1200
        )
        return when (val r = aiClient.completeJsonObject(request)) {
            is AiResult.Success -> parseReview(r.data) ?: localReview()
            is AiResult.Failure -> localReview()
        }
    }

    /** 本地回退：完成数 / 专注分钟 / 番茄率拼接；planAdjust 空、fromAi=false */
    fun localReview(): ButlerReview {
        val sb = StringBuilder()
        sb.append("今天完成 ${facts.todoCompleted} 个待办，专注 ${facts.focusMinutes} 分钟，番茄完成率 ${facts.pomodoroRate}%")
        facts.sleepHours?.let { h -> sb.append("，昨晚睡眠 ${"%.1f".format(Locale.CHINA, h)} 小时") }
        if (facts.monthBudgetLimitCents > 0) {
            sb.append("，本月已支出 ${BudgetCalc.centsToYuanDisplay(facts.monthExpenseCents)} 元 / 限额 ${BudgetCalc.centsToYuanDisplay(facts.monthBudgetLimitCents)} 元")
        }
        sb.append("。")
        if (facts.deviceLimits.isNotEmpty()) sb.append("注意到环境限制：${facts.deviceLimits.first()}。")
        val plan = buildList {
            if (facts.todos.isNotEmpty()) add("明天先从 ${facts.todos.size} 项待办里挑最小的一件，开一个 25 分钟番茄。")
            if (facts.weakPoints.isNotEmpty()) add("先补一补薄弱点「${facts.weakPoints.first()}」，再进入新内容。")
            if (facts.strongPoints.isNotEmpty()) add("保持「${facts.strongPoints.first()}」的节奏，把优势继续滚起来。")
        }.take(3)
        return ButlerReview(summary = sb.toString(), tomorrowPlan = plan, planAdjust = emptyList(), fromAi = false)
    }

    internal fun parseReview(o: JsonObject): ButlerReview? {
        val summary = (o["summary"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (summary.isEmpty()) return null
        val plan = (o["tomorrowPlan"] as? JsonArray)?.mapNotNull { el ->
            (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }?.take(3)?.map { it.take(120) } ?: emptyList()
        val adjusts = (o["planAdjust"] as? JsonArray)?.mapNotNull { el ->
            (el as? JsonObject)?.let { parseAdjust(it) }
        }?.take(5) ?: emptyList()
        return ButlerReview(summary.take(600), plan, adjusts, fromAi = true)
    }

    private fun parseAdjust(o: JsonObject): PlanAdjustment? {
        val kind = (o["kind"] as? JsonPrimitive)?.intOrNull ?: return null
        val todoId = (o["todoId"] as? JsonPrimitive)?.longOrNull ?: return null
        if (facts.todos.none { it.id == todoId }) return null
        val reason = (o["reason"] as? JsonPrimitive)?.contentOrNull?.trim()?.take(100) ?: ""
        return when (kind) {
            0 -> {
                val at = (o["newStartAt"] as? JsonPrimitive)?.longOrNull ?: return null
                if (at <= 0L) return null
                PlanAdjustment(kind = 0, todoId = todoId, newStartAt = at, reason = reason)
            }
            1 -> {
                val titles = (o["subTitles"] as? JsonArray)?.mapNotNull { el ->
                    (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                } ?: emptyList()
                if (titles.isEmpty()) return null
                val raw = (o["subMinutes"] as? JsonArray)?.mapNotNull { el ->
                    (el as? JsonPrimitive)?.intOrNull
                } ?: emptyList()
                val limited = titles.take(5)
                val mins = limited.indices.map { i -> (raw.getOrNull(i) ?: 25).coerceIn(5, 120) }
                PlanAdjustment(kind = 1, todoId = todoId, subTitles = limited.map { it.take(40) }, subMinutes = mins, reason = reason)
            }
            else -> null
        }
    }

    private fun factsPrompt(f: ReviewFacts, now: Long): String = buildString {
        append("日期 ${f.date}。")
        append("完成待办 ${f.todoCompleted} 个；专注 ${f.focusMinutes} 分钟；")
        append("番茄 ${f.pomodoroCompleted}/${f.pomodoroTotal}（完成率 ${f.pomodoroRate}%）。")
        append(if (f.sleepHours != null) "昨晚睡眠 ${"%.1f".format(Locale.CHINA, f.sleepHours)} 小时。" else "昨晚睡眠未记录。")
        append("本月支出 ${BudgetCalc.centsToYuanDisplay(f.monthExpenseCents)} 元")
        append(if (f.monthBudgetLimitCents > 0) " / 限额 ${BudgetCalc.centsToYuanDisplay(f.monthBudgetLimitCents)} 元。" else "（未设限额）。")
        append("\n四问：")
        append("\n- 我在哪：${f.fourQuestions.whereAmI}")
        append("\n- 离目标多远：${f.fourQuestions.howFar}")
        append("\n- 下一步：${f.fourQuestions.nextAction}")
        append("\n- 学到了什么：${f.fourQuestions.whatLearned}")
        append("\n薄弱点：${f.weakPoints.joinToString("、").ifBlank { "无" }}；强项：${f.strongPoints.joinToString("、").ifBlank { "无" }}")
        append("\n设备/环境约束：${f.deviceLimits.joinToString("；").ifBlank { "无" }}")
        append("\n待办清单（id|标题|预计分钟|是否逾期待办|学科）：")
        if (f.todos.isEmpty()) append("\n（无未完成待办）")
        f.todos.take(20).forEach { t ->
            append("\n${t.id}|${t.title.take(50)}|${t.estimatedMinutes}|${if (t.overdue) "逾期" else ""}|${t.subject}")
        }
        append("\n当前时间戳：$now")
    }

    companion object {
        const val SYSTEM_PROMPT: String =
            "你是「习刻」的智能管家，负责每日复盘。根据给定事实，输出 JSON 对象：" +
                "{\"summary\":\"不超过180字的中文复盘正文\",\"tomorrowPlan\":[\"明日建议，0-3条\"]," +
                "\"planAdjust\":[{\"kind\":0,\"todoId\":1,\"newStartAt\":0,\"subTitles\":[],\"subMinutes\":[],\"reason\":\"原因\"}]}。" +
                "请评估是否需要调整明日计划（A6 主动触发）：仅在确有依据时才提出 planAdjust。" +
                "kind=0 为改期，给出 todoId 与 newStartAt（毫秒时间戳，需晚于当前时间）；" +
                "kind=1 为拆分，给出 todoId 与等长的 subTitles/subMinutes（2-4 项，每项 5-120 分钟），原待办保留。" +
                "todoId 必须来自待办清单；没有合适提案则 planAdjust 返回 []。只输出 JSON，禁止其他文字。"
    }
}
