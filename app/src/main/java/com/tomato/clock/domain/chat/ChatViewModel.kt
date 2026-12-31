package com.tomato.clock.domain.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.AiStreamEvent
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.data.db.ChatMessageEntity
import com.tomato.clock.data.repository.AiMemoryRepository
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.WorkspaceRepository
import com.tomato.clock.domain.state.StateEvent
import com.tomato.clock.domain.state.StateUpdater
import com.tomato.clock.domain.termux.CommandPipeline
import com.tomato.clock.domain.termux.ExecResult
import com.tomato.clock.domain.termux.PlannedCommand
import com.tomato.clock.domain.termux.TerminalRunState
import com.tomato.clock.domain.termux.TermuxAiAdvisor
import com.tomato.clock.domain.chat.tools.AlarmGateway
import com.tomato.clock.domain.chat.tools.CalendarGateway
import com.tomato.clock.domain.chat.tools.DeviceStatusProvider
import com.tomato.clock.domain.chat.tools.FocusStarter
import com.tomato.clock.domain.chat.tools.HealthFactsProvider
import com.tomato.clock.domain.chat.tools.NoteStore
import com.tomato.clock.domain.chat.tools.WidgetRefresher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 021 §3.5 对话状态 */
sealed interface ChatUiState {
    data object Idle : ChatUiState
    data object Sending : ChatUiState
    data class Error(val message: String, val retryable: Boolean = true) : ChatUiState
}

/** 流式生成中的临时草稿：content 已剥掉 [TODO]/[PROGRESS]/[TOOL] 标记行；最终完成后落库为 ChatMessageEntity */
data class StreamingDraft(
    val content: String = "",
    val reasoning: String = ""
)

/** AI 一轮规划出的写入类工具：等待用户在确认卡上「全部执行」 */
data class ChatToolPlan(
    val calls: List<ChatToolCall>,
    val prefetched: List<ChatToolResult> = emptyList(),
    /** 0.2.17：触发这批工具的 assistant 消息 id（确认执行后把实际结果写回该消息的 toolTrace） */
    val sourceMessageId: Long? = null
)

/** 0.3.0：AI 讲题页请求——用户选中 /AI 讲题 技能，或 AI 调用 teach_problem 工具后打开 */
data class ChatLectureRequest(val id: Long, val question: String, val subject: String = "")

/** 0.4.6：学习播客请求——AI 调用 generate_podcast 工具或用户明说「生成播客」后打开播客视图 */
data class ChatPodcastRequest(val id: Long, val topic: String = "")

/** AI 主动提问：等待用户在选项卡里选择/填写 */
data class ChatAskState(val questions: List<AskQuestion>)

/** 0.2.11 confirm_action：通用确认卡片，等用户确认/取消后把回执回灌给 AI */
data class ChatConfirmActionState(val call: ChatToolCall, val request: ChatConfirmRequest)

/** 0.2.13 自动续写期间的内存累积：未落库的已生成片段 + 累计 token */
private data class ChatContinuationCarry(
    val partial: String = "",
    val reasoning: String = "",
    val completionTokens: Int = 0,
    val reasoningTokens: Int = 0
)

/**
 * 021 T4/T5/T6：待办级 + 总管家共用对话 VM。
 * - send：追加 user → 按需注入上下文 → AI → 解析 [TODO]/[PROGRESS] 标记 → 追加 assistant → 压缩检查
 * - 本地「加待办:标题」通道不经 AI（离线可用）
 * - confirmSuggestedTodo 确认落库（目标对话自动带 goalId）；confirmProgress 写 progressPercent（null→本地估算）
 */
class ChatViewModel(
    private val scopeType: Int,
    private val scopeId: Long,
    private val chatRepository: ChatRepository,
    private val contextAssembler: ContextAssembler,
    private val aiClient: AiClient,
    private val todoRepository: TodoRepository,
    private val pomodoroRepository: PomodoroRepository,
    private val now: () -> Long
    , private val stateUpdater: StateUpdater? = null,
    /** 学科级对话的学科名（其他 scope 为空串） */
    private val subjectName: String = "",
    /** /终端命令：AI 用 Termux 完成任务（规划 → 对话内工具卡 → 确认 → 执行） */
    private val termuxAiAdvisor: TermuxAiAdvisor? = null,
    private val commandPipeline: CommandPipeline? = null,
    /** 2026-12-27 0.2.6：对话工具更新目标进度 */
    private val goalPlanRepository: com.tomato.clock.data.repository.GoalPlanRepository? = null,
    /** 2026-12-27 0.2.9：对话内 [TOOL] web_search 走自建检索（Tavily/博查/免 Key 源） */
    private val webSearchClient: com.tomato.clock.ai.web.WebSearchClient? = null,
    /** 0.2.11 感知 / 执行 / 记忆类工具桥（均可选，未接时返回可读提示） */
    private val deviceStatusProvider: DeviceStatusProvider? = null,
    private val healthFactsProvider: HealthFactsProvider? = null,
    private val calendarGateway: CalendarGateway? = null,
    private val alarmGateway: AlarmGateway? = null,
    private val noteStore: NoteStore? = null,
    private val memoryRepository: AiMemoryRepository? = null,
    private val focusStarter: FocusStarter? = null,
    /** 0.4.37：开始/停止待办与学习工具 */
    private val pomodoroController: com.tomato.clock.domain.chat.tools.PomodoroController? = null,
    private val widgetRefresher: WidgetRefresher? = null,
    /** 0.4.4：read_document 的分段读取数据源 */
    private val workspaceRepository: WorkspaceRepository? = null
) : ViewModel() {

    private val toolExecutor by lazy {
        ChatToolExecutor(
            todoRepository = todoRepository,
            goalPlanRepository = goalPlanRepository,
            webSearchClient = webSearchClient,
            deviceStatusProvider = deviceStatusProvider,
            healthFactsProvider = healthFactsProvider,
            calendarGateway = calendarGateway,
            alarmGateway = alarmGateway,
            noteStore = noteStore,
            memoryRepository = memoryRepository,
            pomodoroRepository = pomodoroRepository,
            focusStarter = focusStarter,
            pomodoroController = pomodoroController,
            widgetRefresher = widgetRefresher,
            workspaceRepository = workspaceRepository,
            now = now
        )
    }

    /** 0.2.12 本轮通过 search_tools 已加载的长尾工具（新用户消息时清空） */
    private val loadedToolNames = mutableSetOf<String>()

    /** 0.2.14：同一 Agent 回合内跨工具轮次的工具结果累积（下一用户消息才清空）；避免后一轮丢掉前一轮的发现 */
    private val turnToolTranscript = StringBuilder()

    /** 0.4.14：本轮已经成功的写入调用指纹。模型在同轮重复提议时直接跳过，避免重复删除/新增。 */
    private val executedMutationFingerprints = mutableSetOf<String>()

    /** 本轮 AI 的系统提示词（确认执行后继续同一轮时复用） */
    @Volatile
    private var lastSystemPrompt: String = ""

    /** 本轮可操作的待办 id（进度评估目标） */
    private var lastValidMentionIds: List<Long> = emptyList()

    private val _toolPlan = MutableStateFlow<ChatToolPlan?>(null)
    val toolPlan: StateFlow<ChatToolPlan?> = _toolPlan

    /** 0.3.0：讲题页请求（ChatScreen 观察后跳转讲题页，再 consume；防止返回时重复打开） */
    private val _lectureRequest = MutableStateFlow<ChatLectureRequest?>(null)
    val lectureRequest: StateFlow<ChatLectureRequest?> = _lectureRequest
    private var lectureRequestSeq = 0L

    /** 0.4.6：学习播客请求（沿用当前对话与当前 space 的上下文） */
    private val _podcastRequest = MutableStateFlow<ChatPodcastRequest?>(null)
    val podcastRequest: StateFlow<ChatPodcastRequest?> = _podcastRequest
    private var podcastRequestSeq = 0L

    private val _ask = MutableStateFlow<ChatAskState?>(null)
    val ask: StateFlow<ChatAskState?> = _ask

    /** 0.2.11 report_progress：长任务进度卡 */
    private val _taskProgress = MutableStateFlow<ChatTaskProgress?>(null)
    val taskProgress: StateFlow<ChatTaskProgress?> = _taskProgress

    /** 0.2.11 confirm_action：等待用户授权的通用确认卡 */
    private val _confirmAction = MutableStateFlow<ChatConfirmActionState?>(null)
    val confirmAction: StateFlow<ChatConfirmActionState?> = _confirmAction

    val messages: StateFlow<List<ChatMessageEntity>> =
        chatRepository.observeMessages(scopeType, scopeId, 200)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow<ChatUiState>(ChatUiState.Idle)
    val uiState: StateFlow<ChatUiState> = _uiState

    private val _streaming = MutableStateFlow<StreamingDraft?>(null)
    val streaming: StateFlow<StreamingDraft?> = _streaming

    /** 0.2.14 Agent 运行态提示：正在思考 / 执行查询工具 / 整理总结；非 Sending 时为 null */
    private val _agentActivity = MutableStateFlow<String?>(null)
    val agentActivity: StateFlow<String?> = _agentActivity

    /** 当前生成/工具循环所属任务：stop() 只取消它，不影响 StateFlow 等其余子协程 */
    private var activeRun: Job? = null
    /** 0.4.18：当前流式回合所属会话，停止时用于把已生成的半截草稿落库 */
    private var activeRunScope: Pair<Int, Long>? = null

    private val _suggestion = MutableStateFlow<TodoSuggestion?>(null)
    val suggestion: StateFlow<TodoSuggestion?> = _suggestion

    private val _progress = MutableStateFlow<Pair<Long, ProgressEval>?>(null)
    val progressEval: StateFlow<Pair<Long, ProgressEval>?> = _progress

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    // 2026-12-27：目标对话可手动引入其他目标（最多 2 个）的上下文
    private val _linkedGoalIds = MutableStateFlow<List<Long>>(emptyList())
    val linkedGoalIds: StateFlow<List<Long>> = _linkedGoalIds

    fun toggleLinkedGoal(goalId: Long) {
        val cur = _linkedGoalIds.value
        _linkedGoalIds.value = when {
            goalId in cur -> cur - goalId
            cur.size >= 2 -> cur.drop(1) + goalId
            else -> cur + goalId
        }
    }

    /** 对话回退：把被回退的用户原文交回输入框重新编辑（屏幕消费后置 null） */
    private val _pendingEditText = MutableStateFlow<String?>(null)
    val pendingEditText: StateFlow<String?> = _pendingEditText

    fun consumeEditText() { _pendingEditText.value = null }

    private var lastUserText: String? = null

    fun consumeLectureRequest() { _lectureRequest.value = null }
    fun consumePodcastRequest() { _podcastRequest.value = null }

    fun clearNotice() { _notice.value = null }
    fun dismissSuggestion() { _suggestion.value = null }
    fun dismissProgress() { _progress.value = null }
    fun dismissTaskProgress() { _taskProgress.value = null }

    fun retry() { lastUserText?.let { send(it, retry = true) } }

    /**
     * 0.2.14 Agent UX：停止当前回合的流式生成 / 多轮工具循环。
     * 已落库的消息和已执行写入不回滚；等待用户确认的卡片不在 Sending，不受影响。
     * 0.4.18：已生成的非空草稿会落库保留（标注「已停止生成」），不再让用户看到的内容白白消失。
     */
    fun stop() {
        if (_uiState.value !is ChatUiState.Sending) return
        val draft = _streaming.value
        val runScope = activeRunScope
        activeRun?.cancel()
        activeRun = null
        activeRunScope = null
        _streaming.value = null
        _agentActivity.value = null
        _uiState.value = ChatUiState.Idle
        _notice.value = "已停止本轮处理"
        val partial = draft?.content?.trim().orEmpty()
        if (partial.isNotEmpty() && runScope != null) {
            viewModelScope.launch {
                runCatching {
                    chatRepository.append(
                        runScope.first, runScope.second, ChatRoles.ASSISTANT,
                        partial + "\n\n（已停止生成）", now(),
                        reasoning = draft?.reasoning?.trim().orEmpty()
                    )
                }
            }
        }
    }

    fun send(text: String, retry: Boolean = false) {
        val trimmed = text.trim()
        // 0.4.6 统一意图路由：/AI 讲题、/学习播客 和自然语言「这题怎么做」「生成播客」都走同一条路，
        // 先把用户消息写进当前对话，再把当前对话与 space 作为该 AI 视图的上下文，结果也会写回同一对话。
        val routedIntent = ChatIntentRouter.detect(trimmed)
        if (routedIntent != null) {
            if (_uiState.value is ChatUiState.Sending) return
            viewModelScope.launch {
                chatRepository.append(scopeType, scopeId, ChatRoles.USER, trimmed, now())
                when (routedIntent) {
                    is ChatIntent.Lecture -> {
                        chatRepository.append(
                            scopeType, scopeId, ChatRoles.ASSISTANT,
                            "已切到 AI 讲题视图，沿用本对话的历史与资料；讲完后我会把要点带回这里。", now()
                        )
                        _lectureRequest.value = ChatLectureRequest(++lectureRequestSeq, routedIntent.question, subjectName)
                    }
                    is ChatIntent.Podcast -> {
                        chatRepository.append(
                            scopeType, scopeId, ChatRoles.ASSISTANT,
                            "已切到学习播客视图，沿用本对话与当前空间资料；生成完会写回这里。", now()
                        )
                        _podcastRequest.value = ChatPodcastRequest(++podcastRequestSeq, routedIntent.topic)
                    }
                }
            }
            return
        }
        // /终端命令：不在命令台里手写 shell，而是在对话流中显示终端工具卡（AI 规划→确认→执行）
        if (scopeType == ChatScope.USER) {
            val terminalIntent = ChatSkills.commandIntent(trimmed)
            if (terminalIntent != null) {
                if (_uiState.value is ChatUiState.Sending) return
                startTerminalFlow(trimmed, terminalIntent)
                return
            }
        }
        // /技能 的紧凑 token（/拆解任务 等）发送时展开为完整 prompt
        val raw = ChatSkills.expandSkillTokens(trimmed, scopeType)
        if (raw.isEmpty() || _uiState.value is ChatUiState.Sending) return
        activeRunScope = scopeType to scopeId
        activeRun = viewModelScope.launch {
            // 1) 本地「加待办:标题」通道（不经 AI，离线可用）
            val m = LOCAL_ADD.matchEntire(raw)
            if (m != null) {
                val title = m.groupValues[1].trim()
                val goalId = when (scopeType) {
                    ChatScope.GOAL -> scopeId
                    ChatScope.TODO -> todoRepository.get(scopeId)?.goalId
                    else -> null
                }
                todoRepository.addFromChat(title, 25, null, goalId, now())
                chatRepository.append(scopeType, scopeId, ChatRoles.USER, raw, now())
                chatRepository.append(
                    scopeType, scopeId, ChatRoles.ASSISTANT,
                    "已添加待办「$title」（预计 25 分钟）。", now()
                )
                _uiState.value = ChatUiState.Idle
                return@launch
            }
            val sending = _uiState.value is ChatUiState.Sending
            if (sending) return@launch
            loadedToolNames.clear()
            turnToolTranscript.clear()
            executedMutationFingerprints.clear()
            _taskProgress.value = null
            _confirmAction.value = null
            _uiState.value = ChatUiState.Sending
            _streaming.value = null
            _agentActivity.value = "正在准备上下文…"
            lastUserText = raw
            if (!retry) {
                chatRepository.append(scopeType, scopeId, ChatRoles.USER, raw, now())
            } else {
                // 0.4.18：重试前移除上次失败留下的本地回退气泡，避免同一问题堆两条错误提示
                val recent = runCatching {
                    chatRepository.observeMessages(scopeType, scopeId, 4).first()
                }.getOrNull().orEmpty()
                val last = recent.lastOrNull()
                if (last != null && last.role == ChatRoles.ASSISTANT &&
                    (last.content == FALLBACK_FAIL || last.content == FALLBACK_EMPTY)
                ) {
                    chatRepository.deleteFrom(scopeType, scopeId, last.id)
                }
            }
            try {
                val (mentions, _) = MentionParser.parse(raw)
                val refs = ChatReferences.parse(raw)
                // 分层可见域：@ 的待办必须落在当前 scope 的范围内（待办 AI 不能引用其他待办）
                val accessibleIds = contextAssembler.accessibleTodoIds(scopeType, scopeId, subjectName)
                val validIds = mentions
                    .filter { it.first in accessibleIds && todoRepository.get(it.first) != null }
                    .map { it.first }
                    .distinct()
                val denied = mentions.filter { it.first !in validIds }
                if (denied.isNotEmpty()) {
                    _notice.value = "当前对话无法引用这些待办（不存在或超出可见范围）：" +
                        denied.joinToString("、") { it.second } + "（已忽略）"
                }
                val baseFacts = when (scopeType) {
                    ChatScope.TODO -> contextAssembler.todoScopeFacts(scopeId)
                    ChatScope.GOAL -> contextAssembler.goalScopeFacts(scopeId, now())
                    ChatScope.SUBJECT -> contextAssembler.subjectScopeFacts(subjectName, now())
                    ChatScope.HEALTH -> contextAssembler.healthFacts(now())
                    ChatScope.BUDGET -> contextAssembler.budgetScopeFacts(now())
                    else -> contextAssembler.butlerFacts(now())
                }
                // @ 文件 / 学科 / 待办：不是自由文本，按当前层级从知识库取事实后追加到本轮上下文
                val referenceBlocks = mutableListOf<String>()
                if (scopeType != ChatScope.TODO && validIds.isNotEmpty()) {
                    referenceBlocks += "【用户 @ 提及的待办】\n" + contextAssembler.mentionFacts(validIds, now())
                }
                if (refs.budgetAi && scopeType == ChatScope.USER) {
                    referenceBlocks += contextAssembler.budgetScopeFacts(now())
                }
                if (refs.files.isNotEmpty()) {
                    val fileFacts = contextAssembler.fileReferenceFacts(
                        refs.files.map { it.id }, scopeType, scopeId, subjectName
                    )
                    if (fileFacts.isNotBlank()) referenceBlocks += fileFacts
                    else _notice.value = "引用的文件不存在或超出当前对话可见范围，已忽略"
                }
                if (refs.subjects.isNotEmpty()) {
                    refs.subjects.take(2).forEach { s ->
                        val subjectFacts = contextAssembler.subjectReferenceFacts(
                            s, scopeType, scopeId, subjectName, now()
                        )
                        if (subjectFacts.isNotBlank()) referenceBlocks += subjectFacts
                    }
                }
                if (scopeType == ChatScope.GOAL && _linkedGoalIds.value.isNotEmpty()) {
                    val linked = contextAssembler.linkedGoalFacts(_linkedGoalIds.value, now())
                    if (linked.isNotBlank()) referenceBlocks += linked
                }
                // 0.4.9：预算 AI（含 @预算AI 引入）需要看到本月每一笔账单，不能被全局 9000 字的事实预算截断尾部的明细。
                val budgetContext = scopeType == ChatScope.BUDGET ||
                    (scopeType == ChatScope.USER && refs.budgetAi)
                val facts = if (budgetContext) {
                    fitFacts(
                        baseFacts, referenceBlocks,
                        factsBudget = BUDGET_FACTS_CHAR_BUDGET,
                        referenceBudget = BUDGET_REFERENCE_CHAR_BUDGET
                    )
                } else {
                    fitFacts(baseFacts, referenceBlocks)
                }
                val summary = chatRepository.getSummary(chatRepository.scopeKey(scopeType, scopeId))

                if (!aiClient.isConfigured()) {
                    // 先落状态再追加回退消息：messages 与 uiState 两个 Flow 无顺序保证，避免观察者先看到消息仍是 Sending
                    _agentActivity.value = null
                    _uiState.value = ChatUiState.Error("AI 未配置或未启用，已切换本地模式；可用「加待办:标题」直接建待办", retryable = false)
                    chatRepository.append(scopeType, scopeId, ChatRoles.ASSISTANT, FALLBACK_OFFLINE, now())
                    return@launch
                }

                lastValidMentionIds = validIds
                // 0.2.7：静态前缀（身份/权限/协议/模型策略）+ 动态数据；前缀稳定以命中 Prompt Caching
                val family = AiPromptProfiles.familyOf(aiClient.currentModelName())
                val system = AiPromptProfiles.compose(roleName(), family, facts, summary?.stateJson)
                lastSystemPrompt = system
                converse(system, round = 0, toolContext = null)
            } catch (e: CancellationException) {
                _streaming.value = null
                _agentActivity.value = null
                _uiState.value = ChatUiState.Idle
                throw e
            } catch (e: Exception) {
                _streaming.value = null
                _agentActivity.value = null
                _uiState.value = ChatUiState.Error("发送失败：${e.message ?: "未知错误"}", retryable = true)
            }
        }
    }

    // ———————— 2026-12-27 0.2.6 单轮多工具：AI → 工具 → 结果回灌 → 再 AI（同一轮内最多 MAX_ROUNDS 批） ————————

    /**
     * 0.2.13 上下文预算：固定历史截断之外再按字符预算裁剪，优先保留最新消息。
     * 目的：80+ 待办的大目标/多轮长对话里，prompt 别把 context 顶满，否则服务端会把 max_tokens 压到只剩几百，
     * 推理 token 吃掉预算后正文就在冒号/半句话处被 finish_reason=length 截断。
     */
    private suspend fun buildReq(system: String, toolContext: String?): List<ChatMessage> {
        val summary = chatRepository.getSummary(chatRepository.scopeKey(scopeType, scopeId))
        val uncompressed = chatRepository.observeMessages(scopeType, scopeId, 200).first()
            // 0.2.17：纯工具调用轮次会留空正文占位 assistant 消息，不回灌给模型（上下文与工具轨迹分离）
            .filter { !it.compressed && it.role != ChatRoles.TOOL &&
                !(it.role == ChatRoles.ASSISTANT && it.content.isBlank()) }
        val history = if (summary != null) uncompressed.takeLast(ChatCompressor.KEEP_RECENT)
        else uncompressed.takeLast(HISTORY_MAX_MESSAGES)
        val fitted = fitHistory(history)
        val omitted = history.size - fitted.size
        return buildList {
            add(ChatMessage(ChatRole.SYSTEM, ChatContent.Text(system)))
            // 0.2.14：明确告诉 Agent 有多少条被预算略去，以及如何按需检索原文（扮演 Agent，不靠猜）
            if (omitted > 0) {
                add(ChatMessage(ChatRole.USER, ChatContent.Text(
                    "【系统提示】有 $omitted 条更早消息因上下文预算未载入；需要时调用 search_history 检索当前对话原文，不要猜测。"
                )))
            }
            fitted.forEach { h ->
                if (h.role == ChatRoles.USER) add(ChatMessage(ChatRole.USER, ChatContent.Text(h.content)))
                else if (h.role == ChatRoles.ASSISTANT) {
                    // 0.4.14：旧消息可能残留未解析的 [TOOL] JSON；回灌前去掉工具协议，只保留正文。
                    val visible = ChatTools.visibleText(h.content)
                    if (visible.isNotBlank()) add(ChatMessage(ChatRole.ASSISTANT, ChatContent.Text(visible)))
                }
            }
            // 工具结果只作为本轮临时上下文，不落库、不显示（过长时保留头部并提示）
            toolContext?.let { add(ChatMessage(ChatRole.USER, ChatContent.Text(clipToolContext(it)))) }
        }
    }

    private fun fitHistory(history: List<ChatMessageEntity>): List<ChatMessageEntity> {
        val out = ArrayDeque<ChatMessageEntity>()
        var used = 0
        // 预留省略提示自身的字符，确保「被载入历史 + 系统提示」总量仍不超过 5000
        val fitBudget = (HISTORY_CHAR_BUDGET - OMITTED_HINT_RESERVE).coerceAtLeast(HISTORY_MESSAGE_CHAR_LIMIT)
        for (h in history.asReversed()) {
            if (out.size >= HISTORY_MAX_MESSAGES) break
            val text = clipHistoryContent(h.content)
            if (out.isNotEmpty() && used + text.length > fitBudget) break
            out.addFirst(h.copy(content = text))
            used += text.length
        }
        return out.toList()
    }

    private fun clipHistoryContent(content: String): String =
        if (content.length <= HISTORY_MESSAGE_CHAR_LIMIT) content
        else content.take(HISTORY_MESSAGE_CHAR_LIMIT - 34) + "\n…（历史消息过长已省略；可用 search_history 查原文）"

    private fun clipToolContext(text: String): String =
        if (text.length <= TOOL_CONTEXT_CHAR_LIMIT) text
        else "…（较早工具结果已省略，可重新查询）\n" + text.takeLast(TOOL_CONTEXT_CHAR_LIMIT - 20)

    /** facts + @ 引用合并后的字符预算：优先保留用户显式 @ 引用；超长时保留前部并注明可再用工具查 */
    private fun fitFacts(
        baseFacts: String,
        referenceBlocks: List<String>,
        factsBudget: Int = FACTS_CHAR_BUDGET,
        referenceBudget: Int = REFERENCE_CHAR_BUDGET
    ): String {
        val refs = referenceBlocks.joinToString("\n\n").let { ref ->
            if (ref.length <= referenceBudget) ref
            else ref.take(referenceBudget) + "\n…（引用内容过长已省略尾部）"
        }
        val baseBudget = (factsBudget - refs.length).coerceAtLeast(MIN_BASE_FACTS_BUDGET)
        val base = if (baseFacts.length <= baseBudget) baseFacts
            else baseFacts.take(baseBudget) + "\n…（上下文数据过多已省略；可用 list_todos / search_history / search_tools 按需查询，勿猜 id）"
        return if (refs.isEmpty()) base else base + "\n\n" + refs
    }

    /** 正文明显停在连接性标点/未闭合引号 → 视为截断（仅在没有 finish_reason 时作首轮兜底） */
    private fun looksIncomplete(text: String): Boolean {
        val t = text.trimEnd()
        if (t.isEmpty()) return false
        if (t.last() in "：:，,、；;") return true
        if (t.count { it == '“' } > t.count { it == '”' }) return true
        if (t.count { it == '（' } > t.count { it == '）' }) return true
        if (t.count { it == '(' } > t.count { it == ')' }) return true
        return false
    }

    /** 0.2.16：正文像「我先去查清单」的承诺句，但整条回复没有任何可执行 [TOOL] 调用 */
    /** 0.4.73：模型只说不做时的确定性兜底——用户要讲题就直接开讲题页，不再让回合空转 */
    private val LECTURE_PROMISE_REPLY = Regex(
        """(?:我|先|马上|这就|直接)[^。！？\n]{0,10}?(?:打开|进入|切到|切换到|调出|启动|调用|开讲|来|去)""" +
            """[^。！？\n]{0,10}?(?:讲题|讲题页|讲题视图|讲解|解题|teach_problem)""" +
            """|(?:打开|进入|切换到|切到)[^。！？\n]{0,6}?(?:讲题页|讲题视图)"""
    )

    private var lastAutoLectureText: String = ""

    private fun lectureFallbackQuestion(visible: String): String? {
        val userText = lastUserText?.trim().orEmpty()
        val v = visible.trim()
        if (userText.length < 2 || v.isEmpty() || v.length > 120) return null
        // 回复要么在承诺「去打开讲题页/去讲解」，要么是「我先读文档确认原题」这类承诺句
        val promised = LECTURE_PROMISE_REPLY.containsMatchIn(v) || ToolPreambleDetector.looksLike(v, "")
        if (!promised) return null
        val wantsProblem = ChatIntentRouter.naturalLecture(userText) != null || userText.contains("题")
        if (!wantsProblem) return null
        if (userText == lastAutoLectureText) return null
        // 去掉 @文件[标题](id) 提及标记，只把「第10题…」这类真正的问题描述带进讲题页
        val question = userText.replace(Regex("""@\S*?\[[^\]]*\]\(\d+\)"""), " ").trim()
        return question.ifEmpty { userText }
    }

    private fun looksLikeToolPreamble(visible: String, reasoning: String): Boolean =
        ToolPreambleDetector.looksLike(visible, reasoning)

    /** 0.2.15：合并续写文本；模型重复上一条/重头再写时去重，避免把同一句叠两遍（真机曾出现「先拉取…：」×2）。 */
    private fun mergeContinuationText(existing: String, next: String): String {
        if (existing.isEmpty()) return next
        if (next.isEmpty()) return existing
        val e = existing.trimEnd()
        val n = next.trimStart()
        if (n.isEmpty()) return e
        if (n == e || n.startsWith(e)) return n
        if (e.endsWith(n)) return e
        val maxOverlap = minOf(e.length, n.length)
        for (k in maxOverlap downTo 4) {
            if (e.endsWith(n.substring(0, k))) return e + n.substring(k)
        }
        return e + next
    }

    /** 0.2.15 自动续写注入的用户消息：禁止复述；若模型准备调用工具，要求直接输出完整 [TOOL] 行 */
    private fun continuationPrompt(
        partial: String, droppedCalls: Boolean, attempt: Int = 0, missingTool: Boolean = false
    ): String = buildString {
        if (missingTool) {
            append("【自动续写】你上一条回复说要去查询/核对，但没有输出任何 [TOOL] 工具调用行，系统因此没有执行任何工具。")
        } else {
            append("【自动续写】上一条回复中途停止（输出到一半，或工具调用未完整输出）。")
        }
        if (droppedCalls) append("其中包含被截断或无法解析的工具调用，系统已丢弃；如需调用工具，请重新完整输出 [TOOL] 行。")
        append("\n继续规则：")
        append("\n1) 不要重复上一条已经写过的任何句子、标题或开头；只输出新的续写内容。")
        append("\n2) 若上一条正说准备调用工具（例如先查看待办清单、先读文档确认原题、打开讲题页讲解），这一条请直接输出完整的 [TOOL]{\"name\":…,\"args\":{…}} 行（可多行，每批最多 8 条）；讲题用 teach_problem（args 带 problem 原文）；不要再用「先…：」之类的过渡句。")
        append("\n3) 若无需工具，就从上一条最后一个字后面继续写完正文，直到自然收尾。")
        if (missingTool) append("\n4) 你上一条只是过渡语：这一条不要再复述它；请直接发出你刚才打算调用的 [TOOL] 行，例如 [TOOL]{\"name\":\"list_todos\",\"args\":{\"status\":\"all\"}}。确实不需要工具就直接给最终答复。")
        if (attempt > 0) append("\n这是第 ${attempt + 1} 次续写，上一条仍未完成：请直接给下一步内容，切勿重复之前文本。")
        if (partial.isNotBlank()) {
            append("\n上一条已输出到这里：\n<<<\n").append(partial).append("\n>>>")
        }
    }

    private suspend fun converse(
        system: String,
        round: Int,
        toolContext: String?,
        continuation: Int = 0,
        carry: ChatContinuationCarry? = null
    ) {
        val contentBuf = StringBuilder()
        val reasoningBuf = StringBuilder()
        fun publishDraft() {
            val stripped = ChatTools.parse(contentBuf.toString()).first
            _streaming.value = StreamingDraft(
                content = carry?.partial.orEmpty() + parseMarkers(stripped).first,
                reasoning = carry?.reasoning.orEmpty() + reasoningBuf.toString()
            )
        }
        // 流式：思维链 / 正文随时更新草稿；不把 reasoning_content 回灌到下一轮上下文
        // 推理模型的 reasoning 也计入 max_tokens：留足预算，避免思考把正文挤没
        val reqMessages = buildReq(system, toolContext)
        _agentActivity.value = "正在思考…"
        val streamResult = aiClient.completeStream(ChatRequest(messages = reqMessages, maxTokens = CHAT_MAX_TOKENS)) { ev ->
            when (ev) {
                is AiStreamEvent.Reasoning -> { reasoningBuf.append(ev.delta); publishDraft() }
                is AiStreamEvent.Content -> { contentBuf.append(ev.delta); publishDraft() }
                is AiStreamEvent.Done -> Unit
            }
        }
        when (streamResult) {
            is AiResult.Success -> {
                val data = streamResult.data
                val fullContent = contentBuf.toString().ifEmpty { data.content }
                val fullReasoning = reasoningBuf.toString().ifEmpty { data.reasoning }
                val (visibleRaw, toolCallsRaw) = ChatTools.parse(fullContent)
                val truncatedByLength = data.finishReason.equals("length", ignoreCase = true)
                val prior = carry ?: ChatContinuationCarry()
                val combinedRaw = mergeContinuationText(prior.partial, visibleRaw)
                val parsed = parseMarkers(combinedRaw)
                val mergedReasoning = prior.reasoning + fullReasoning
                val mergedCompletion = prior.completionTokens + data.completionTokens
                val mergedReasoningTokens = prior.reasoningTokens + data.reasoningTokens
                val nextCarry = ChatContinuationCarry(
                    partial = parseMarkers(combinedRaw).first.trimEnd(),
                    reasoning = mergedReasoning,
                    completionTokens = mergedCompletion,
                    reasoningTokens = mergedReasoningTokens
                )
                // finish_reason=length：内容被输出上限截断。丢掉本轮可能截半的 [TOOL] 行，先自动续写并把两段合成一条消息。
                // 某些网关不给 finish_reason（空/stop）但正文明显停在冒号/逗号：首轮也兜底续写一次。
                val incompleteTool = toolCallsRaw.isEmpty() && ChatTools.hasIncompleteToolCall(fullContent)
                // 0.2.15：没有 finish_reason=length、但正文又停在冒号且模型没给出可执行工具调用时，继续兜底（不限首轮）
                val heuristicCut = !truncatedByLength && toolCallsRaw.isEmpty() &&
                    parsed.second == null && parsed.third == null &&
                    (looksIncomplete(parsed.first) || incompleteTool)
                // 0.2.16：模型常只写「我先去拉取待办清单核对细节。」当过渡语，却没发 [TOOL] 行就停住。
                // 这类完整句不以冒号结尾，finish_reason 也是 stop；靠正文承诺 + 思维链意图识别后自动追问一次，
                // 让它把准备调用的工具真正发出来（最多占用同一续写预算，不会死循环）。
                val promisedTool = toolCallsRaw.isEmpty() && !truncatedByLength && !heuristicCut &&
                    parsed.second == null && parsed.third == null && round < ChatTools.MAX_ROUNDS &&
                    looksLikeToolPreamble(parsed.first, fullReasoning)
                if ((truncatedByLength || heuristicCut || promisedTool) && continuation < MAX_AUTO_CONTINUES) {
                    _streaming.value = null
                    converse(
                        system, round,
                        toolContext = continuationPrompt(
                            nextCarry.partial,
                            droppedCalls = (truncatedByLength && toolCallsRaw.isNotEmpty()) || incompleteTool,
                            attempt = continuation,
                            missingTool = promisedTool
                        ),
                        continuation = continuation + 1,
                        carry = nextCarry
                    )
                    return
                }
                val exhausted = truncatedByLength || heuristicCut || promisedTool
                val finalVisible = parsed.first
                val emptyReply = finalVisible.isBlank() && parsed.second == null && parsed.third == null && toolCallsRaw.isEmpty()
                // 0.2.17：这一轮的 assistant 消息 id（工具轨迹 toolTrace 会回写到这里，跟随气泡一起展示）
                var appendedAssistantId: Long? = null
                if (finalVisible.isNotBlank()) {
                    appendedAssistantId = chatRepository.append(
                        scopeType, scopeId, ChatRoles.ASSISTANT,
                        finalVisible, now(),
                        reasoning = mergedReasoning.trim(),
                        completionTokens = mergedCompletion,
                        reasoningTokens = mergedReasoningTokens
                    )
                } else if (toolCallsRaw.isNotEmpty()) {
                    // 只有工具调用、没有正文的轮次也留一条空正文消息：toolTrace 让它在同一气泡里显示「调用了哪些工具」
                    appendedAssistantId = chatRepository.append(
                        scopeType, scopeId, ChatRoles.ASSISTANT, "", now(),
                        reasoning = mergedReasoning.trim(),
                        completionTokens = mergedCompletion,
                        reasoningTokens = mergedReasoningTokens
                    )
                } else if (!exhausted) {
                    chatRepository.append(
                        scopeType, scopeId, ChatRoles.ASSISTANT, FALLBACK_EMPTY, now(),
                        reasoning = mergedReasoning.trim(),
                        completionTokens = mergedCompletion,
                        reasoningTokens = mergedReasoningTokens
                    )
                }
                _streaming.value = null
                _agentActivity.value = null
                // 0.4.73：整轮都没发出工具调用（含多次催促后仍只说不做）时，用户要讲题的就直接开讲题页兜底，
                // 修复「AI 回复说去讲题/读文档，但讲题页再也拉不起来」。
                if (toolCallsRaw.isEmpty()) {
                    val fallback = lectureFallbackQuestion(finalVisible)
                    if (fallback != null) {
                        lastAutoLectureText = fallback
                        chatRepository.append(
                            scopeType, scopeId, ChatRoles.ASSISTANT,
                            "已直接打开 AI 讲题页（本轮 AI 未发出工具调用，系统按你的意图自动进入）。", now()
                        )
                        _lectureRequest.value = ChatLectureRequest(++lectureRequestSeq, fallback, subjectName)
                        _uiState.value = ChatUiState.Idle
                        return
                    }
                }
                if (exhausted) {
                    _uiState.value = ChatUiState.Error(
                        when {
                            truncatedByLength && finalVisible.isBlank() -> "AI 回复达到输出上限且未产生正文；可点重试"
                            truncatedByLength -> "AI 回复达到输出上限，已自动续写 $MAX_AUTO_CONTINUES 次仍未结束；可发送「继续」接着写"
                            promisedTool -> "AI 说要去查询，但没有发出工具调用；已自动催促 $MAX_AUTO_CONTINUES 次。可发送「继续」让我接着做"
                            finalVisible.isBlank() -> "AI 回复中途停止且未产生正文；可点重试"
                            else -> "AI 回复中途停止，已自动续写 $MAX_AUTO_CONTINUES 次仍未结束；可发送「继续」接着写"
                        },
                        retryable = finalVisible.isBlank()
                    )
                    return
                }
                if (emptyReply) {
                    _uiState.value = ChatUiState.Error("AI 只输出了思考过程，没有生成正文（可能达到 token 上限）；可点重试", retryable = true)
                    return
                }
                parsed.second?.let { _suggestion.value = it }
                parsed.third?.let { p ->
                    val target = progressTargetTodoId(lastValidMentionIds)
                    if (target != null) _progress.value = target to p
                }
                if (toolCallsRaw.isEmpty()) {
                    // 0.4.73：同一条兜底——只说不做的短回复（「我打开讲题页」等）直接进讲题页
                    val fallback = lectureFallbackQuestion(finalVisible)
                    if (fallback != null) {
                        lastAutoLectureText = fallback
                        chatRepository.append(
                            scopeType, scopeId, ChatRoles.ASSISTANT,
                            "已直接打开 AI 讲题页（本轮 AI 未发出工具调用，系统按你的意图自动进入）。", now()
                        )
                        _lectureRequest.value = ChatLectureRequest(++lectureRequestSeq, fallback, subjectName)
                    }
                    finishRound()
                    return
                }
                handleToolCalls(toolCallsRaw, system, round, appendedAssistantId)
            }
            is AiResult.Failure -> {
                _streaming.value = null
                _agentActivity.value = null
                chatRepository.append(scopeType, scopeId, ChatRoles.ASSISTANT, FALLBACK_FAIL, now())
                _uiState.value = ChatUiState.Error("AI 请求失败，已本地回退；可点重试", retryable = true)
            }
        }
    }

    /**
     * 0.2.12 动态路由：核心工具立即执行/进确认卡；长尾工具需先 search_tools 加载；
     * ask_user_question / report_progress / confirm_action 走界面卡片并暂停等待用户。
     */
    private suspend fun handleToolCalls(
        incomingCalls: List<ChatToolCall>,
        system: String,
        round: Int,
        sourceMessageId: Long? = null
    ) {
        // 0.4.14：同一条回复里完全相同的写入调用只保留第一次，避免模型复读导致重复增删。
        val calls = ChatTools.dedupeMutations(incomingCalls)
        val duplicateCount = incomingCalls.size - calls.size
        if (duplicateCount > 0) _notice.value = "已忽略本批重复的写入调用 $duplicateCount 条"
        // 0.2.14：收尾轮（round == MAX_ROUNDS）仍想调用工具 → 已超出预算，忽略调用并给用户明确提示
        if (round >= ChatTools.MAX_ROUNDS) {
            _notice.value = "本轮工具调用已达上限（${ChatTools.MAX_ROUNDS} 批）；可发送「继续」让我接着处理。"
            finishRound()
            return
        }
        // 未定义工具一律不执行
        val unknown = calls.filterNot { ChatTools.isKnownTool(it.name) }
        val known = calls.filter { ChatTools.isKnownTool(it.name) }
        unknown.forEach { call ->
            _notice.value = "AI 想调用暂不支持的工具「${call.name}」，已忽略。"
        }
        // 长尾工具未加载 → 不执行，回灌提示让模型先 search_tools
        val blockedForLoading = mutableListOf<ChatToolResult>()
        val allowed = mutableListOf<ChatToolCall>()
        known.forEach { call ->
            if (ChatTools.isLongTailTool(call.name) && call.name !in loadedToolNames) {
                blockedForLoading += ChatToolResult(
                    call, false,
                    "该工具是长尾工具，尚未加载。请先调用 search_tools 查询「${ChatTools.describe(call)}」的完整定义，再在下一批调用。"
                )
            } else {
                allowed += call
            }
        }
        // 0.4.14：本轮已经成功执行过的相同写入，模型再次提议时不再弹确认、不再重复落库。
        // 例如「删 #93 → 再查 #93」的 Agent 回合里，上轮删除成功会把结果回灌给模型；模型若复读删除应被幂等跳过。
        val executedAgain = allowed.filter { call ->
            call.name in ChatTools.MUTATING && ChatTools.mutationFingerprint(call) in executedMutationFingerprints
        }
        val effectiveAllowed = allowed.filterNot { it in executedAgain }
        if (executedAgain.isNotEmpty()) _notice.value = "已跳过本轮重复的写入调用 ${executedAgain.size} 条"
        // 界面型工具：提问 / 进度 / 通用确认
        val askCall = effectiveAllowed.firstOrNull { it.name == ChatTools.ASK_USER }
        val progressCall = effectiveAllowed.firstOrNull { it.name == ChatTools.REPORT_PROGRESS }
        val confirmCall = effectiveAllowed.firstOrNull { it.name == ChatTools.CONFIRM_ACTION }
        val uiNames = setOf(ChatTools.ASK_USER, ChatTools.REPORT_PROGRESS, ChatTools.CONFIRM_ACTION)
        // 0.3.0：AI 讲题工具——不落库执行，直接打开讲题页；本批其他工具不再继续执行
        val lectureCall = effectiveAllowed.firstOrNull { it.name == ChatTools.TEACH_PROBLEM }
        if (lectureCall != null) {
            val question = lectureCall.str("question").trim()
            val subject = lectureCall.str("subject").trim().ifBlank { subjectName }
            val result = ChatToolResult(
                lectureCall, true,
                if (question.isBlank()) "已打开 AI 讲题页，等待拍照或输入题目。"
                else "已打开 AI 讲题页：${question.take(48)}"
            )
            sourceMessageId?.let { id ->
                chatRepository.updateToolTrace(
                    id,
                    ChatToolTraces.encode(ChatToolTraces.fromResults(listOf(result)))
                )
            }
            _lectureRequest.value = ChatLectureRequest(++lectureRequestSeq, question, subject)
            // 同一对话留痕：教题过程属于当前聊天，而不是一个新的孤立会话
            runCatching {
                chatRepository.append(
                    scopeType, scopeId, ChatRoles.ASSISTANT,
                    "已切到 AI 讲题视图，沿用本对话的历史与资料；讲完后我会把要点带回这里。", now()
                )
            }
            _agentActivity.value = null
            _uiState.value = ChatUiState.Idle
            return
        }
        // 0.4.6：学习播客工具——不落库，直接打开播客视图（带入同一对话上下文与当前 space 的资料）
        val podcastCall = effectiveAllowed.firstOrNull { it.name == ChatTools.GENERATE_PODCAST }
        if (podcastCall != null) {
            val topic = listOf("topic", "subject", "theme", "title")
                .firstNotNullOfOrNull { k -> podcastCall.str(k).trim().takeIf { it.isNotEmpty() } }
                .orEmpty()
            val result = ChatToolResult(podcastCall, true, "已打开学习播客视图（双人对谈，当前对话与空间资料）")
            sourceMessageId?.let { id ->
                chatRepository.updateToolTrace(id, ChatToolTraces.encode(ChatToolTraces.fromResults(listOf(result))))
            }
            _podcastRequest.value = ChatPodcastRequest(++podcastRequestSeq, topic)
            runCatching {
                chatRepository.append(
                    scopeType, scopeId, ChatRoles.ASSISTANT,
                    "已切到学习播客视图，沿用本对话与当前空间资料；生成完会写回这里。", now()
                )
            }
            _agentActivity.value = null
            _uiState.value = ChatUiState.Idle
            return
        }
        val actionable = effectiveAllowed.filterNot { it.name in uiNames }
        val readOnly = actionable.filter { ChatTools.isReadOnly(it.name) }
        val mutating = actionable.filterNot { ChatTools.isReadOnly(it.name) }
        // 0.2.17：把正在调用的具体工具名暴露给对话气泡的实时状态行
        val readNames = readOnly.joinToString("、") { it.name }
        if (readOnly.isNotEmpty()) _agentActivity.value = "正在调用 ${readNames} 工具…"
        val results = readOnly.map { call ->
            // 0.2.14 search_history 需要 ChatRepository + 当前 scope 隔离，由 VM 直接处理
            val r = if (call.name == ChatTools.SEARCH_HISTORY) searchChatHistory(call)
            else toolExecutor.execute(call, scopeType, scopeId, subjectName)
            if (call.name == ChatTools.SEARCH_TOOLS && r.ok) {
                ChatTools.searchToolDefinitions(call.str("query")).forEach { (name, _) ->
                    loadedToolNames += name
                }
            }
            r
        } + blockedForLoading + executedAgain.map { call ->
            ChatToolResult(call, true, "同一轮内已成功执行过相同的操作，系统已跳过重复调用；请勿再次调用，直接汇总当前状态。")
        }
        // 跨工具轮次保留所有观察结果：这一轮的发现不能在下一次调用时丢掉
        val resultText = appendTurnToolContext(results)
        // 0.2.17：把本轮已执行的只读/预取工具结果写回这条 assistant 消息，折叠/展开都在同一个气泡里
        if (sourceMessageId != null && results.isNotEmpty()) {
            chatRepository.updateToolTrace(sourceMessageId, ChatToolTraces.encode(ChatToolTraces.fromResults(results)))
        }
        if (mutating.isNotEmpty()) {
            _toolPlan.value = ChatToolPlan(mutating, results, sourceMessageId)
        }
        if (progressCall != null) {
            ChatTools.parseTaskProgress(progressCall)?.let { _taskProgress.value = it }
        }
        if (confirmCall != null) {
            ChatTools.parseConfirmRequest(confirmCall)?.let { req ->
                _confirmAction.value = ChatConfirmActionState(confirmCall, req)
            }
        }
        if (askCall != null) {
            val questions = ChatTools.parseQuestions(askCall)
            if (questions.isNotEmpty()) {
                _ask.value = ChatAskState(questions)
            } else {
                // 解析不出结构 → 退回纯文本提问
                val text = ChatTools.questionsToText(askCall)
                if (text.isNotBlank()) chatRepository.append(scopeType, scopeId, ChatRoles.ASSISTANT, text, now())
            }
        }
        if (_toolPlan.value != null || _ask.value != null || _confirmAction.value != null) {
            _agentActivity.value = null
            _uiState.value = ChatUiState.Idle
            return
        }
        if (results.isEmpty()) {
            finishRound()
            return
        }
        if (round + 1 >= ChatTools.MAX_ROUNDS) {
            // 0.2.14 Agent UX：不再静默结束。给模型最后一次「只总结、不再调工具」的机会，避免用户看不到结果。
            _agentActivity.value = "工具结果已就绪，正在整理最终总结…"
            converse(
                system, round + 1,
                resultText + "\n\n【工具轮次已达上限】本轮工具调用批数已用满（${ChatTools.MAX_ROUNDS} 批）。" +
                    "请不要再调用任何工具，直接基于以上结果用正文向用户总结：已完成什么、还有什么没做完、下一步建议。"
            )
            return
        }
        // 查询结果 / search_tools 定义回灌 → AI 在同一轮里继续
        val doneNames = results.map { it.call.name }.distinct().joinToString("、")
        _agentActivity.value = if (doneNames.isBlank()) "已取得 ${results.size} 个工具结果，继续思考…"
            else "已调用 ${doneNames} 工具，继续思考…"
        converse(system, round + 1, resultText)
    }

    /** 把本轮工具结果追加进跨轮 transcript，返回累计文本（最新结果总在尾部，clip 时保尾） */
    private fun appendTurnToolContext(results: List<ChatToolResult>): String {
        if (results.isNotEmpty()) {
            if (turnToolTranscript.isNotEmpty()) turnToolTranscript.append("\n\n")
            turnToolTranscript.append(ChatTools.resultsText(results))
        }
        return turnToolTranscript.toString()
    }

    /** 恢复同回合后续推理时，带上前置工具结果（没有则 null） */
    private fun turnToolContextOrNull(): String? = turnToolTranscript.toString().ifBlank { null }

    /**
     * 0.2.14 Agent 上下文回溯：只检索当前 scope 的历史原文。
     * fitHistory 为保护输出预算会略去较早消息；AI 可凭关键词按需取回细节，而不是硬猜。
     */
    private suspend fun searchChatHistory(call: ChatToolCall): ChatToolResult {
        val q = call.str("query").trim()
        if (q.isEmpty()) return ChatToolResult(call, false, "缺少检索词 query")
        val limit = (call.int("limit") ?: 3).coerceIn(1, 5)
        val all = chatRepository.observeMessages(scopeType, scopeId, 2000).first()
            .filter { it.role == ChatRoles.USER || it.role == ChatRoles.ASSISTANT }
            .map { m -> m.copy(content = if (m.role == ChatRoles.ASSISTANT) ChatTools.visibleText(m.content) else m.content) }
            .filter { it.content.isNotBlank() }
        val hits = all.filter { it.content.contains(q, ignoreCase = true) }
        if (hits.isEmpty()) {
            return ChatToolResult(call, true, "当前对话里没有找到包含「$q」的消息（仅当前 scope）；可换关键词再查。")
        }
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
        val body = hits.takeLast(limit).reversed().joinToString("\n") { m ->
            val role = if (m.role == ChatRoles.USER) "用户" else "助手"
            "- [${fmt.format(Date(m.createdAt))} $role] " + m.content.replace(Regex("\\s+"), " ").take(300)
        }
        return ChatToolResult(
            call, true,
            "历史检索命中 ${hits.size} 条（仅当前对话；显示最近 ${minOf(limit, hits.size)} 条）：\n$body"
        )
    }

    private suspend fun finishRound() {
        _agentActivity.value = null
        _uiState.value = ChatUiState.Idle
        val fallbackProgress = if (scopeType == ChatScope.TODO) todoRepository.get(scopeId)?.progressPercent ?: 0 else 0
        val compressed = ChatCompressor.compressIfNeeded(chatRepository, scopeType, scopeId, aiClient, fallbackProgress, now())
        if (compressed && stateUpdater != null) {
            val st = chatRepository.getSummary(chatRepository.scopeKey(scopeType, scopeId))
                ?.let { ChatCompressState.parseOrNull(it.stateJson) }
            if (st != null) stateUpdater.onEvent(
                StateEvent.ChatCompressed(st.weakPoints, st.progress, now())
            )
        }
    }

    /** 确认卡「全部执行」：依次落库 → 结果折叠进工具调用（不另起回执长文）→ 结果回灌让 AI 收尾 */
    fun confirmToolPlan() {
        val plan = _toolPlan.value ?: return
        if (_uiState.value is ChatUiState.Sending) return
        if (_ask.value != null) return
        _toolPlan.value = null
        activeRun = viewModelScope.launch {
            _uiState.value = ChatUiState.Sending
            val pendingNames = plan.calls.joinToString("、") { it.name }
            _agentActivity.value = "正在调用 ${pendingNames} 工具…"
        val results = plan.prefetched + plan.calls.map { call ->
            val fp = ChatTools.mutationFingerprint(call)
            if (fp.isNotEmpty() && fp in executedMutationFingerprints) {
                ChatToolResult(call, true, "同一轮内该操作已成功执行过，已跳过重复执行。")
            } else {
                val r = toolExecutor.execute(call, scopeType, scopeId, subjectName)
                if (r.ok && fp.isNotEmpty()) executedMutationFingerprints += fp
                r
            }
        }
            // 0.2.19：把实际执行结果（摘要/输入/输出）写回触发这批工具的 assistant 消息，
            // 折叠在工具调用里。回执仍落库供模型上下文使用，但由 buildChatTimeline 折叠，不再显示成长文。
            val trace = ChatToolTraces.encode(ChatToolTraces.fromResults(results))
            val sourceId = plan.sourceMessageId ?: chatRepository.append(
                scopeType, scopeId, ChatRoles.ASSISTANT, "", now()
            )
            chatRepository.updateToolTrace(sourceId, trace)
            // 回执仍落库（零 token）：给模型下一轮回顾真实结果用；展示层 buildChatTimeline 会把它折叠进
            // 上面的工具调用轨迹，用户只看到可展开的「工具行」，不再看到「已执行 N/N 项」长文气泡。
            val ok = results.count { it.ok }
            chatRepository.append(
                scopeType, scopeId, ChatRoles.ASSISTANT,
                "已执行 $ok/${results.size} 项：\n" + results.joinToString("\n") {
                    "- " + (if (it.ok) "成功" else "失败") + "：" + it.message
                },
                now()
            )
            val resultText = appendTurnToolContext(results)
            try {
                if (aiClient.isConfigured()) {
                    converse(lastSystemPrompt, round = 1, toolContext = resultText)
                } else {
                    finishRound()
                }
            } catch (e: CancellationException) {
                _streaming.value = null
                _agentActivity.value = null
                _uiState.value = ChatUiState.Idle
                throw e
            } catch (e: Exception) {
                _streaming.value = null
                _agentActivity.value = null
                _uiState.value = ChatUiState.Error("执行后收尾失败：${e.message ?: "未知错误"}", retryable = false)
            }
        }
    }

    fun dismissToolPlan() { _toolPlan.value = null }

    /**
     * 0.2.10 回答 AI 的提问：把选择写进对话（用户消息），AI 在同一轮里继续；
     * 若同时存在待执行的工具确认卡，先等用户确认再继续，避免两件事交叉。
     */
    fun answerAsk(answers: List<String>) {
        val state = _ask.value ?: return
        if (_uiState.value is ChatUiState.Sending) return
        _ask.value = null
        val waitPlan = _toolPlan.value != null || _confirmAction.value != null
        // 先切 Sending，观察者/测试才能可靠等待回答后的续跑
        _uiState.value = ChatUiState.Sending
        _agentActivity.value = "收到你的回答，正在继续…"
        activeRun = viewModelScope.launch {
            chatRepository.append(
                scopeType, scopeId, ChatRoles.USER,
                ChatTools.answerText(state.questions, answers), now()
            )
            if (waitPlan) { finishRound(); return@launch }
            try {
                if (aiClient.isConfigured()) converse(lastSystemPrompt, round = 1, toolContext = turnToolContextOrNull())
                else finishRound()
            } catch (e: CancellationException) {
                _streaming.value = null
                _agentActivity.value = null
                _uiState.value = ChatUiState.Idle
                throw e
            } catch (e: Exception) {
                _streaming.value = null
                _agentActivity.value = null
                _uiState.value = ChatUiState.Error("回答后继续失败：${e.message ?: "未知错误"}", retryable = false)
            }
        }
    }

    fun dismissAsk() { _ask.value = null }

    /** 0.2.11 confirm_action 卡片：确认/取消后把回执回灌给 AI 继续同一轮 */
    fun answerConfirm(approved: Boolean) {
        val state = _confirmAction.value ?: return
        if (_uiState.value is ChatUiState.Sending) return
        _confirmAction.value = null
        _uiState.value = ChatUiState.Sending
        _agentActivity.value = "收到你的确认，正在继续…"
        activeRun = viewModelScope.launch {
            val result = ChatToolResult(
                state.call, approved,
                if (approved) "用户已确认，可以继续执行该操作。" else "用户已取消该操作，请不要执行。"
            )
            val resultText = appendTurnToolContext(listOf(result))
            try {
                if (aiClient.isConfigured()) converse(lastSystemPrompt, round = 1, toolContext = resultText)
                else finishRound()
            } catch (e: CancellationException) {
                _streaming.value = null
                _agentActivity.value = null
                _uiState.value = ChatUiState.Idle
                throw e
            } catch (e: Exception) {
                _streaming.value = null
                _agentActivity.value = null
                _uiState.value = ChatUiState.Error("确认后继续失败：${e.message ?: "未知错误"}", retryable = false)
            }
        }
    }

    fun dismissConfirmAction() { _confirmAction.value = null }

    /**
     * 对话回退（长按消息）：
     * - 用户消息 → 删掉它及之后的全部消息，把原文交回输入框编辑（[pendingEditText]）；
     * - AI 回复 → 删掉该回复及之后，取它前面最近的用户消息重新生成（retry=true 不重复追加用户消息）。
     */
    fun rollback(message: ChatMessageEntity) {
        if (_uiState.value is ChatUiState.Sending) return
        viewModelScope.launch {
            val list = chatRepository.observeMessages(scopeType, scopeId, 200).first()
            val idx = list.indexOfFirst { it.id == message.id }
            if (idx < 0) return@launch
            chatRepository.deleteFrom(scopeType, scopeId, message.id)
            _suggestion.value = null
            _progress.value = null
            _toolPlan.value = null
            _ask.value = null
            _confirmAction.value = null
            _taskProgress.value = null
            if (message.role == ChatRoles.USER) {
                _pendingEditText.value = message.content
            } else {
                val prevUser = list.take(idx).lastOrNull { it.role == ChatRoles.USER }
                if (prevUser != null) send(prevUser.content, retry = true)
            }
        }
    }


    // ———————— /终端命令：对话内嵌终端工具卡（role=TOOL，content 为 TerminalRunState JSON） ————————

    private val terminalBusyIds = mutableSetOf<Long>()

    private fun startTerminalFlow(rawInput: String, intent: String) {
        viewModelScope.launch {
            chatRepository.append(scopeType, scopeId, ChatRoles.USER, rawInput, now())
            lastUserText = rawInput
            val initial = TerminalRunState(task = intent, status = TerminalRunState.PLANNING)
            val id = chatRepository.append(scopeType, scopeId, ChatRoles.TOOL, initial.encode(), now())
            if (intent.isBlank()) {
                updateTerminal(id, initial.copy(
                    status = TerminalRunState.PLAN_ERROR,
                    error = "告诉 AI 想用 Termux 完成什么，例如：打开微信、提醒我喝水"
                ))
                return@launch
            }
            if (pomodoroRepository.getOngoing() != null) {
                updateTerminal(id, initial.copy(
                    status = TerminalRunState.BLOCKED,
                    error = "专注进行中，暂不执行命令。请先结束或放弃当前专注。"
                ))
                return@launch
            }
            val advisor = termuxAiAdvisor
            val pipeline = commandPipeline
            if (advisor == null || pipeline == null) {
                updateTerminal(id, initial.copy(status = TerminalRunState.PLAN_ERROR, error = "终端组件未初始化"))
                return@launch
            }
            when (val r = advisor.plan(intent)) {
                is AiResult.Success -> applyTerminalPlan(id, initial, r.data, pipeline)
                is AiResult.Failure -> updateTerminal(id, initial.copy(
                    status = TerminalRunState.PLAN_ERROR,
                    error = terminalPlanError(r)
                ))
            }
        }
    }

    private suspend fun updateTerminal(id: Long, state: TerminalRunState) {
        chatRepository.updateContent(id, state.encode())
    }

    private suspend fun applyTerminalPlan(
        id: Long, base: TerminalRunState, pc: PlannedCommand, pipeline: CommandPipeline
    ) {
        val state = base.copy(
            command = pc.command, reason = pc.reason, declaredRisk = pc.declaredRisk,
            actualRisk = pc.actualRisk, kind = pc.kind, editPath = pc.editPath,
            editContent = pc.editContent, append = pc.append
        )
        when (val decision = pipeline.decide(pc.command)) {
            is CommandPipeline.Decision.Rejected -> updateTerminal(id, state.copy(
                status = TerminalRunState.REJECTED,
                error = "该命令被安全策略拒绝"
            ))
            is CommandPipeline.Decision.NeedConfirm -> updateTerminal(id, state.copy(
                status = TerminalRunState.AWAITING_CONFIRM,
                hazards = decision.hazards
            ))
            is CommandPipeline.Decision.AutoRun -> runTerminal(id, state, pipeline)
        }
    }

    private suspend fun runTerminal(id: Long, state: TerminalRunState, pipeline: CommandPipeline) {
        if (pomodoroRepository.getOngoing() != null) {
            updateTerminal(id, state.copy(
                status = TerminalRunState.BLOCKED,
                error = "专注进行中，暂不执行命令。请先结束或放弃当前专注。"
            ))
            return
        }
        updateTerminal(id, state.copy(status = TerminalRunState.RUNNING))
        val result: ExecResult = try {
            pipeline.runConfirmed(state.command, state.actualRisk.coerceAtLeast(0))
        } catch (e: Exception) {
            ExecResult("failed", "", 0, "执行失败：${e.message ?: "未知错误"}")
        }
        updateTerminal(id, state.copy(
            status = result.status,
            output = result.output,
            error = result.error.orEmpty(),
            durationMs = result.durationMs
        ))
    }

    /** 工具卡「确认执行」：重新读库确认仍是 awaiting_confirm，防重复点击；风险等级由 CommandPipeline 再校验 */
    fun confirmTerminal(message: ChatMessageEntity) {
        val state = TerminalRunState.decodeOrNull(message.content) ?: return
        if (state.status != TerminalRunState.AWAITING_CONFIRM) return
        if (!terminalBusyIds.add(message.id)) return
        viewModelScope.launch {
            try {
                val latest = chatRepository.observeMessages(scopeType, scopeId, 200).first()
                    .firstOrNull { it.id == message.id }
                val cur = latest?.let { TerminalRunState.decodeOrNull(it.content) }
                val pipeline = commandPipeline
                if (cur != null && cur.status == TerminalRunState.AWAITING_CONFIRM && pipeline != null) {
                    runTerminal(message.id, cur, pipeline)
                }
            } finally {
                terminalBusyIds.remove(message.id)
            }
        }
    }

    /** 工具卡「取消」：仅待确认状态可取消；不执行、不改审计（audit 只在真正执行/被拒时落） */
    fun cancelTerminal(message: ChatMessageEntity) {
        val state = TerminalRunState.decodeOrNull(message.content) ?: return
        if (state.status != TerminalRunState.AWAITING_CONFIRM) return
        viewModelScope.launch {
            updateTerminal(message.id, state.copy(
                status = TerminalRunState.CANCELLED,
                error = "已取消执行"
            ))
        }
    }

    private fun terminalPlanError(r: AiResult.Failure): String = when (r) {
        is AiResult.Failure.Disabled -> "AI 未启用，且未命中本地模板（仅支持「打开应用名」「提醒文本」）"
        is AiResult.Failure.Auth -> "AI 鉴权失败（HTTP ${r.httpCode}）"
        is AiResult.Failure.Quota -> "AI 配额不足（HTTP ${r.httpCode}）"
        is AiResult.Failure.Network -> "AI 网络不可用，且未命中本地模板（仅支持「打开应用名」「提醒文本」）"
        is AiResult.Failure.Parse -> "AI 没能规划成单条安全命令；把任务拆成单个动作再试（如「打开微信」或「提醒喝水」）"
        is AiResult.Failure.Unsupported -> r.detail
    }

    /** 确认动态待办：目标对话内自动带 goalId（GOAL scope→scopeId；TODO scope→该待办所在 goalId） */
    fun confirmSuggestedTodo(card: TodoSuggestion) {
        viewModelScope.launch {
            val goalId = when (scopeType) {
                ChatScope.GOAL -> scopeId
                ChatScope.TODO -> todoRepository.get(scopeId)?.goalId
                else -> null
            }
            val title = card.title.trim()
            if (title.isEmpty()) { _suggestion.value = null; return@launch }
            todoRepository.addFromChat(
                title = title,
                estimatedMinutes = card.minutes.coerceIn(5, 480),
                startTime = parseDate(card.date),
                goalId = goalId,
                now = now()
            )
            _suggestion.value = null
            chatRepository.append(
                scopeType, scopeId, ChatRoles.ASSISTANT,
                "已添加待办「$title」" + (if (goalId != null) "（归属当前目标）" else "") + "。", now()
            )
        }
    }

    /** 确认进度：aiProgress=null → 本地规则估算（今日该待办 completed 番茄分钟 / 计划分钟 × 100） */
    fun confirmProgress(todoId: Long, aiProgress: Int?) {
        viewModelScope.launch {
            val percent = if (aiProgress != null) aiProgress.coerceIn(0, 100) else localProgressEstimate(todoId)
            todoRepository.setProgress(todoId, percent, now())
            _progress.value = null
            chatRepository.append(
                scopeType, scopeId, ChatRoles.ASSISTANT,
                "已更新进度为 $percent%" + (if (aiProgress == null) "（本地估算）" else "") + "。", now()
            )
        }
    }

    private suspend fun localProgressEstimate(todoId: Long): Int {
        val todo = todoRepository.get(todoId) ?: return 0
        if (todo.estimatedMinutes <= 0) return 0
        val dayStart = startOfDay(now())
        val sessions = pomodoroRepository.observeSessionsInRange(dayStart, dayStart + 86_400_000L).first()
            .filter { it.todoId == todoId && it.completed }
        val minutes = sessions.sumOf { ((it.endedAt ?: it.startedAt) - it.startedAt) / 60_000 }.toInt()
        return (minutes * 100 / todo.estimatedMinutes).coerceIn(0, 100)
    }

    private fun progressTargetTodoId(validMentionIds: List<Long>): Long? = when (scopeType) {
        ChatScope.TODO -> scopeId
        else -> validMentionIds.firstOrNull()
    }

    private fun roleName(): String = when (scopeType) {
        ChatScope.TODO -> "待办级对话（只围绕当前待办，辅助用户完成它）"
        ChatScope.GOAL -> "目标级对话（可索引本目标全部内容）"
        ChatScope.SUBJECT -> "学科级对话（${subjectName.ifBlank { "本学科" }}）"
        ChatScope.HEALTH -> "健康 AI（只使用 Health Connect 健康数据与作息记录）"
        ChatScope.BUDGET -> "预算 AI（只使用预算记录、限额与消费分类数据）"
        else -> "智能管家对话（可索引全应用知识库）"
    }

    private fun startOfDay(millis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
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

    companion object {
        private val LOCAL_ADD = Regex("^加待办[:：]\\s*(.+)$")

        /** 0.2.7：无压缩态时只带最近 10 轮（20 条消息）以内，避免 N 轮后 token 失控 */
        private const val HISTORY_MAX_MESSAGES = 20
        /** 0.2.13 上下文硬预算：历史 / 工具结果 / facts 各自限长，给输出保留足够 max_tokens */
        private const val HISTORY_CHAR_BUDGET = 5000
        private const val HISTORY_MESSAGE_CHAR_LIMIT = 1400
        /** 「更早消息未载入」系统提示的预留字符，保证合计仍 ≤ HISTORY_CHAR_BUDGET */
        private const val OMITTED_HINT_RESERVE = 90
    private const val TOOL_CONTEXT_CHAR_LIMIT = 16000
        private const val FACTS_CHAR_BUDGET = 9000
        /** 0.4.9：预算 AI 的本月全部账单明细专用预算（不截成最近 25 笔；足够容纳数百笔账单） */
        private const val BUDGET_FACTS_CHAR_BUDGET = 48_000
        private const val BUDGET_REFERENCE_CHAR_BUDGET = 48_000
    private const val REFERENCE_CHAR_BUDGET = 12000
        private const val MIN_BASE_FACTS_BUDGET = 3500
        /** 被 max_tokens 截断后最多自动续写几次（合并进同一条消息） */
        private const val MAX_AUTO_CONTINUES = 2
        private const val FALLBACK_OFFLINE =
            "AI 暂不可用（未配置或已关闭）。可用「加待办:标题」直接记一条待办，或在设置里配置 AI 后重试。"
        private const val FALLBACK_FAIL =
            "这次没连上 AI，已切换本地模式。可用「加待办:标题」直接建待办，或点重试。"
        private const val FALLBACK_EMPTY =
            "AI 这次没有返回正文（可能只输出了思考过程或达到 token 上限）。可点重试。"
        private const val CHAT_MAX_TOKENS = 4096
    }
}

/** 解析 assistant 回复中的 [TODO]/[PROGRESS] 标记行 → (纯文本, 待办建议?, 进度评估?) */
internal fun parseMarkers(content: String): Triple<String, TodoSuggestion?, ProgressEval?> {
    var todo: TodoSuggestion? = null
    var prog: ProgressEval? = null
    val kept = mutableListOf<String>()
    val lenient = Json { ignoreUnknownKeys = true; isLenient = true }
    for (line in content.split("\n")) {
        val t = line.trim()
        if (t.startsWith("[TODO]")) {
            val json = t.removePrefix("[TODO]").trim()
            runCatching {
                val o = lenient.parseToJsonElement(json).jsonObject
                val title = o["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (title.isNotEmpty()) {
                    todo = TodoSuggestion(
                        title = title,
                        minutes = o["minutes"]?.jsonPrimitive?.intOrNull ?: 25,
                        date = o["date"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    )
                }
            }
            continue
        }
        if (t.startsWith("[PROGRESS]")) {
            val json = t.removePrefix("[PROGRESS]").trim()
            runCatching {
                val o = lenient.parseToJsonElement(json).jsonObject
                prog = ProgressEval(
                    progress = o["progress"]?.jsonPrimitive?.intOrNull ?: 0,
                    note = o["note"]?.jsonPrimitive?.contentOrNull.orEmpty()
                )
            }
            continue
        }
        kept += line
    }
    return Triple(kept.joinToString("\n").trim(), todo, prog)
}
