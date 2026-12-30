package com.tomato.clock.domain.todo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.ai.AiResult
import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.repository.AiMemoryRepository
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.domain.analyze.ActionRuleStore
import com.tomato.clock.domain.state.StateEvent
import com.tomato.clock.domain.state.StateUpdater
import com.tomato.clock.domain.workspace.TodoWorkspaceArchiver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface TodoAiState {
    data object Idle : TodoAiState
    data object Running : TodoAiState
    data class Failed(val message: String) : TodoAiState
    data class Succeeded(val message: String) : TodoAiState
}

class TodoViewModel(
    private val todoRepository: TodoRepository,
    private val settingsRepository: SettingsRepository,
    private val aiAssistant: TodoAiAssistant,
    private val now: () -> Long
    , private val stateUpdater: StateUpdater? = null,
    /** 融合升级：待办完成 → todospace+对话总结成 MD，写入全局知识库 */
    private val workspaceArchiver: TodoWorkspaceArchiver? = null,
    /** 0.4.63：复盘沉淀的行动规则（AI 拆解待办前注入提示词） */
    private val memoryRepository: AiMemoryRepository? = null
) : ViewModel() {

    private val sortMode = MutableStateFlow(TodoSortMode.LOCAL)
    private val aiState = MutableStateFlow<TodoAiState>(TodoAiState.Idle)
    val aiUiState: StateFlow<TodoAiState> = aiState
    /** 0.4.21：循环拆解/整组删除的结果提示（Snackbar 消费后清空） */
    private val cycleNotice = MutableStateFlow<String?>(null)
    val cycleNoticeState: StateFlow<String?> = cycleNotice

    /** 启动恢复持久化排序模式（todo_sort_mode，000 §4.3 第 15 个 key，005 v1.1） */
    init {
        viewModelScope.launch {
            if (settingsRepository.currentSnapshot().todoSortMode == 1) {
                sortMode.value = TodoSortMode.AI
            }
        }
    }

    val todos: StateFlow<List<TodoUiItem>> =
        combine(todoRepository.observeTodos(), sortMode) { entities, mode ->
            val items = entities.map { e ->
                TodoUiItem(
                    id = e.id, title = e.title, subject = e.subject, detail = e.detail,
                    priority = e.priority, estimatedMinutes = e.estimatedMinutes,
                    startTimeMillis = e.startTime, status = e.status,
                    aiGenerated = e.aiGenerated, sortWeight = e.sortWeight, createdAt = e.createdAt,
                    deadlineAt = e.deadlineAt, startReminder = e.startReminder,
                    cycleGroupId = e.cycleGroupId, cycleIndex = e.cycleIndex,
                    cycleTotal = e.cycleTotal, cycleBreakMinutes = e.cycleBreakMinutes
                )
            }
            val ordered = if (mode == TodoSortMode.AI) items else items.sortedWith(TodoLocalComparator)
            // 0.4.21：同一循环组的轮次在列表中聚拢并保持 1→N 轮顺序，不被其它待办打散
            TodoCycleRules.clusterRounds(ordered)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** AI 拆解生成待办；任何 Failure 均落 aiState.Failed 并保持数据不变（需求 #19） */
    fun generateFromInput(userInput: String) {
        val input = userInput.trim()
        if (input.isEmpty() || aiState.value is TodoAiState.Running) return
        aiState.value = TodoAiState.Running
        viewModelScope.launch {
            // 0.4.63：把复盘行动规则带进 AI 规划，形成复盘 → 下次规划的闭环
            val rules = ActionRuleStore.loadRules(memoryRepository)
            when (val result = aiAssistant.generateTodos(input, now(), rules)) {
                is AiResult.Success -> {
                    result.data.forEach { draft ->
                        todoRepository.add(
                            title = draft.title, subject = draft.subject, detail = draft.detail,
                            priority = draft.priority, estimatedMinutes = draft.estimatedMinutes,
                            startTime = draft.startTimeMillis, aiGenerated = true,
                            sortWeight = 0.0, now = now()
                        )
                    }
                    aiState.value = TodoAiState.Succeeded("已生成 ${result.data.size} 条待办")
                }
                is AiResult.Failure -> aiState.value = TodoAiState.Failed(failureMessage(result))
            }
        }
    }

    /** AI 排序：成功写 sortWeight 且 mode=AI；任何失败回退本地排序，绝不写 sortWeight */
    fun applyAiSort() {
        if (aiState.value is TodoAiState.Running) return
        aiState.value = TodoAiState.Running
        viewModelScope.launch {
            val entities = todoRepository.observeTodos().first()
            val inputs = entities
                .filter { it.status == 0 || it.status == 1 }
                .map { TodoSortInput(it.id, it.title, it.subject, it.priority, it.estimatedMinutes, it.startTime) }
            when (val result = aiAssistant.sortWeights(inputs, now())) {
                is AiResult.Success -> {
                    result.data.forEach { item ->
                        todoRepository.setSortWeight(item.id, item.sortWeight, now())
                    }
                    sortMode.value = TodoSortMode.AI
                    settingsRepository.setTodoSortMode(1)
                    aiState.value = TodoAiState.Succeeded("AI 排序完成")
                }
                is AiResult.Failure -> {
                    sortMode.value = TodoSortMode.LOCAL
                    settingsRepository.setTodoSortMode(0)
                    aiState.value = TodoAiState.Failed("AI 排序失败，已按本地规则排序（${failureMessage(result)}）")
                }
            }
        }
    }

    fun addManual(title: String, subject: String, detail: String, priority: Int,
                  estimatedMinutes: Int, startTimeMillis: Long?) {
        val t = title.trim()
        if (t.isEmpty()) return
        viewModelScope.launch {
            todoRepository.add(
                title = t, subject = subject.trim().take(30), detail = detail.trim().take(200),
                priority = priority.coerceIn(1, 3), estimatedMinutes = estimatedMinutes.coerceIn(1, 240),
                startTime = startTimeMillis, aiGenerated = false, sortWeight = 0.0, now = now()
            )
        }
    }

    fun changeStatus(id: Long, status: Int) {
        viewModelScope.launch {
            val before = todoRepository.get(id)
            todoRepository.changeStatus(id, status, now())
            if (status == 2 && before != null && before.status != 2) {
                stateUpdater?.onEvent(StateEvent.TodoCompleted(id, before.subject, now()))
                runCatching { workspaceArchiver?.archive(id, now()) }
            }
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch { todoRepository.remove(id) }
    }

    /** 0.4.21：删除整个循环组的所有轮次 */
    fun deleteCycle(groupId: Long) {
        viewModelScope.launch { todoRepository.removeCycle(groupId) }
    }

    /** 0.4.21：待办列表内直接手动拆成番茄循环（与对话工具同一仓储逻辑） */
    fun splitIntoCycle(id: Long, focusMinutes: Int, breakMinutes: Int) {
        viewModelScope.launch {
            val result = todoRepository.splitIntoCycles(id, focusMinutes, breakMinutes, now())
            cycleNotice.value = result.message
        }
    }

    fun dismissCycleNotice() {
        cycleNotice.value = null
    }

    fun dismissAiState() {
        if (aiState.value !is TodoAiState.Running) aiState.value = TodoAiState.Idle
    }

    /** 000 §3.4：分型消息；绝不吞掉 Failure */
    private fun failureMessage(result: AiResult.Failure): String = when (result) {
        is AiResult.Failure.Disabled -> "未配置 AI，请在设置页配置后使用"
        is AiResult.Failure.Network -> "网络不可用，请检查网络后重试"
        is AiResult.Failure.Auth -> "API Key 无效或已过期"
        is AiResult.Failure.Quota -> "AI 额度不足"
        is AiResult.Failure.Parse -> "AI 返回格式异常"
        else -> "AI 调用失败"
    }
}
