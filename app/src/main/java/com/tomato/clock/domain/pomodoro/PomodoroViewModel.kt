package com.tomato.clock.domain.pomodoro

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.domain.state.StateEvent
import com.tomato.clock.domain.state.StateUpdater
import com.tomato.clock.domain.workspace.TodoWorkspaceArchiver
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PomodoroViewModel(
    private val pomodoroRepository: PomodoroRepository,
    private val settingsRepository: SettingsRepository,
    private val engine: PomodoroEngine,
    private val stateUpdater: StateUpdater? = null,
    /** 023 T3：自动完成待办需要；null 时只做会话落库（旧调用兼容） */
    private val todoRepository: TodoRepository? = null,
    /** 023 §3.2 构造追加的观察钩子（默认空实现，不破坏既有调用；生产经 stateUpdater 接线） */
    private val eventSink: (StateEvent) -> Unit = {},
    /** 融合升级：倒计时自然完成待办时归档 todospace + 对话总结 */
    private val workspaceArchiver: TodoWorkspaceArchiver? = null,
    /** 0.4.18：生产环境由 VM 自己驱动计时推进，离开专注页/切后台也能按时结束并自动进入下一轮（测试默认关闭） */
    private val autoTick: Boolean = false,
    /** 0.4.18：前台服务同步回调（页面注入）——后台自动进入下一轮时也能正确启停通知，不依赖专注页仍在前台 */
    private val startFocusForeground: ((Long, String, Boolean) -> Unit)? = null,
    private val stopFocusForeground: (() -> Unit)? = null,
    /** 0.4.63：待办计时完成/提前结束待办时触发 AI 教练复盘（默认空实现） */
    private val onReviewTriggered: (Long) -> Unit = {}
) : ViewModel() {

    private val _uiState = MutableStateFlow(PomodoroUiState())
    val uiState: StateFlow<PomodoroUiState> = _uiState

    /** 统一出口：先通知外部 eventSink（测试/观察者），再交给 022 StateUpdater 落画像 */
    private suspend fun emit(e: StateEvent) {
        eventSink(e)
        stateUpdater?.onEvent(e)
    }

    /** 待机展示用的 focus 时长缓存（§1：冷启动待机显示 25:00；来源为设置，非硬编码） */
    private var idleFocusMillis: Long = 0L

    /** 0.4.18：同步互斥标记。旧实现用 `_uiState.value !== state` 做防重入，但 Room 落库是挂起点，
     * 两个 500ms tick 可能同时通过检查，导致重复 finish / 重复发事件 / 重复开下一轮会话。 */
    private var advancing = false
    private var starting = false

    /** 023 T2：「稍后」冷却到点（epoch ms）。纯内存态——Activity 级 VM 跨页签保留，进程重启归零 */
    private val _snoozeUntil = MutableStateFlow(0L)
    val snoozeUntil: StateFlow<Long> = _snoozeUntil

    /** 0.4.4 单次专注时长：只影响下一轮，不改全局设置；null=跟随设置 */
    private val _oneOffFocusMinutes = MutableStateFlow<Int?>(null)
    val oneOffFocusMinutes: StateFlow<Int?> = _oneOffFocusMinutes

    /** 023 T2：「稍后」30 分钟内不再展示推荐卡；state 在 VM 内而非 composable remember，切页签不丢 */
    fun snoozeRecommendation(now: Long = engine.nowMillis()) {
        _snoozeUntil.value = now + 30 * 60_000L
    }

    /** 进程被杀后的脏会话清理（R1 P1-5 契约：endedAt 由 SQL 固定为 startedAt） */
    init {
        viewModelScope.launch {
            pomodoroRepository.closeStaleSessions()
            val snapshot = settingsRepository.currentSnapshot()
            idleFocusMillis = snapshot.pomodoroFocusMinutes * 60_000L
        }
        if (autoTick) {
            viewModelScope.launch {
                while (isActive) {
                    onTick()
                    delay(if (_uiState.value.phase == PomodoroPhase.IDLE) 1500L else 500L)
                }
            }
        }
    }

    /** 选择下一轮的「单次」专注分钟数（1..480）；传 null 回到设置默认。 */
    fun selectOneOffFocusMinutes(minutes: Int?) {
        _oneOffFocusMinutes.value = minutes?.coerceIn(1, 480)
    }

    /**
     * 开始一轮番茄；session 落库后进入 FOCUS。IDLE 之外的状态下调用为无操作。
     * 时长优先级：显式 override > 绑定待办的预估时长 > 单次选择 > 全局设置。
     * 0.4.4：修复「待办写 60/90 分钟，进番茄钟却变 25 分钟」。
     */
    fun startFocus(todoId: Long? = null, focusMinutesOverride: Int? = null) {
        if (_uiState.value.phase != PomodoroPhase.IDLE || starting || advancing) return
        starting = true
        viewModelScope.launch {
            try {
                beginFocus(todoId, focusMinutesOverride)
            } finally {
                starting = false
            }
        }
    }

    /** 开始一段专注并写上循环上下文；普通番茄与旧测试路径保持 cycle 全 0。 */
    private suspend fun beginFocus(todoId: Long?, focusMinutesOverride: Int?) {
        val snapshot = settingsRepository.currentSnapshot()
        val todo = todoId?.let { todoRepository?.get(it) }
        val todoMinutes = todo?.estimatedMinutes?.takeIf { it > 0 }
        val requested = focusMinutesOverride ?: todoMinutes ?: _oneOffFocusMinutes.value ?: snapshot.pomodoroFocusMinutes
        val minutes = requested.coerceIn(1, 480)
        val startedAt = engine.nowMillis()
        val sessionId = pomodoroRepository.start(todoId, minutes, startedAt)
        _oneOffFocusMinutes.value = null
        _uiState.value = engine.startFocus(minutes, todoId, sessionId).copy(
            focusCountToday = _uiState.value.focusCountToday,
            cycleGroupId = todo?.cycleGroupId,
            cycleIndex = todo?.cycleIndex ?: 0,
            cycleTotal = todo?.cycleTotal ?: 0,
            cycleBreakMinutes = todo?.cycleBreakMinutes ?: 0
        )
        syncForeground(_uiState.value)
    }

    /** 0.4.18：按当前阶段启停专注前台服务；失败不影响计时状态机 */
    private suspend fun syncForeground(state: PomodoroUiState) {
        if (state.phase == PomodoroPhase.FOCUS) {
            val title = state.todoId?.let { id ->
                runCatching { todoRepository?.get(id)?.title }.getOrNull()
            }.orEmpty()
            val capsule = runCatching { settingsRepository.currentSnapshot().focusCapsuleEnabled }.getOrDefault(false)
            runCatching { startFocusForeground?.invoke(state.phaseEndAt, title, capsule) }
        } else {
            runCatching { stopFocusForeground?.invoke() }
        }
    }

    /** 0.4.4：专注进行中把本轮改为 minutes 分钟（仍从本轮开始时刻起算），并更新会话行。 */
    fun updateCurrentFocusMinutes(minutes: Int) {
        val state = _uiState.value
        if (state.phase != PomodoroPhase.FOCUS) return
        val m = minutes.coerceIn(1, 480)
        _uiState.value = state.copy(phaseEndAt = state.phaseStartAt + m * 60_000L)
        viewModelScope.launch {
            val id = state.sessionDbId
            if (id != null) pomodoroRepository.updatePlannedMinutes(id, m)
            syncForeground(_uiState.value)
        }
    }

    /** 中途放弃：FOCUS 会话落库 completed=false，回到 IDLE */
    fun giveUp() {
        val state = _uiState.value
        if (state.phase == PomodoroPhase.IDLE) return
        // 0.4.18：正在推进/启动中（含到点自动结束）时不与状态机抢写，避免同一会话被 finish 两次
        if (advancing || starting) return
        advancing = true
        viewModelScope.launch {
            try {
                if (state.phase == PomodoroPhase.FOCUS && state.sessionDbId != null) {
                    val endedAt = engine.nowMillis()
                    pomodoroRepository.finish(state.sessionDbId, endedAt, completed = false)
                    emit(
                        StateEvent.FocusEnded(
                            todoId = state.todoId,
                            plannedMinutes = ((state.phaseEndAt - state.phaseStartAt) / 60_000L).toInt(),
                            actualMinutes = ((endedAt - state.phaseStartAt) / 60_000L).toInt().coerceAtLeast(0),
                            abandoned = true,
                            at = endedAt
                        )
                    )
                }
                _uiState.value = PomodoroUiState(focusCountToday = state.focusCountToday)
                syncForeground(_uiState.value)
                // 0.4.63：中途放弃待办专注 → 触发「未完成 / 多次受阻」复盘
                if (state.phase == PomodoroPhase.FOCUS && state.todoId != null) {
                    runCatching { onReviewTriggered(state.todoId) }
                }
            } finally {
                advancing = false
            }
        }
    }

    /**
     * 0.4.37：提前结束专注。
     * - 已专注满 1 分钟：按「已完成」落库并计入本次专注分钟与今日番茄数；
     * - 不足 1 分钟：丢弃会话，不计入计时与任何统计（避免刷番茄数/污染平均专注）。
     * 只处理 FOCUS；BREAK 请用 [giveUp]。
     */
    fun finishFocusEarly() {
        val state = _uiState.value
        if (state.phase != PomodoroPhase.FOCUS) return
        if (advancing || starting) return
        advancing = true
        viewModelScope.launch {
            try {
                val endedAt = engine.nowMillis()
                val elapsedMs = (endedAt - state.phaseStartAt).coerceAtLeast(0L)
                val counted = PomodoroFinishRules.countsAsFocus(elapsedMs)
                val id = state.sessionDbId
                if (id != null) {
                    if (counted) pomodoroRepository.finish(id, endedAt, completed = true)
                    else pomodoroRepository.discard(id)
                }
                if (counted) {
                    emit(
                        StateEvent.FocusEnded(
                            todoId = state.todoId,
                            plannedMinutes = ((state.phaseEndAt - state.phaseStartAt) / 60_000L).toInt(),
                            actualMinutes = (elapsedMs / 60_000L).toInt().coerceAtLeast(1),
                            abandoned = false,
                            at = endedAt
                        )
                    )
                }
                _uiState.value = PomodoroUiState(
                    focusCountToday = state.focusCountToday + if (counted) 1 else 0
                )
                syncForeground(_uiState.value)
                // 0.4.63：非严格模式提前结束待办倒计时且计入专注 → 触发复盘
                if (counted && state.todoId != null) {
                    runCatching { onReviewTriggered(state.todoId) }
                }
            } finally {
                advancing = false
            }
        }
    }

    /** UI 每 500ms 调用一次（VM 自身也会按节拍调用）；阶段到点后推进状态机 */
    fun onTick() {
        val state = _uiState.value
        if (!engine.isPhaseFinished(state)) return
        // 0.4.18：同步置位，防止在 Room 挂起期间被下一个 tick 重入
        if (advancing || starting) return
        advancing = true
        viewModelScope.launch {
            try {
                if (_uiState.value !== state) return@launch
                when (state.phase) {
                PomodoroPhase.FOCUS -> {
                    state.sessionDbId?.let {
                        pomodoroRepository.finish(it, state.phaseEndAt, completed = true)
                    }
                    emit(
                        StateEvent.FocusEnded(
                            todoId = state.todoId,
                            plannedMinutes = ((state.phaseEndAt - state.phaseStartAt) / 60_000L).toInt(),
                            actualMinutes = ((state.phaseEndAt - state.phaseStartAt) / 60_000L).toInt(),
                            abandoned = false,
                            at = state.phaseEndAt
                        )
                    )
                    val snapshot = settingsRepository.currentSnapshot()
                    // 023 §3.2：普通待办遵循自动完成开关；0.4.15 循环里的本轮天然就是一段番茄，
                    // 自然走完必须记为完成一轮（否则「已完成 N 轮」永远不前进）。
                    val todoId = state.todoId
                    val todo = todoId?.let { todoRepository?.get(it) }
                    val inCycle = state.cycleTotal > 1 || (todo?.cycleTotal ?: 0) > 1
                    if (todo != null && todo.status != 2 && (inCycle || snapshot.focusAutoCompleteTodo)) {
                        todoRepository?.changeStatus(todo.id, status = 2, now = state.phaseEndAt)
                        emit(StateEvent.TodoCompleted(todoId = todo.id, subject = todo.subject, at = state.phaseEndAt))
                        runCatching { workspaceArchiver?.archive(todo.id, state.phaseEndAt) }
                        // 0.4.63：待办计时完成并自动完成待办 → 触发 AI 教练复盘（修复此前不显示复盘）
                        runCatching { onReviewTriggered(todo.id) }
                    } else if (todo != null && todo.status != 2) {
                        // 计时自然结束但待办未自动完成（关闭了自动完成开关）→ 进入「未完成」复盘场景
                        runCatching { onReviewTriggered(todo.id) }
                    }
                    val total = maxOf(state.cycleTotal, todo?.cycleTotal ?: 0)
                    val groupId = state.cycleGroupId ?: todo?.cycleGroupId
                    val currentIndex = maxOf(state.cycleIndex, todo?.cycleIndex ?: 0)
                    val restMinutes = maxOf(state.cycleBreakMinutes, todo?.cycleBreakMinutes ?: 0)
                    val next = if (inCycle && groupId != null && todoRepository != null) {
                        // 0.4.21：取下一轮最近的未开始轮次；即使紧邻轮次被删除/手动完成，也能顺延到后面的轮次
                        todoRepository.observeTodos().first()
                            .filter { it.cycleGroupId == groupId && it.cycleIndex > currentIndex && it.status == 0 }
                            .minByOrNull { it.cycleIndex }
                    } else null
                    if (next != null) {
                        if (restMinutes > 0) {
                            // 休息期间 todoId 指向下一轮，结束后无需用户再操作，自动开始专注。
                            _uiState.value = engine.startBreak(restMinutes, state.focusCountToday + 1).copy(
                                todoId = next.id, cycleGroupId = groupId,
                                cycleIndex = next.cycleIndex, cycleTotal = total, cycleBreakMinutes = restMinutes
                            )
                        } else {
                            beginFocus(next.id, next.estimatedMinutes)
                        }
                    } else if (inCycle) {
                        // 最后一轮（或后面轮次已被删除/完成）：不补一段无意义的休息。
                        _uiState.value = PomodoroUiState(focusCountToday = state.focusCountToday + 1)
                    } else {
                        _uiState.value = engine.startBreak(snapshot.pomodoroBreakMinutes, state.focusCountToday + 1)
                    }
                }
                PomodoroPhase.BREAK -> {
                    val nextId = state.todoId
                    val groupId = state.cycleGroupId
                    if (groupId != null && state.cycleTotal > 1 && nextId != null) {
                        val next = todoRepository?.get(nextId)
                        if (next != null && next.status == 0) {
                            beginFocus(next.id, next.estimatedMinutes)
                        } else {
                            val pending = todoRepository?.observeTodos()?.first()?.filter {
                                it.cycleGroupId == groupId && it.cycleIndex >= state.cycleIndex && it.status == 0
                            }?.minByOrNull { it.cycleIndex }
                            if (pending != null) beginFocus(pending.id, pending.estimatedMinutes)
                            else _uiState.value = PomodoroUiState(focusCountToday = state.focusCountToday)
                        }
                    } else {
                        _uiState.value = PomodoroUiState(focusCountToday = state.focusCountToday)
                    }
                }
                PomodoroPhase.IDLE -> Unit
                }
                // 0.4.18：阶段切换后同步前台服务（后台自动进入下一轮/休息也能正确更新/停止通知）
                syncForeground(_uiState.value)
            } finally {
                advancing = false
            }
        }
    }

    /** UI 渲染倒计时文本用；待机态显示 focus 时长（§1 冷启动 25:00），进行态显示剩余 */
    fun formatRemaining(): String {
        val state = _uiState.value
        val millis = if (state.phase == PomodoroPhase.IDLE) {
            val selected = _oneOffFocusMinutes.value
            if (selected != null) selected * 60_000L else idleFocusMillis
        }
        else engine.remainingMillis(state)
        return engine.formatCountdown(millis)
    }
}

/** 0.4.37：番茄钟提前结束的计数规则（纯函数便于单测）。 */
object PomodoroFinishRules {
    /** 专注满 1 分钟才计入计时与统计；不足 1 分钟直接丢弃。 */
    const val MIN_COUNT_MILLIS: Long = 60_000L

    fun countsAsFocus(elapsedMs: Long): Boolean = elapsedMs >= MIN_COUNT_MILLIS

    /**
     * 0.4.62：非严格模式下待办倒计时允许提前结束（满 1 分钟计入今日待办时长，不足 1 分钟丢弃不计）；
     * 严格模式仍按「放弃」处理，避免绕过严格约束。
     */
    fun earlyFinishAllowed(strictModeEnabled: Boolean): Boolean = !strictModeEnabled
}
