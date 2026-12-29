package com.tomato.clock.domain.chat

import com.tomato.clock.ai.web.SearchOutcome
import com.tomato.clock.ai.web.WebSearchClient
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.AiMemoryRepository
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.GoalPlanRepository
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.WorkspaceRepository
import com.tomato.clock.domain.chat.tools.AlarmGateway
import com.tomato.clock.domain.chat.tools.CalendarCreateResult
import com.tomato.clock.domain.chat.tools.CalendarGateway
import com.tomato.clock.domain.chat.tools.DeviceStatusProvider
import com.tomato.clock.domain.chat.tools.FocusStarter
import com.tomato.clock.domain.chat.tools.HealthFactsProvider
import com.tomato.clock.domain.chat.tools.NoteStore
import com.tomato.clock.domain.chat.tools.WidgetRefresher
import com.tomato.clock.domain.chat.tools.formatDeviceStatus
import com.tomato.clock.domain.chat.tools.formatHealthFacts
import com.tomato.clock.domain.chat.tools.safeNoteName
import com.tomato.clock.domain.chat.tools.NOTE_MAX_CHARS
import com.tomato.clock.data.repository.AiMemoryRepositoryImpl
import com.tomato.clock.domain.chat.tools.formatNow
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale

/**
 * 2026-12-27 0.2.6 工具执行器：把 AI 的 [ChatToolCall] 落到仓储上。
 * 只读工具（list_todos 等）立即执行；写入类由确认卡统一触发。
 * 待办 id 解析顺序：显式 id → 标题精确匹配 → 标题包含匹配；待办级对话固定操作当前待办。
 *
 * 2026-12-27 0.2.11 追加感知 / 执行 / 记忆类工具；新增依赖均为可空，旧调用与测试无需改动。
 */
class ChatToolExecutor(
    private val todoRepository: TodoRepository,
    private val goalPlanRepository: GoalPlanRepository? = null,
    private val webSearchClient: WebSearchClient? = null,
    private val deviceStatusProvider: DeviceStatusProvider? = null,
    private val healthFactsProvider: HealthFactsProvider? = null,
    private val calendarGateway: CalendarGateway? = null,
    private val alarmGateway: AlarmGateway? = null,
    private val noteStore: NoteStore? = null,
    private val memoryRepository: AiMemoryRepository? = null,
    private val pomodoroRepository: PomodoroRepository? = null,
    private val focusStarter: FocusStarter? = null,
    private val widgetRefresher: WidgetRefresher? = null,
    /** 0.4.4：read_document 分段读当前可见空间里的资料；null 时工具返回未接入提示 */
    private val workspaceRepository: WorkspaceRepository? = null,
    /** 0.4.37：开始/停止待办与学习工具 */
    private val pomodoroController: com.tomato.clock.domain.chat.tools.PomodoroController? = null,
    private val now: () -> Long
) {

    suspend fun execute(call: ChatToolCall, scopeType: Int, scopeId: Long, subjectName: String = ""): ChatToolResult = try {
        when (call.name) {
            ChatTools.ADD_TODO -> addTodo(call, scopeType, scopeId)
            ChatTools.UPDATE_TODO -> updateTodo(call, scopeType, scopeId)
            ChatTools.SPLIT_TODO_CYCLES -> splitTodoIntoCycles(call, scopeType, scopeId)
            ChatTools.COMPLETE_TODO -> completeTodo(call, scopeType, scopeId)
            ChatTools.DELETE_TODO -> deleteTodo(call, scopeType, scopeId)
            ChatTools.LIST_TODOS -> listTodos(call)
            ChatTools.READ_DOCUMENT -> readDocument(call, scopeType, scopeId, subjectName)
            ChatTools.WEB_SEARCH -> webSearch(call)
            ChatTools.ASK_USER -> ChatToolResult(call, false, "提问由界面选项卡处理")
            ChatTools.SET_GOAL_PROGRESS -> setGoalProgress(call, scopeType, scopeId)
            // —— 0.2.11 感知类 ——
            ChatTools.GET_TIME -> ChatToolResult(call, true, formatNow(now()))
            ChatTools.GET_DEVICE_STATUS -> getDeviceStatus(call)
            ChatTools.GET_HEALTH_DATA -> getHealthData(call)
            // —— 0.2.11 执行类 ——
            ChatTools.QUERY_EVENTS -> queryEvents(call)
            ChatTools.CREATE_EVENT -> createEvent(call)
            ChatTools.SET_ALARM -> setAlarm(call)
            ChatTools.START_TIMER -> startTimer(call)
            ChatTools.START_TODO -> startTodo(call, scopeType, scopeId)
            ChatTools.STOP_TODO -> stopPomodoro(call, "待办")
            ChatTools.START_STUDY -> startStudy(call)
            ChatTools.STOP_STUDY -> stopPomodoro(call, "学习")
            ChatTools.WRITE_NOTE -> writeNote(call)
            ChatTools.READ_NOTE -> readNote(call)
            // —— 0.2.11 记忆类 ——
            ChatTools.SAVE_MEMORY -> saveMemory(call, scopeType, scopeId)
            ChatTools.SEARCH_MEMORY -> searchMemory(call, scopeType, scopeId)
            ChatTools.REFLECT_ON_TASK -> reflectOnTask(call, scopeType, scopeId)
            ChatTools.UPDATE_WIDGET -> updateWidget(call)
            ChatTools.SEARCH_TOOLS -> searchTools(call)
            // 0.2.14：由 ChatViewModel 按当前 scope 检索原始消息（执行器不持有对话仓储）
            ChatTools.SEARCH_HISTORY -> ChatToolResult(call, false, "历史检索由对话上下文处理")
            // 界面型工具由 ChatViewModel 处理，执行器兜底
            ChatTools.REPORT_PROGRESS, ChatTools.CONFIRM_ACTION ->
                ChatToolResult(call, false, "该工具由界面处理")
            ChatTools.TEACH_PROBLEM -> ChatToolResult(call, false, "AI 讲题由对话界面处理")
            ChatTools.GENERATE_PODCAST -> ChatToolResult(call, false, "学习播客由对话界面处理")
            else -> ChatToolResult(call, false, "未知工具 ${call.name}")
        }
    } catch (e: Exception) {
        ChatToolResult(call, false, "执行异常：${e.message ?: "未知错误"}")
    }

    /** 0.2.9 自建联网检索：结果压缩成「标题 / 摘要 / 链接」回灌给模型 */
    private suspend fun webSearch(call: ChatToolCall): ChatToolResult {
        val query = call.str("query").ifBlank { call.str("q") }
        if (query.isEmpty()) return ChatToolResult(call, false, "缺少检索词")
        val limit = (call.int("max") ?: 5).coerceIn(1, 8)
        val client = webSearchClient ?: return ChatToolResult(call, false, "联网检索未接入")
        return when (val outcome = client.search(query, limit)) {
            is com.tomato.clock.ai.web.SearchOutcome.Ok -> {
                if (outcome.hits.isEmpty()) {
                    ChatToolResult(call, true, "没有检索到结果")
                } else {
                    val body = outcome.hits.take(limit).mapIndexed { i, h ->
                        "${i + 1}. ${h.title}\n   ${h.snippet.take(200)}\n   ${h.url}"
                    }.joinToString("\n")
                    ChatToolResult(call, true, "来源 ${outcome.provider}，共 ${outcome.hits.size} 条：\n$body")
                }
            }
            is com.tomato.clock.ai.web.SearchOutcome.Failed ->
                ChatToolResult(call, false, outcome.reason)
            else -> ChatToolResult(call, false, "联网检索暂不可用")
        }
    }

    /**
     * 0.4.4 分段读取资料：按当前对话可见域（todospace / subjectspace / 目标 / 全局）校验权限；
     * 每次最多 12000 字，返回 nextOffset 让模型继续读取，而不是把长文截断后猜。
     */
    private suspend fun readDocument(call: ChatToolCall, scopeType: Int, scopeId: Long, subjectName: String): ChatToolResult {
        val repo = workspaceRepository ?: return ChatToolResult(call, false, "文档仓储未接入，暂时无法读取资料")
        val allDocs = repo.getAll()
        val allTodos = todoRepository.observeTodos().first()
        val docs = ChatRefScope.accessibleDocs(scopeType, scopeId, subjectName, allDocs, allTodos)
        val id = call.int("docId") ?: call.int("id")
        val titleHint = call.str("title")
        val doc = when {
            id != null -> docs.firstOrNull { it.id == id.toLong() }
            titleHint.isNotBlank() -> docs.firstOrNull { it.title.contains(titleHint, ignoreCase = true) }
                ?: docs.firstOrNull { it.title.contains(titleHint.take(8), ignoreCase = true) }
            else -> null
        }
        // 0.4.5：列表里只有正文预览，真实字数必须单独取（否则长文会被当成短文）
        val lengths = repo.contentLengths()
        fun realLength(d: com.tomato.clock.data.db.WorkspaceDocEntity): Int = lengths[d.id] ?: d.content.length
        if (doc == null) {
            val list = docs.take(12).joinToString("\n") { "- #${it.id}《${it.title.take(50)}》｜${realLength(it)} 字" }
            return ChatToolResult(
                call, false,
                (if (id != null || titleHint.isNotBlank()) "当前对话看不到这份资料（不存在或超出可见范围）。" else "缺少 docId。") +
                    if (list.isBlank()) "当前空间没有资料。" else "\n当前可见资料：\n$list"
            )
        }
        val total = realLength(doc)
        if (total <= 0) return ChatToolResult(call, false, "《${doc.title}》没有正文")
        val offset = (call.int("offset") ?: 0).coerceAtLeast(0)
        if (offset >= total) {
            return ChatToolResult(call, true, "《${doc.title}》只有 $total 字，offset=$offset 已到末尾，没有更多内容。")
        }
        val maxChars = (call.int("maxChars") ?: 8000).coerceIn(1_000, 12_000)
        val end = minOf(total, offset + maxChars)
        // SQL 侧切片读取：一次只把这一段放进内存，长文不会撑爆 CursorWindow
        val chunk = repo.contentSlice(doc.id, offset, end - offset)
            ?: return ChatToolResult(call, false, "读取《${doc.title}》失败，请重试")
        if (chunk.isBlank()) return ChatToolResult(call, false, "《${doc.title}》第 [$offset,$end) 段没有内容")
        val header = "《${doc.title}》文档 #${doc.id}｜${doc.kind}｜共 $total 字｜本次读取字符 [$offset,$end)\n"
        val tail = if (end < total) {
            "\n\n[本段未完，还剩 ${total - end} 字。继续读取请调用 read_document {\"docId\":${doc.id},\"offset\":$end,\"maxChars\":$maxChars}]"
        } else "\n\n[已读到文档末尾。]"
        return ChatToolResult(call, true, header + chunk + tail)
    }

    private suspend fun addTodo(call: ChatToolCall, scopeType: Int, scopeId: Long): ChatToolResult {
        val title = call.str("title")
        if (title.isEmpty()) return ChatToolResult(call, false, "缺少标题")
        val minutes = (call.int("minutes") ?: 25).coerceIn(5, 480)
        val goalId = when (scopeType) {
            ChatScope.GOAL -> scopeId
            ChatScope.TODO -> todoRepository.get(scopeId)?.goalId
            else -> null
        }
        val id = todoRepository.addFromChat(title, minutes, parseDate(call.str("date")), goalId, now())
        return ChatToolResult(call, true, "已添加 #$id「$title」（$minutes 分钟）")
    }

    private suspend fun updateTodo(call: ChatToolCall, scopeType: Int, scopeId: Long): ChatToolResult {
        val todo = resolve(call, scopeType, scopeId)
            ?: return ChatToolResult(call, false, "没找到要修改的待办")
        val applied = mutableListOf<String>()
        val newTitle = call.str("newTitle")
        if (newTitle.isNotEmpty() && newTitle != todo.title) {
            todoRepository.rename(todo.id, newTitle, now())
            applied += "标题→$newTitle"
        }
        call.int("minutes")?.let {
            val m = it.coerceIn(5, 480)
            todoRepository.adjustMinutes(todo.id, m, now())
            applied += "时长 $m 分钟"
        }
        val date = call.str("date")
        if (date.isNotEmpty()) {
            parseDate(date)?.let {
                todoRepository.reschedule(todo.id, it, now())
                applied += "日期 $date"
            }
        }
        call.int("progress")?.let {
            val p = it.coerceIn(0, 100)
            todoRepository.setProgress(todo.id, p, now())
            applied += "进度 $p%"
        }
        return if (applied.isEmpty()) {
            ChatToolResult(call, false, "没有需要修改的字段")
        } else {
            ChatToolResult(call, true, "#${todo.id}「${todo.title}」已更新：" + applied.joinToString("、"))
        }
    }

    /**
     * 0.4.15：把一条过长待办拆成多轮短待办并接入番茄循环。
     * 缺少每轮时长/休息时长就拒绝并明确要求先向用户确认——不在执行器里擅自猜用户的偏好。
     */
    private suspend fun splitTodoIntoCycles(call: ChatToolCall, scopeType: Int, scopeId: Long): ChatToolResult {
        val focus = call.int("focusMinutes") ?: call.int("focus_minutes") ?: call.int("minutesPerCycle")
            ?: return ChatToolResult(call, false, "缺少 focusMinutes（每轮专注分钟数）。请先用 ask_user_question 问用户想把每轮专注压到多少分钟")
        val rest = call.int("breakMinutes") ?: call.int("break_minutes") ?: call.int("restMinutes")
            ?: return ChatToolResult(call, false, "缺少 breakMinutes（轮间休息分钟数）。请先用 ask_user_question 问用户中途想休息多久（可用 0 表示不休息）")
        val todo = resolve(call, scopeType, scopeId)
            ?: return ChatToolResult(call, false, "没找到要拆解的待办；请先用 list_todos 确认 id")
        val result = todoRepository.splitIntoCycles(todo.id, focus, rest, now())
        return ChatToolResult(call, result.ok, result.message)
    }

    private suspend fun completeTodo(call: ChatToolCall, scopeType: Int, scopeId: Long): ChatToolResult {
        val todo = resolve(call, scopeType, scopeId)
            ?: return ChatToolResult(call, false, "没找到要完成的待办")
        todoRepository.changeStatus(todo.id, 2, now())
        return ChatToolResult(call, true, "#${todo.id}「${todo.title}」已标记完成")
    }

    private suspend fun deleteTodo(call: ChatToolCall, scopeType: Int, scopeId: Long): ChatToolResult {
        val todo = resolve(call, scopeType, scopeId)
            ?: return ChatToolResult(call, false, "没找到要删除的待办")
        todoRepository.remove(todo.id)
        return ChatToolResult(call, true, "#${todo.id}「${todo.title}」已删除")
    }

    private suspend fun listTodos(call: ChatToolCall): ChatToolResult {
        val keyword = call.str("keyword")
        val status = call.str("status").ifBlank { "active" }
        val limit = (call.int("limit") ?: 20).coerceIn(1, 50)
        val all = todoRepository.observeTodos().first()
        val filtered = all.asSequence()
            .filter {
                when (status) {
                    "done" -> it.status == 2
                    "all" -> true
                    else -> it.status == 0 || it.status == 1
                }
            }
            .filter { keyword.isEmpty() || it.title.contains(keyword, ignoreCase = true) }
            .take(limit)
            .map { t ->
                "#${t.id} ${t.title} · ${statusText(t.status)} · 预计 ${t.estimatedMinutes} 分钟" +
                    (t.progressPercent.takeIf { p -> p > 0 }?.let { p -> " · 进度 $p%" } ?: "") +
                    (if (t.cycleTotal > 1) " · 番茄循环 ${t.cycleIndex}/${t.cycleTotal}（已完成${if (t.status == 2) t.cycleIndex else (t.cycleIndex - 1).coerceAtLeast(0)}轮，还剩${t.cycleTotal - if (t.status == 2) t.cycleIndex else (t.cycleIndex - 1).coerceAtLeast(0)}轮，轮间休息${t.cycleBreakMinutes}分钟）" else "")
            }
            .toList()
        val body = if (filtered.isEmpty()) "没有符合条件的待办" else filtered.joinToString("\n")
        return ChatToolResult(call, true, "共 ${filtered.size} 条：\n$body")
    }

    private suspend fun setGoalProgress(call: ChatToolCall, scopeType: Int, scopeId: Long): ChatToolResult {
        val goalId = (call.int("goalId")?.toLong())
            ?: (if (scopeType == ChatScope.GOAL) scopeId else null)
            ?: return ChatToolResult(call, false, "缺少 goalId，无法更新目标进度")
        val percent = (call.int("percent") ?: 0).coerceIn(0, 100)
        val repo = goalPlanRepository ?: return ChatToolResult(call, false, "目标计划仓储未就绪")
        repo.updateAbility(goalId, percent, "对话工具更新", now())
        return ChatToolResult(call, true, "目标 #$goalId 进度已更新为 $percent%")
    }


    // ———————— 0.2.11 感知类 ————————
    private suspend fun getDeviceStatus(call: ChatToolCall): ChatToolResult {
        val provider = deviceStatusProvider ?: return ChatToolResult(call, false, "设备状态读取未接入")
        return try {
            ChatToolResult(call, true, formatDeviceStatus(provider.read()))
        } catch (e: Exception) {
            ChatToolResult(call, false, "读取设备状态失败：${e.message ?: "未知错误"}")
        }
    }

    private suspend fun getHealthData(call: ChatToolCall): ChatToolResult {
        val provider = healthFactsProvider ?: return ChatToolResult(call, false, "健康数据读取未接入")
        return try {
            ChatToolResult(call, true, formatHealthFacts(provider.read()))
        } catch (e: Exception) {
            ChatToolResult(call, false, "读取健康数据失败：${e.message ?: "未知错误"}（可能未授权 Health Connect）")
        }
    }

    // ———————— 0.2.11 执行类 ————————
    private suspend fun queryEvents(call: ChatToolCall): ChatToolResult {
        val gateway = calendarGateway ?: return ChatToolResult(call, false, "系统日历未接入")
        if (!gateway.canRead()) return ChatToolResult(call, false, "未授予日历读取权限，请到系统设置授权后再试")
        val days = (call.int("days") ?: 7).coerceIn(1, 60)
        val limit = (call.int("limit") ?: 10).coerceIn(1, 30)
        val start = now()
        val end = start + days * 86_400_000L
        val events = try {
            gateway.query(start, end, limit)
        } catch (e: Exception) {
            return ChatToolResult(call, false, "查询日历失败：${e.message ?: "未知错误"}")
        }
        if (events.isEmpty()) return ChatToolResult(call, true, "未来 $days 天没有日程")
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
        val lines = events.take(limit).joinToString("\n") { e ->
            "- ${fmt.format(java.util.Date(e.startAt))}–${fmt.format(java.util.Date(e.endAt))} ${e.title}"
        }
        return ChatToolResult(call, true, "未来 $days 天共 ${events.size} 条日程：\n$lines")
    }

    private suspend fun createEvent(call: ChatToolCall): ChatToolResult {
        val gateway = calendarGateway ?: return ChatToolResult(call, false, "系统日历未接入")
        val title = call.str("title")
        if (title.isEmpty()) return ChatToolResult(call, false, "缺少日程标题")
        val start = parseDateTime(call.str("date"), call.str("time"))
            ?: return ChatToolResult(call, false, "日期或时间格式不正确（date=yyyy-MM-dd，time=HH:mm）")
        val minutes = (call.int("minutes") ?: 60).coerceIn(5, 1440)
        return try {
            when (val r = gateway.create(title, start, start + minutes * 60_000L, call.str("detail"))) {
                is CalendarCreateResult.Created -> ChatToolResult(call, true, r.message)
                is CalendarCreateResult.NeedPermission -> ChatToolResult(call, false, r.message)
                is CalendarCreateResult.Failed -> ChatToolResult(call, false, r.message)
            }
        } catch (e: Exception) {
            ChatToolResult(call, false, "创建日程失败：${e.message ?: "未知错误"}")
        }
    }

    private fun setAlarm(call: ChatToolCall): ChatToolResult {
        val gateway = alarmGateway ?: return ChatToolResult(call, false, "系统闹钟未接入")
        val time = call.str("time")
        if (time.isEmpty()) return ChatToolResult(call, false, "缺少闹钟时间（HH:mm）")
        val at = parseDateTime(call.str("date"), time)
            ?: return ChatToolResult(call, false, "闹钟时间格式不正确（time=HH:mm，date=yyyy-MM-dd 或空）")
        return try {
            ChatToolResult(call, true, gateway.setAlarm(at, call.str("label")))
        } catch (e: Exception) {
            ChatToolResult(call, false, "设置闹钟失败：${e.message ?: "未知错误"}")
        }
    }

    private suspend fun startTimer(call: ChatToolCall): ChatToolResult {
        val minutes = (call.int("minutes") ?: 25).coerceIn(5, 180)
        val starter = focusStarter ?: return ChatToolResult(call, false, "番茄计时未接入")
        return try {
            ChatToolResult(call, true, starter.start(minutes, call.str("title")))
        } catch (e: Exception) {
            ChatToolResult(call, false, "启动计时失败：${e.message ?: "未知错误"}")
        }
    }

    /** 0.4.37：开始某条待办的番茄专注（绑定待办；进行中由应用内状态机驱动） */
    private suspend fun startTodo(call: ChatToolCall, scopeType: Int, scopeId: Long): ChatToolResult {
        val controller = pomodoroController ?: return ChatToolResult(call, false, "番茄钟控制未接入")
        val todo = resolve(call, scopeType, scopeId)
            ?: return ChatToolResult(call, false, "没找到要开始的待办；请先用 list_todos 确认 id")
        return try {
            val msg = controller.startTodo(todo.id, call.int("minutes"))
            ChatToolResult(call, true, msg)
        } catch (e: Exception) {
            ChatToolResult(call, false, "开始待办专注失败：${e.message ?: "未知错误"}")
        }
    }

    /** 0.4.37：开始自由学习专注（不绑定待办） */
    private suspend fun startStudy(call: ChatToolCall): ChatToolResult {
        val controller = pomodoroController ?: return ChatToolResult(call, false, "番茄钟控制未接入")
        return try {
            ChatToolResult(call, true, controller.startStudy(call.int("minutes"), call.str("title")))
        } catch (e: Exception) {
            ChatToolResult(call, false, "开始学习失败：${e.message ?: "未知错误"}")
        }
    }

    /** 0.4.37：停止当前专注/学习（提前结束，不足 1 分钟不计入统计） */
    private suspend fun stopPomodoro(call: ChatToolCall, label: String): ChatToolResult {
        val controller = pomodoroController ?: return ChatToolResult(call, false, "番茄钟控制未接入")
        return try {
            ChatToolResult(call, true, controller.stop())
        } catch (e: Exception) {
            ChatToolResult(call, false, "停止${label}失败：${e.message ?: "未知错误"}")
        }
    }

    private suspend fun writeNote(call: ChatToolCall): ChatToolResult {
        val store = noteStore ?: return ChatToolResult(call, false, "本地笔记未接入")
        val name = call.str("name")
        val content = call.str("content")
        if (name.isEmpty()) return ChatToolResult(call, false, "缺少笔记名")
        if (content.isEmpty()) return ChatToolResult(call, false, "缺少笔记正文")
        return try {
            store.write(name, content)
            ChatToolResult(call, true, "已保存笔记「${safeNoteName(name) ?: name}」（${content.take(NOTE_MAX_CHARS).length} 字）")
        } catch (e: Exception) {
            ChatToolResult(call, false, "保存笔记失败：${e.message ?: "未知错误"}")
        }
    }

    private suspend fun readNote(call: ChatToolCall): ChatToolResult {
        val store = noteStore ?: return ChatToolResult(call, false, "本地笔记未接入")
        val name = call.str("name")
        if (name.isEmpty()) return ChatToolResult(call, false, "缺少笔记名")
        val text = store.read(name)
            ?: return ChatToolResult(call, false, "没有找到笔记「${safeNoteName(name) ?: name}」")
        return ChatToolResult(call, true, "笔记「${safeNoteName(name) ?: name}」：\n$text")
    }

    // ———————— 0.2.11 记忆类 ————————
    private suspend fun saveMemory(call: ChatToolCall, scopeType: Int, scopeId: Long): ChatToolResult {
        val repo = memoryRepository ?: return ChatToolResult(call, false, "长期记忆未接入")
        val content = call.str("content")
        if (content.isEmpty()) return ChatToolResult(call, false, "缺少要记住的内容")
        val key = call.str("key")
        return try {
            val existed = repo.save(scopeType, scopeId, key, content, now())
            val label = AiMemoryRepositoryImpl.normalizeKey(key, content)
            ChatToolResult(call, true, (if (existed) "已更新长期记忆" else "已保存长期记忆") + "「$label」")
        } catch (e: Exception) {
            ChatToolResult(call, false, "保存长期记忆失败：${e.message ?: "未知错误"}")
        }
    }

    private suspend fun searchMemory(call: ChatToolCall, scopeType: Int, scopeId: Long): ChatToolResult {
        val repo = memoryRepository ?: return ChatToolResult(call, false, "长期记忆未接入")
        val query = call.str("query")
        val limit = (call.int("limit") ?: 5).coerceIn(1, 10)
        return try {
            val local = repo.search(scopeType, scopeId, query, limit)
            val global = if (scopeType != ChatScope.USER) repo.search(ChatScope.USER, 0L, query, limit) else emptyList()
            val merged = (local + global).distinctBy { it.id }.sortedByDescending { it.updatedAt }.take(limit)
            if (merged.isEmpty()) ChatToolResult(call, true, "没有找到相关长期记忆")
            else ChatToolResult(call, true, "长期记忆（${merged.size} 条）：\n" + merged.joinToString("\n") { "- ${it.key}：${it.content}" })
        } catch (e: Exception) {
            ChatToolResult(call, false, "检索长期记忆失败：${e.message ?: "未知错误"}")
        }
    }

    private suspend fun reflectOnTask(call: ChatToolCall, scopeType: Int, scopeId: Long): ChatToolResult {
        val repo = memoryRepository ?: return ChatToolResult(call, false, "长期记忆未接入")
        val todo = resolve(call, scopeType, scopeId) ?: return ChatToolResult(call, false, "没找到要复盘的任务")
        val pomo = pomodoroRepository ?: return ChatToolResult(call, false, "专注记录未接入")
        val sessions = pomo.observeSessions().first().filter { it.todoId == todo.id && it.completed }
        val actual = sessions.sumOf {
            (((it.endedAt ?: it.startedAt) - it.startedAt).coerceAtLeast(0) / 60_000L).toInt()
        }
        val planned = todo.estimatedMinutes.coerceAtLeast(0)
        val ratio = if (planned > 0) actual * 100 / planned else 0
        val verdict = when {
            sessions.isEmpty() -> "还没有完成的专注记录，建议先完成一次再复盘。"
            ratio > 130 -> "实际比计划多花 ${ratio - 100}%，下次对同类任务估时上调约 ${actual - planned} 分钟。"
            ratio < 70 -> "实际比计划快 ${100 - ratio}%，这部分时间可以留给复习或休息。"
            else -> "实际与计划基本相符，估时准确度不错。"
        }
        val summary = "复盘「${todo.title}」：计划 $planned 分钟，实际专注 $actual 分钟（${sessions.size} 段），偏差 ${ratio - 100}%。$verdict"
        return try {
            repo.save(scopeType, scopeId, "复盘#${todo.id} ${todo.title}", summary, now())
            ChatToolResult(call, true, "$summary（已写入长期记忆）")
        } catch (e: Exception) {
            ChatToolResult(call, false, "写入复盘失败：${e.message ?: "未知错误"}")
        }
    }

    private suspend fun updateWidget(call: ChatToolCall): ChatToolResult {
        val refresher = widgetRefresher ?: return ChatToolResult(call, false, "小组件刷新未接入")
        return try {
            ChatToolResult(call, true, refresher.refresh())
        } catch (e: Exception) {
            ChatToolResult(call, false, "刷新小组件失败：${e.message ?: "未知错误"}")
        }
    }
    /** 0.2.12 长尾工具加载：返回匹配的完整参数定义，模型下一批即可调用 */
    private fun searchTools(call: ChatToolCall): ChatToolResult {
        val query = call.str("query").ifBlank { call.str("q") }
        val hits = ChatTools.searchToolDefinitions(query)
        if (hits.isEmpty()) {
            return ChatToolResult(call, true, "没有匹配「$query」的长尾工具。可检索：设备状态、健康数据、日历、闹钟、番茄计时、笔记、长期记忆、任务复盘、小组件。")
        }
        val text = hits.joinToString("\n") { (_, line) -> "- $line" }
        return ChatToolResult(call, true, "已加载 ${hits.size} 个长尾工具（下一批可直接调用）：\n$text")
    }

    private fun parseDateTime(date: String, time: String): Long? {
        val parts = time.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return runCatching {
            val zone = ZoneId.systemDefault()
            val day = if (date.isBlank()) LocalDate.now(zone) else LocalDate.parse(date.trim())
            var millis = LocalDateTime.of(day, LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()
            if (date.isBlank() && millis <= now()) millis += 86_400_000L   // 只给时间且已过，顺延到明天
            millis
        }.getOrNull()
    }
    private suspend fun resolve(call: ChatToolCall, scopeType: Int, scopeId: Long): TodoEntity? {
        if (scopeType == ChatScope.TODO) return todoRepository.get(scopeId)
        call.int("id")?.let { id -> todoRepository.get(id.toLong())?.let { return it } }
        val title = call.str("title")
        if (title.isEmpty()) return null
        val all = todoRepository.observeTodos().first()
        return all.firstOrNull { it.title.trim() == title }
            ?: all.firstOrNull { it.title.contains(title, ignoreCase = true) }
    }

    private fun statusText(status: Int): String = when (status) {
        1 -> "进行中"
        2 -> "已完成"
        3 -> "已取消"
        4 -> "已过期"
        else -> "待办"
    }

    private fun parseDate(date: String): Long? {
        if (date.isBlank()) return null
        return runCatching {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).apply { isLenient = false }
            val d = fmt.parse(date.trim()) ?: return@runCatching null
            val cal = Calendar.getInstance().apply { time = d }
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            cal.timeInMillis
        }.getOrNull()
    }
}
