package com.tomato.clock.domain.chat

import com.tomato.clock.data.db.NotePhotoEntity
import com.tomato.clock.data.db.WorkspaceDocEntity
import com.tomato.clock.data.repository.AiMemoryRepository
import com.tomato.clock.domain.analyze.ActionRuleStore
import com.tomato.clock.data.repository.BudgetRepository
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.GoalRepository
import com.tomato.clock.data.repository.NotePhotoRepository
import com.tomato.clock.data.repository.KnowledgeRepository
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.ReviewCardRepository
import com.tomato.clock.data.repository.ReviewLogRepository
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.data.repository.StudyReportRepository
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.UserStateRepository
import com.tomato.clock.data.repository.WorkspaceRepository
import com.tomato.clock.domain.budget.BudgetCalc
import com.tomato.clock.domain.state.UserStateJson
import com.tomato.clock.domain.state.UserStateModeler
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 021 §3.4 上下文装配（按需注入硬约束）：
 * - 待办级：todo 字段 + goal 标题/摘要 + 该待办对话压缩态 + user_state 能力/表现/设备约束；
 *   **绝不注入预算/作息明细**。
 * - 总管家：今日计划内 todos + 近 3 条报告 + 今日专注分钟 + 本月支出/限额 + 最近睡眠。
 * - 提及后：所提待办 facts + 其对话压缩态。
 */
class ContextAssembler(
    private val todoRepository: TodoRepository,
    private val goalRepository: GoalRepository,
    private val chatRepository: ChatRepository,
    private val reportRepository: StudyReportRepository,
    private val pomodoroRepository: PomodoroRepository,
    private val sleepRepository: SleepRepository,
    private val budgetRepository: BudgetRepository,
    private val userStateRepository: UserStateRepository,
    /** 融合升级：todospace / subjectspace / 全局知识库（旧测试构造不传时保持原行为） */
    private val workspaceRepository: WorkspaceRepository? = null,
    private val notePhotoRepository: NotePhotoRepository? = null,
    /** 2026-12-27：健康 AI 的实时健康快照（null=旧调用，健康事实退化为作息记录） */
    private val healthSnapshotProvider: (suspend () -> com.tomato.clock.service.health.HealthSnapshot?)? = null,
    /** 0.4.12：读前重建画像时补上记忆 / 能力事实源（null=旧测试构造，保留 base 新维度） */
    private val knowledgeRepository: KnowledgeRepository? = null,
    private val reviewCardRepository: ReviewCardRepository? = null,
    private val reviewLogRepository: ReviewLogRepository? = null,
    private val memoryRepository: AiMemoryRepository? = null
) {

    suspend fun todoScopeFacts(todoId: Long): String {
        val todo = todoRepository.get(todoId) ?: return "（待办 #$todoId 不存在）"
        val sb = StringBuilder()
        sb.append("【当前待办】${todo.title}")
        if (todo.subject.isNotBlank()) sb.append(" · 学科 ${todo.subject}")
        sb.append(" · 状态 ${statusText(todo.status)} · 预计 ${todo.estimatedMinutes} 分钟 · 完成度 ${todo.progressPercent}%")
        if (todo.detail.isNotBlank()) sb.append("\n补充说明：${todo.detail.take(200)}")
        val goal = todo.goalId?.let { goalRepository.get(it) }
        if (goal != null) {
            sb.append("\n【所属目标】${goal.title}")
            if (goal.description.isNotBlank()) sb.append("：${goal.description.take(120)}")
            goal.deadlineAt?.let { sb.append("；截止 ${dateText(it)}") }
        }
        chatRepository.getSummary(chatRepository.scopeKey(ChatScope.TODO, todoId))?.let {
            sb.append("\n【该待办对话摘要】${it.stateJson.take(400)}")
        }
        sb.append("\n【任务】你的目标是辅助用户完成当前待办「${todo.title}」；只使用本待办上下文与 todospace，不要扩展到无关话题。")
        sb.append(todoWorkspaceText(todoId))
        val userExtra = userStateExtra()
        if (userExtra.isNotBlank()) sb.append("\n【能力边界与表现】$userExtra")
        return sb.toString()
    }

    suspend fun butlerFacts(now: Long): String {
        val dayStart = startOfDay(now)
        val dayEnd = dayStart + DAY_MS
        val open = todoRepository.getByStatus(0) + todoRepository.getByStatus(1)
        val todayOpen = open.filter { it.startTime == null || it.startTime in dayStart until dayEnd }
        val sb = StringBuilder()
        sb.append("【今日计划内待办】")
        if (todayOpen.isEmpty()) sb.append("无")
        else sb.append(todayOpen.take(8).joinToString("；") { "${it.title}（${it.estimatedMinutes} 分钟，${statusText(it.status)}）" })

        val reports = reportRepository.observeAll().first().take(3)
        sb.append("\n【近 3 条学习报告】")
        if (reports.isEmpty()) sb.append("暂无")
        else sb.append(reports.joinToString("；") { "${it.date} ${it.classification} ${it.score}分" })

        val todaySessions = pomodoroRepository.observeSessionsInRange(dayStart, dayEnd).first()
        val todayFocus = todaySessions.filter { it.completed }
            .sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()
        sb.append("\n【今日专注】$todayFocus 分钟")

        val budgetText = budgetScopeFacts(now).substringBefore("\n【任务】").trim()
        sb.append("\n").append(budgetText)
        sb.append("\n【预算 AI 引入】在输入框 @ 选择「预算 AI」可把它引入本轮对话，或到预算页打开独立预算 AI 对话。")

        val lastSleep = sleepRepository.observeRecent(1).first().firstOrNull { it.wakeAt != null }
        sb.append("\n【最近睡眠】")
        if (lastSleep == null) sb.append("无记录")
        else {
            val hours = (lastSleep.wakeAt!! - lastSleep.sleepAt) / 3_600_000.0
            sb.append(String.format(Locale.CHINA, "%.1f 小时", hours))
        }
        // 0.4.10：把实时重建的用户画像带给总管家（与待办 AI 同一份模型）
        val userExtra = userStateExtra()
        if (userExtra.isNotBlank()) sb.append("\n【用户画像 · 实时】").append(userExtra)
        // 0.4.63：复盘沉淀的行动规则 → 下次待办规划 / 对话规划自动参考
        val actionRules = ActionRuleStore.loadRules(memoryRepository)
        if (actionRules.isNotEmpty()) {
            sb.append("\n【历史复盘行动规则】")
            actionRules.forEachIndexed { i, rule -> sb.append("\n${i + 1}. ${rule.take(120)}") }
        }

        sb.append(globalIndexText())
        return sb.toString()
    }

    /**
     * 健康 AI 上下文（2026-12-27）：Health Connect 快照（睡眠/步数/心率/消耗）
     * + 近 7 天作息记录 + 最近一份健康分析。不注入预算、待办明细等无关数据。
     */
    suspend fun healthFacts(now: Long): String {
        val snap = healthSnapshotProvider?.invoke()
        val sb = StringBuilder()
        sb.append("【今日健康数据 · Health Connect】")
        sb.append("\n- 步数：" + (snap?.steps?.let { "$it 步" } ?: "无数据"))
        sb.append("\n- 活动消耗：" + (snap?.caloriesKcal?.let {
            String.format(Locale.CHINA, "%.0f 千卡", it)
        } ?: "无数据"))
        sb.append("\n- 心率：" + (snap?.heartAverage?.let {
            "平均 $it bpm · 最高 ${snap.heartMax ?: "-"} · 最近 ${snap.heartLatest ?: "-"}"
        } ?: "无数据"))
        val sleepMinutes = snap?.sleepMinutes()
        sb.append("\n- 最近一晚睡眠：" + if (sleepMinutes != null && snap?.sleepAt != null && snap?.wakeAt != null) {
            String.format(
                Locale.CHINA, "%.1f 小时（%s → %s）",
                sleepMinutes / 60.0,
                SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(snap.sleepAt)),
                SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(snap.wakeAt))
            )
        } else "无自动记录")

        val logs = sleepRepository.observeRecent(7).first().filter { it.wakeAt != null }
        sb.append("\n【近 7 天作息记录】")
        if (logs.isEmpty()) sb.append("暂无")
        else logs.forEach { log ->
            val hours = (log.wakeAt!! - log.sleepAt) / 3_600_000.0
            sb.append("\n- ").append(dateText(log.sleepAt)).append(" ")
            sb.append(String.format(Locale.CHINA, "%.1f 小时 · 评分 %d/5", hours, log.quality))
        }

        val healthDocs = workspaceRepository?.getAll().orEmpty().filter { it.kind == "health" || it.subject == "健康" || it.subject == "作息" }
        val latest = healthDocs.maxByOrNull { it.updatedAt }
        if (latest != null) {
            sb.append("\n【最近一次健康分析】").append(latest.title)
            sb.append("\n").append(latest.content.take(900))
        }
        if (healthDocs.size > 1) {
            sb.append("\n【历史健康文档（${healthDocs.size} 份）】").append(
                healthDocs.sortedByDescending { it.updatedAt }.take(6).joinToString("；") { it.title }
            )
        }
        sb.append("\n【任务】你是「习刻」的健康 AI：只依据上面的健康数据与对话作答，给出可执行的作息、活动与恢复建议；不编造数据，不做医疗诊断。")
        return sb.toString()
    }

    /** 0.4.9：预算 AI 独立对话的完整事实 —— 月度限额、收支、分类与本月全部账单明细（不再只给最近 25 笔）。 */
    suspend fun budgetScopeFacts(now: Long): String {
        val (monthStart, monthEnd) = BudgetCalc.monthRange(now)
        val monthKey = SimpleDateFormat("yyyy-MM", Locale.CHINA).format(Date(now))
        val entries = budgetRepository.observeEntries(monthStart, monthEnd).first()
        val limit = budgetRepository.getMonthlyPlan(monthKey)?.monthlyLimitCents ?: 0L
        val sb = StringBuilder(com.tomato.clock.domain.budget.BudgetMonthFacts.details(monthKey, entries, limit))
        sb.append("\n【任务】你是「习刻」的预算 AI：只依据上面的账单、限额与当前对话作答；金额按元保留两位小数，不编造未出现的消费；")
        sb.append("上面已经完整列出本月全部 ${entries.size} 笔账单明细（共 ${entries.size} 笔，一笔不少），回答「共多少笔」时直接用这个数字；")
        sb.append("**以本段【预算 AI 当前数据】为唯一数据源**：历史消息里旧的统计说法（例如「最近 25 笔」「看不到明细」）已经过期，一律忽略，不要复述；")
        sb.append("明细按时间从新到旧排列，**最后一行才是本月最早的一笔**，回答「最早/最早一笔」时请照抄最后一行的日期、金额、分类与备注，不要凭印象改写日期；")
        sb.append("引用某笔账单时日期、金额、备注必须逐字来自明细，不要推测或补全；给出具体、可执行、不过度说教的消费建议。需要时提醒用户可以在预算页记账或导入账单。")
        return sb.toString()
    }

    suspend fun mentionFacts(todoIds: List<Long>, now: Long): String {        if (todoIds.isEmpty()) return butlerFacts(now)
        val parts = todoIds.map { todoScopeFacts(it) }
        return parts.joinToString("\n\n")
    }

    /** @ 待办 / 引用过滤：当前对话层级可访问的待办 id 集合（TODO→当前；GOAL→目标内；SUBJECT→学科内；USER→全部） */
    suspend fun accessibleTodoIds(scopeType: Int, scopeId: Long, subjectName: String): Set<Long> {
        val all = todoRepository.observeTodos().first()
        return ChatRefScope.accessibleTodos(scopeType, scopeId, subjectName, all).map { it.id }.toSet()
    }

    /**
     * @ 文件引用：只取当前对话可见域的文档，注入正文（最多 4 份 × 1800 字）。
     * 智能管家可读全局；目标 AI 只读目标内；学科 AI 只读本学科；待办 AI 只读当前 todospace。
     */
    suspend fun fileReferenceFacts(docIds: List<Long>, scopeType: Int, scopeId: Long, subjectName: String): String {
        if (docIds.isEmpty() || workspaceRepository == null) return ""
        val allDocs = workspaceRepository.getAll()
        val allTodos = todoRepository.observeTodos().first()
        val accessible = ChatRefScope.accessibleDocs(scopeType, scopeId, subjectName, allDocs, allTodos)
            .associateBy { it.id }
        val picked = docIds.distinct().mapNotNull { accessible[it] }.take(MAX_REF_DOCS)
        if (picked.isEmpty()) return ""
        // 0.4.5：列表只带预览，真实字数单独取，否则长文的「全文 N 字」会说成预览长度
        val lengths = workspaceRepository?.contentLengths().orEmpty()
        val sb = StringBuilder("【用户 @ 引用的文件（仅当前对话可见范围）】")
        picked.forEach { d ->
            val total = lengths[d.id] ?: d.content.length
            sb.append("\n- 文档 #${d.id}《${d.title}》｜" + docKindLabel(d.kind) + "｜学科 " + d.subject.ifBlank { "未分学科" })
            if (d.tags.isNotBlank()) sb.append("｜标签 ${d.tags}")
            sb.append("\n  正文：")
            sb.append(d.content.replace("\n", "\n  ").take(MAX_REF_DOC_CHARS))
            if (total > MAX_REF_DOC_CHARS) {
                sb.append("\n  …（此处为前 $MAX_REF_DOC_CHARS 字；全文 $total 字，用 read_document {\"docId\":${d.id},\"offset\":$MAX_REF_DOC_CHARS} 继续分段读取）")
            }
        }
        return sb.toString()
    }

    /**
     * @ 学科引用：智能管家可下钻完整学科 facts；目标 AI 只取该目标内该学科的待办/文档；
     * 学科 AI 的 base facts 已覆盖本学科；待办 AI 的 base facts 已含当前待办学科，不扩展越权内容。
     */
    suspend fun subjectReferenceFacts(subject: String, scopeType: Int, scopeId: Long, subjectName: String, now: Long): String {
        val target = subject.trim()
        if (target.isEmpty()) return ""
        return when (scopeType) {
            ChatScope.USER -> subjectScopeFacts(target, now)
            ChatScope.GOAL -> {
                val allTodos = todoRepository.observeTodos().first()
                val allDocs = workspaceRepository?.getAll().orEmpty()
                val scopedTodos = ChatRefScope.accessibleTodos(scopeType, scopeId, subjectName, allTodos)
                    .filter { ChatRefScope.normSubject(it.subject) == ChatRefScope.normSubject(target) }
                val scopedDocs = ChatRefScope.accessibleDocs(scopeType, scopeId, subjectName, allDocs, allTodos)
                    .filter { ChatRefScope.normSubject(it.subject) == ChatRefScope.normSubject(target) }
                if (scopedTodos.isEmpty() && scopedDocs.isEmpty()) return ""
                val sb = StringBuilder("【用户 @ 的学科（仅当前目标内可见部分）】$target")
                sb.append("\n【该学科在当前目标内的待办（${scopedTodos.size}）】")
                scopedTodos.forEach { t ->
                    sb.append("\n- #${t.id} ${t.title} · ${statusText(t.status)} · 预计 ${t.estimatedMinutes} 分钟")
                }
                sb.append(docsIndexText(scopedDocs, "【该学科在当前目标内的资料索引】"))
                sb.toString()
            }
            // SUBJECT / TODO：当前范围的 base facts 已覆盖同一学科，不重复、不越权
            else -> ""
        }
    }

    private fun docKindLabel(kind: String): String = when (kind) {
        "summary" -> "完成总结 MD"
        "photo" -> "照片笔记"
        "upload" -> "资料"
        "reference" -> "引用资料"
        else -> kind.ifBlank { "资料" }
    }

    /**
     * 目标级：当前目标 + 全部子待办索引 + 目标相关文档/总结索引（目标 AI 可见范围）。
     * 0.2.13 防上下文溢出：待办多时【全量保留 id 与标题】，对话摘要只展开最近活跃的 [digestLimit] 条，
     * 文档索引也限量，避免 80+ 待办的摘要把上下文顶满、输出预算被挤成半句话。
     */
    suspend fun goalScopeFacts(
        goalId: Long,
        now: Long,
        digestLimit: Int = GOAL_DIGEST_LIMIT,
        docLimit: Int = DOC_INDEX_LIMIT
    ): String {
        val goal = goalRepository.get(goalId) ?: return "（目标 #$goalId 不存在）"
        val todos = todoRepository.getByGoal(goalId)
        val ids = todos.map { it.id }.toSet()
        val docs = workspaceRepository?.getAll().orEmpty().filter { it.goalId == goalId || it.todoId in ids }
        val sb = StringBuilder()
        sb.append("【当前目标】${goal.title}")
        if (goal.description.isNotBlank()) sb.append("：${goal.description.take(160)}")
        goal.deadlineAt?.let { sb.append("；截止 ${dateText(it)}") }
        sb.append("；状态 ${goalStatusText(goal.status)}")
        sb.append("\n【目标下的待办索引（${todos.size}）】")
        if (todos.isEmpty()) sb.append("暂无")
        else {
            val digestIds = if (digestLimit > 0) activeDigestIds(todos, digestLimit) else emptySet()
            todos.forEach { t ->
                sb.append("\n- #${t.id} ${t.title.take(48)} · ${statusText(t.status)} · 学科 ${t.subject.ifBlank { "未分科" }} · ${t.estimatedMinutes} 分钟 · ${t.progressPercent}%")
                if (t.id in digestIds) {
                    val chat = todoChatDigest(t.id)
                    if (chat.isNotBlank()) sb.append("\n  · 对话：$chat")
                }
            }
            val skipped = todos.size - digestIds.size
            if (skipped > 0) sb.append("\n（说明：以上 ${todos.size} 条待办均已列出索引（id 在上方，勿猜）；其中 $skipped 条未附对话摘要。只有需要这些待办的对话细节时才调用 list_todos 按关键词/状态查询，不要因此重复拉取全部清单）")
        }
        sb.append(docsIndexText(docs, "【目标知识索引】", docLimit, docLimit))
        return sb.toString()
    }

    /** 选择展开对话摘要的待办：进行中优先，其次最近更新；其余仍保留 id/标题 */
    private fun activeDigestIds(todos: List<com.tomato.clock.data.db.TodoEntity>, limit: Int): Set<Long> =
        todos.sortedWith(
            compareBy<com.tomato.clock.data.db.TodoEntity>({ if (it.status == 0 || it.status == 1) 0 else 1 }, { -it.updatedAt })
        ).take(limit).map { it.id }.toSet()

    /** 目标级对话：用户主动关联的其他目标（最多 2 个），临时注入其待办与资料索引 */
    suspend fun linkedGoalFacts(goalIds: List<Long>, now: Long): String {
        if (goalIds.isEmpty()) return ""
        return goalIds.distinct().take(2).mapNotNull { id ->
            if (goalRepository.get(id) == null) null
            // 关联目标只是辅助参考：索引全保留，对话摘要只展开少量，避免两个目标把上下文翻倍
            else "【用户主动关联的其他目标（摘要模式）】\n" + goalScopeFacts(id, now, digestLimit = 4, docLimit = 4)
        }.joinToString("\n\n")
    }

    /** 学科级：本学科全部待办索引 + 各自对话摘要 + subjectspace 与知识库索引（学科 AI 可见范围） */
    suspend fun subjectScopeFacts(subjectName: String, now: Long): String {
        val subject = subjectName.trim().ifBlank { "未分学科" }
        val todos = todoRepository.observeTodos().first().filter { it.subject.trim().ifBlank { "未分学科" } == subject }
        val ids = todos.map { it.id }.toSet()
        val docs = workspaceRepository?.getAll().orEmpty().filter { it.todoId in ids || it.subject.trim().ifBlank { "未分学科" } == subject }
        val sb = StringBuilder()
        sb.append("【当前学科】$subject")
        sb.append("\n【学科待办索引（${todos.size}）】")
        if (todos.isEmpty()) sb.append("暂无")
        else {
            val digestIds = activeDigestIds(todos, GOAL_DIGEST_LIMIT)
            todos.forEach { t ->
                sb.append("\n- #${t.id} ${t.title.take(48)} · ${statusText(t.status)} · 目标 ${t.goalId?.let { goalRepository.get(it)?.title } ?: "无"} · ${t.estimatedMinutes} 分钟")
                if (t.id in digestIds) {
                    val chat = todoChatDigest(t.id)
                    if (chat.isNotBlank()) sb.append("\n  · 对话：$chat")
                }
            }
            val skipped = todos.size - digestIds.size
            if (skipped > 0) sb.append("\n（说明：以上 ${todos.size} 条待办均已列出索引（id 在上方，勿猜）；其中 $skipped 条未附对话摘要。只有需要这些待办的对话细节时才调用 list_todos 查询，不要因此重复拉取全部清单）")
        }
        sb.append(docsIndexText(docs, "【学科空间 subjectspace 与知识索引】", DOC_INDEX_LIMIT, DOC_INDEX_LIMIT))
        return sb.toString()
    }

    /** 待办空间（todospace）+ 学习笔记：仅当前待办可读，不泄露其他学科 / 预算 / 作息 */
    private suspend fun todoWorkspaceText(todoId: Long): String {
        val sb = StringBuilder()
        val docs = workspaceRepository?.getByTodo(todoId).orEmpty().filter { it.kind != "summary" }
        if (docs.isNotEmpty()) {
            val lengths = workspaceRepository?.contentLengths().orEmpty()
            sb.append("\n【待办空间 todospace · ${docs.size} 份资料】")
            docs.take(8).forEach { d ->
                val total = lengths[d.id] ?: d.content.length
                sb.append("\n- 文档 #${d.id}《${d.title}》｜${docKindLabel(d.kind)}｜${d.tags.take(60)}｜$total 字: ${oneLine(d.content, 500)}")
            }
            sb.append("\n  （资料正文很长时不要只看摘要：用 read_document {\"docId\":#id,\"offset\":0,\"maxChars\":8000} 分段读取。）")
        }
        val notes = notePhotoRepository?.observeAll()?.first()?.filter { it.todoId == todoId }.orEmpty()
        if (notes.isNotEmpty()) {
            sb.append("\n【学习笔记 · ${notes.size} 条】")
            notes.take(5).forEach { n -> sb.append("\n- ${n.subject.ifBlank { "未标注" }}：${noteDigest(n.aiAnalysis)}") }
        }
        return sb.toString()
    }

    /** 知识文档索引（总结优先）：标题 + 标签 + 摘要，供上层 AI 依据索引调用 */
    private suspend fun docsIndexText(
        docs: List<WorkspaceDocEntity>,
        heading: String,
        maxSummaries: Int = DOC_INDEX_LIMIT,
        maxSources: Int = DOC_INDEX_LIMIT
    ): String {
        // 0.4.5：索引里的「N 字」必须是真实正文长度（列表查询只返回 4000 字预览）
        val lengths = workspaceRepository?.contentLengths().orEmpty()
        fun chars(d: WorkspaceDocEntity): Int = lengths[d.id] ?: d.content.length
        val sb = StringBuilder()
        val sums = docs.filter { it.kind == "summary" }
        val sources = docs.filter { it.kind != "summary" }
        sb.append("\n$heading")
        sb.append("\n· 完成总结（${sums.size}）")
        if (sums.isEmpty()) sb.append("：暂无")
        else {
            sums.take(maxSummaries).forEach { d ->
                sb.append("\n- 文档 #${d.id} [${d.subject.ifBlank { "未分科" }}] ${d.title.take(40)} · ${d.tags.take(60)} · ${chars(d)} 字 · ${oneLine(d.content, 220)}")
            }
            if (sums.size > maxSummaries) sb.append("\n  …另有 ${sums.size - maxSummaries} 份总结未展开（我的文件可查看）")
        }
        sb.append("\n· 资料/笔记（${sources.size}）")
        if (sources.isEmpty()) sb.append("：暂无")
        else {
            sources.take(maxSources).forEach { d ->
                sb.append("\n- 文档 #${d.id} [${d.subject.ifBlank { "未分科" }}] ${d.title.take(40)}（${d.kind}，待办 #${d.todoId ?: "-"}，${chars(d)} 字）: ${oneLine(d.content, 120)}")
            }
            if (sources.size > maxSources) sb.append("\n  …另有 ${sources.size - maxSources} 份资料未展开")
        }
        return sb.toString()
    }

    /** 智能管家：全应用目标 / 学科 / 知识库索引（可调用一切） */
    private suspend fun globalIndexText(): String {
        val sb = StringBuilder()
        val goals = goalRepository.observeAll().first()
        if (goals.isNotEmpty()) sb.append("\n【全应用目标索引】" + goals.joinToString("；") { "${it.title}（${goalStatusText(it.status)}）" })
        val subjects = todoRepository.observeTodos().first().map { it.subject.trim() }.filter { it.isNotEmpty() }.distinct()
        if (subjects.isNotEmpty()) sb.append("\n【学科索引】" + subjects.joinToString("、"))
        sb.append(docsIndexText(workspaceRepository?.getAll().orEmpty(), "【全局知识库索引】"))
        return sb.toString()
    }

    private suspend fun todoChatDigest(todoId: Long): String =
        chatRepository.observeMessages(ChatScope.TODO, todoId, 200).first()
            .filter { !it.compressed && it.role != 2 && it.role != 3 && it.content.isNotBlank() }
            .map { m ->
                // 0.4.14：历史里的原始 [TOOL] 协议不再进入其它 AI 的上下文，避免把它们当成新的调用指令。
                val visible = if (m.role == 0) m.content else ChatTools.visibleText(m.content)
                m.copy(content = visible)
            }
            .filter { it.content.isNotBlank() }
            .takeLast(4)
            .joinToString(" / ") { (if (it.role == 0) "问:" else "答:") + oneLine(it.content, 60) }

    /** 0.4.4 AI 讲题只是原 AI 对话的另一个视图：把同一 scope 的近期对话与当前空间事实带进讲题。 */
    suspend fun lectureConversationFacts(scopeType: Int, scopeId: Long, subjectName: String): String {
        val base = conversationViewFacts(scopeType, scopeId, subjectName, "讲题")
        val learner = runCatching { lectureLearnerBrief() }.getOrDefault("")
        // 0.4.70：学情块放最前，避免被后续 2500 字裁剪掉——讲题策略要据此动态调整
        return listOf(learner, base).filter { it.isNotBlank() }.joinToString("\n\n")
    }

    /**
     * 0.4.70：AI 讲题学情输入——「用户建模数据」（专注/待办/目标/偏难偏易/记忆正确率/薄弱知识点）
     * + 「当日学习表现状态」（今日专注段数/分钟、今日完成待办数、今日状态判断与讲题节奏建议）。
     * 讲题流水线会把这段注进 prompt，让讲师按学情动态调整节奏与细度。
     */
    suspend fun lectureLearnerBrief(now: Long = System.currentTimeMillis()): String {
        val dayStart = startOfDay(now)
        val dayEnd = dayStart + DAY_MS
        val sb = StringBuilder("【学生学情与今日状态】")
        val state = runCatching { userStateExtra() }.getOrDefault("")
        if (state.isNotBlank()) sb.append("\n- 建模数据（实时画像）：").append(state.take(800))
        val sessions = runCatching { pomodoroRepository.observeSessionsInRange(dayStart, dayEnd).first() }.getOrDefault(emptyList())
        val doneSessions = sessions.filter { it.completed }
        val focusMinutes = doneSessions.sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()
        sb.append("\n- 今日专注：").append(doneSessions.size).append(" 段，共 ").append(focusMinutes).append(" 分钟")
        val doneTodos = runCatching {
            todoRepository.observeTodos().first().count { it.completedAt != null && it.completedAt!! in dayStart until dayEnd }
        }.getOrDefault(0)
        val openTodos = runCatching {
            todoRepository.observeTodos().first().count { it.completedAt == null }
        }.getOrDefault(0)
        sb.append("\n- 今日完成待办：").append(doneTodos).append(" 条；当前未完成待办 ").append(openTodos).append(" 条")
        val rhythm = when {
            doneSessions.isEmpty() -> "今日尚未开始专注（可能刚开始学或精力还没进入状态）：放慢节奏，每步只做一个小动作，每句 10–22 字，多铺垫、多给过渡句，先建立信心。"
            focusMinutes < 15 -> "今日专注还不多，可能注意力有限：把步骤拆得更细，句子更短（10–22 字），关键处重复强调，避免一次塞太多信息。"
            focusMinutes < 60 -> "今日已有一段专注，状态尚可：保持正常节奏，重点步骤放慢讲清依据。"
            else -> "今日专注充足、状态在线：可适度精炼，但依然禁止跳步、禁止开场剧透完整过程。"
        }
        sb.append("\n- 今日状态判断与讲题策略建议：").append(rhythm)
        return sb.toString()
    }

    /**
     * 0.4.6 播客也是原 AI 对话的另一个视图：带入同一 scope 的近期对话、当前空间事实，
     * 再补当前 space 的资料节选（todospace / subjectspace / 目标资料 / 知识库）。
     */
    suspend fun podcastConversationFacts(scopeType: Int, scopeId: Long, subjectName: String): String {
        val base = conversationViewFacts(scopeType, scopeId, subjectName, "播客")
        val docs = podcastSpaceDocs(scopeType, scopeId, subjectName)
        return listOf(base, docs).filter { it.isNotBlank() }.joinToString("\n\n")
    }

    private suspend fun conversationViewFacts(scopeType: Int, scopeId: Long, subjectName: String, view: String): String {
        val now = System.currentTimeMillis()
        val facts = when (scopeType) {
            ChatScope.TODO -> todoScopeFacts(scopeId)
            ChatScope.GOAL -> goalScopeFacts(scopeId, now, digestLimit = 4, docLimit = 4)
            ChatScope.SUBJECT -> subjectScopeFacts(subjectName, now)
            ChatScope.USER -> butlerFacts(now)
            ChatScope.BUDGET -> budgetScopeFacts(now)
            ChatScope.HEALTH -> healthFacts(now)
            else -> ""
        }
        val messages = chatRepository.observeMessages(scopeType, scopeId, 80).first()
            .filter { !it.compressed && it.content.isNotBlank() && (it.role == 0 || it.role == 1) }
            .map { m -> m.copy(content = if (m.role == 1) ChatTools.visibleText(m.content) else m.content) }
            .filter { it.content.isNotBlank() }
            .takeLast(12)
        val history = messages.joinToString("\n") {
            (if (it.role == 0) "学生：" else "AI：") + it.content.trim().take(700)
        }.takeLast(6000)
        val sb = StringBuilder()
        if (history.isNotBlank()) {
            sb.append("【同一 AI 对话的近期历史（${view}视图与聊天是同一个对话，下列上下文已共享）】\n")
            sb.append(history).append("\n\n")
        }
        if (facts.isNotBlank()) {
            sb.append("【当前对话所在空间的事实（同一 scope，勿越权）】\n").append(facts.take(6000))
        }
        return sb.toString().trim()
    }

    /** 播客可用空间内的资料节选：只取当前 scope 可见的 docs，不跨待办 / 学科。 */
    private suspend fun podcastSpaceDocs(scopeType: Int, scopeId: Long, subjectName: String): String {
        val repo = workspaceRepository ?: return ""
        val allDocs = repo.getAll()
        val allTodos = todoRepository.observeTodos().first()
        val docs = ChatRefScope.accessibleDocs(scopeType, scopeId, subjectName, allDocs, allTodos)
            .sortedByDescending { it.updatedAt }.take(6)
        if (docs.isEmpty()) return ""
        val lengths = runCatching { repo.contentLengths() }.getOrDefault(emptyMap())
        val sb = StringBuilder("【当前空间的资料节选（用于播客素材）】")
        docs.forEach { d ->
            val total = lengths[d.id] ?: d.content.length
            val n = minOf(total, 4000)
            val body = runCatching { repo.contentSlice(d.id, 0, n) }.getOrNull() ?: d.content.take(n)
            sb.append("\n《").append(d.title.take(60)).append("》｜").append(d.kind).append("｜").append(total).append(" 字\n")
            sb.append(body).append("\n")
        }
        return sb.toString().trim()
    }

    private fun noteDigest(raw: String?): String {
        if (raw.isNullOrBlank()) return "（待分析）"
        return runCatching {
            val o = Json.parseToJsonElement(raw).jsonObject
            val sum = o["summary"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val topics = o["topics"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            listOf(sum, topics.joinToString("、")).filter { it.isNotBlank() }.joinToString("；").ifBlank { oneLine(raw, 160) }
        }.getOrDefault(oneLine(raw, 160))
    }

    private fun oneLine(s: String, max: Int): String =
        s.replace("\n", " ").replace("\r", " ").trim().let { if (it.length <= max) it else it.take(max) + "…" }

    private fun goalStatusText(status: Int): String = when (status) {
        1 -> "已完成"; 2 -> "已放弃"; else -> "进行中"
    }

    fun systemPrompt(role: String, facts: String): String =
        "你是「习刻」App 的智能管家，用中文、简洁、真诚地回复。场景：$role。\n" +
            "分层权限：待办 AI 只使用当前待办与 todospace；学科 AI 可索引本学科全部待办与 subjectspace；目标 AI 可索引该目标下全部内容；智能管家可索引全应用知识库。\n" +
            "只依据下面的数据与对话作答，不要编造不存在的数据。\n" +
            "如用户在对话中提出新的待办，请按约定格式回复；需要进度评估时按约定 JSON 回复。\n\n" +
            "—— 当前数据 ——\n$facts"

    /** 0.4.10：读取前按事实源重建——AI 每一轮看到的都是当前画像，不依赖事件是否刚好触发。 */
    private suspend fun userStateExtra(): String {
        val raw = userStateRepository.get()?.stateJson ?: return ""
        val base = UserStateJson.parseOrNull(raw) ?: return ""
        val fresh = runCatching {
            UserStateModeler.build(
                base, todoRepository, pomodoroRepository,
                goalRepository, sleepRepository, budgetRepository,
                now = System.currentTimeMillis(),
                knowledgeRepository = knowledgeRepository,
                reviewCardRepository = reviewCardRepository,
                reviewLogRepository = reviewLogRepository,
                memoryRepository = memoryRepository
            )
        }.getOrDefault(base)
        // 重建结果与落库版本不同就回写，保证看板 / 首页推荐读到的也是最新画像
        if (fresh != base) {
            val at = System.currentTimeMillis()
            runCatching { userStateRepository.save(fresh.copy(updatedAt = at).toJson(), at) }
        }
        val parts = mutableListOf<String>()
        val f = fresh.focus
        if (f.dailyAvgMinutes > 0 || f.completionRate > 0.0) {
            val peak = f.peakHours.firstOrNull()?.let { " · 高峰 $it" }.orEmpty()
            val rate = "%.0f".format(f.completionRate * 100)
            val plan = "%.0f".format(f.planVsActual * 100)
            parts += "专注：近7天日均 ${f.dailyAvgMinutes} 分钟 · 完成率 $rate%$peak · 实际/计划 $plan%"
        }
        val t = fresh.todoState
        if (t.done7d > 0) parts += "待办：近7天完成 ${t.done7d} 条"
        t.overdue.takeIf { it.isNotEmpty() }?.let { parts += "逾期：" + it.joinToString("、") }
        t.repeatedSkip.takeIf { it.isNotEmpty() }?.let { parts += "反复跳过：" + it.joinToString("、") }
        val g = fresh.goalState
        if (g.active > 0) {
            val nearest = if (g.nearestDeadlineDays >= 0) " · 最近截止 ${g.nearestDeadlineDays} 天" else ""
            val risk = g.atRisk.takeIf { it.isNotEmpty() }?.let { " · 风险：" + it.joinToString("、") } ?: ""
            parts += "目标：进行中 ${g.active} 个$nearest$risk"
        }
        fresh.ability.tooHard.takeIf { it.isNotEmpty() }?.let { parts += "偏难：" + it.joinToString("、") }
        fresh.ability.tooEasy.takeIf { it.isNotEmpty() }?.let { parts += "偏易：" + it.joinToString("、") }
        // 0.4.12：记忆维度 + 能力评分 + 多维度综合评定
        val m = fresh.memory
        if (m.longTermCount > 0) parts += "长期记忆 " + m.longTermCount + " 条" +
            (if (m.memoryTopics.isNotEmpty()) "（" + m.memoryTopics.take(4).joinToString("、") + "）" else "")
        if (m.cardCount > 0) parts += "记忆卡片 " + m.cardCount + " 张 · 待复习 " + m.dueCount + " 张 · 近30天复习 " + m.reviewLogs30d + " 次 / 正确率 " + m.recallRate + "% · 平均稳定 " + m.avgStabilityDays + " 天 · 遗忘 " + m.totalLapses + " 次"
        if (m.knowledgeCount > 0) parts += "知识点 " + m.knowledgeCount + " 个 · 平均掌握 " + m.knowledgeMastery + "%" +
            (if (m.weakKnowledge.isNotEmpty()) " · 薄弱 " + m.weakKnowledge.take(4).joinToString("、") else "") +
            (if (m.strongKnowledge.isNotEmpty()) " · 已掌握 " + m.strongKnowledge.take(4).joinToString("、") else "")
        if (m.score > 0 || m.level.isNotBlank()) parts += "记忆评分 " + m.score + "/100（" + m.level + "）"
        val ab = fresh.ability
        if (ab.score > 0 || ab.level.isNotBlank()) parts += "能力评分 " + ab.score + "/100（" + ab.level + "）" +
            (if (ab.basis.isNotEmpty()) "：" + ab.basis.joinToString("、") else "")
        val ev = fresh.evaluation
        if (ev.dimensionScores.isNotEmpty()) parts += "多维评分：" + ev.dimensionScores.entries.joinToString("、") { it.key + " " + it.value }
        if (ev.overallScore > 0 || ev.level.isNotBlank()) parts += "综合评定 " + ev.overallScore + "/100（" + ev.level + "，数据覆盖 " + ev.confidence + "%）" +
            (if (ev.highlights.isNotEmpty()) " · 强项 " + ev.highlights.joinToString("、") else "") +
            (if (ev.weakSpots.isNotEmpty()) " · 偏弱 " + ev.weakSpots.joinToString("、") else "")
        fresh.performance.weakPoints.takeIf { it.isNotEmpty() }?.let { parts += "薄弱点：" + it.joinToString("、") }
        fresh.performance.strongPoints.takeIf { it.isNotEmpty() }?.let { parts += "强项：" + it.joinToString("、") }
        fresh.constraints.deviceLimits.takeIf { it.isNotEmpty() }?.let { parts += "设备限制：" + it.joinToString("、") }
        return parts.joinToString("；")
    }

    private fun strList(o: JsonObject?, key: String): List<String> =
        o?.get(key)?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()

    private fun statusText(status: Int): String = when (status) {
        1 -> "进行中"
        2 -> "已完成"
        3 -> "已取消"
        4 -> "已过期"
        else -> "待办"
    }

    private fun dateText(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(millis))

    private fun yuan(cents: Long): String = String.format(Locale.CHINA, "%.2f", cents / 100.0)

    private fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun startOfMonth(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    companion object {
        private const val DAY_MS = 86_400_000L
        private const val MAX_REF_DOCS = 4
        private const val MAX_REF_DOC_CHARS = 5000
        /** 0.2.13 上下文预算：大目标（80+ 待办）只展开最近活跃摘要，其余保留索引 */
        private const val GOAL_DIGEST_LIMIT = 10
        private const val DOC_INDEX_LIMIT = 8
    }
}
