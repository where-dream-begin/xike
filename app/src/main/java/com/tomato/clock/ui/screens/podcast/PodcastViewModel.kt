package com.tomato.clock.ui.screens.podcast

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.describe
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.WorkspaceRepository
import com.tomato.clock.domain.chat.ContextAssembler
import com.tomato.clock.domain.podcast.PodcastDraftStore
import com.tomato.clock.domain.podcast.PodcastGenerator
import com.tomato.clock.domain.podcast.PodcastScript
import com.tomato.clock.domain.todo.TodayTodoScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PodcastUiState(
    val generating: Boolean = false,
    val progress: String = "",
    val script: PodcastScript? = null,
    val error: String? = null,
    val sourceLabel: String = "",
    val scopeTodoId: Long? = null,
    /** 本次生成成功：PodcastScreen 用它把结果写回原 AI 对话（只写一次，consume 后清零） */
    val announceGenerated: Boolean = false
)

class PodcastViewModel(
    private val todoRepository: TodoRepository,
    private val workspaceRepository: WorkspaceRepository,
    private val generator: PodcastGenerator,
    private val now: () -> Long = { System.currentTimeMillis() },
    /** 0.4.6：从 AI 对话工具进入时的来源 scope；-1 = 无来源（兼容旧调用） */
    private val contextAssembler: ContextAssembler? = null,
    private val originScopeType: Int = -1,
    private val originScopeId: Long = 0L,
    private val originSubjectName: String = ""
) : ViewModel() {

    private val sourceKey: String = if (originScopeType >= 0)
        "scope:$originScopeType:$originScopeId:${originSubjectName.trim().lowercase()}" else "today"

    private val _state = MutableStateFlow(
        PodcastUiState(
            script = if (PodcastDraftStore.lastScopeKey == sourceKey) PodcastDraftStore.last else null,
            sourceLabel = if (PodcastDraftStore.lastScopeKey == sourceKey) PodcastDraftStore.lastSourceLabel else "",
            scopeTodoId = if (originScopeType >= 0) null else PodcastDraftStore.lastTodoId
        )
    )
    val state: StateFlow<PodcastUiState> = _state

    fun consumeGeneratedAnnouncement() { _state.update { it.copy(announceGenerated = false) } }

    /** 生成播客。topic 非空时是用户通过 AI 点名要聊的主题；上下文来自原对话与它所在的 space。 */
    fun generate(topic: String = "") {
        if (_state.value.generating) return
        _state.update { it.copy(generating = true, error = null, progress = "正在整理当前对话与空间资料…") }
        viewModelScope.launch {
            try {
                val (label, block) = gather(topic)
                if (block.isBlank()) {
                    _state.update { it.copy(generating = false, progress = "", error = "当前对话与空间里没有足够的素材，先聊几句或上传资料再生成播客。") }
                    return@launch
                }
                _state.update { it.copy(progress = "AI 正在写双人播客脚本（3–5 章）…") }
                when (val r = generator.generate(label, block, now())) {
                    is AiResult.Success -> {
                        val script = r.data
                        PodcastDraftStore.last = script
                        PodcastDraftStore.lastSourceLabel = label
                        PodcastDraftStore.lastTodoId = null
                        PodcastDraftStore.lastScopeKey = sourceKey
                        _state.update {
                            it.copy(
                                generating = false, progress = "", script = script, error = null,
                                sourceLabel = label, scopeTodoId = if (originScopeType >= 0) null else it.scopeTodoId,
                                announceGenerated = originScopeType >= 0
                            )
                        }
                    }
                    is AiResult.Failure -> _state.update {
                        it.copy(generating = false, progress = "", error = "播客生成失败：${r.describe()}")
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(generating = false, progress = "", error = "播客生成失败：${e.message ?: "未知错误"}") }
            }
        }
    }

    private suspend fun gather(topic: String): Pair<String, String> {
        if (originScopeType >= 0 && contextAssembler != null) {
            val ctx = contextAssembler.podcastConversationFacts(originScopeType, originScopeId, originSubjectName)
            val baseLabel = when (originScopeType) {
                ChatScope.TODO -> "来自这条待办的对话与 todospace"
                ChatScope.SUBJECT -> "来自${originSubjectName.ifBlank { "本学科" }}的对话与 subjectspace"
                ChatScope.GOAL -> "来自目标对话与目标资料"
                ChatScope.BUDGET -> "来自预算 AI 对话与本月预算数据"
                ChatScope.HEALTH -> "来自健康 AI 对话与健康数据"
                else -> "来自智能管家对话与全局知识库"
            }
            val label = baseLabel + if (topic.isNotBlank()) " · ${topic.take(24)}" else ""
            val topicBlock = if (topic.isBlank()) "" else "【用户点播的主题】${topic.take(500)}\n\n"
            return label to (topicBlock + ctx)
        }
        return gatherToday()
    }

    /** 旧入口兼容：没有对话来源时，用今日待办 + 相关资料生成。 */
    private suspend fun gatherToday(): Pair<String, String> {
        val allTodos = todoRepository.observeTodos().first()
        val nowMs = now()
        val todos: List<TodoEntity> = TodayTodoScope.filter(allTodos, nowMs).filter { it.status <= 2 }
            .sortedWith(compareBy<TodoEntity>({ it.status == 2 }, { it.priority }, { it.startTime ?: Long.MAX_VALUE }))
        val ids = todos.map { it.id }.toSet()
        val subjects = todos.map { it.subject.trim() }.filter { it.isNotEmpty() }.toSet()
        val docs = workspaceRepository.getAll().filter {
            it.todoId in ids || (it.todoId == null && it.subject.trim() in subjects)
        }.sortedWith(compareByDescending<com.tomato.clock.data.db.WorkspaceDocEntity> { it.kind == "summary" }.thenByDescending { it.updatedAt })
            .take(5)
        val label = "今日学习 · ${todos.size} 条待办 · ${docs.size} 份资料"
        val sb = StringBuilder()
        sb.append("【今日待办】\n")
        if (todos.isEmpty()) sb.append("（暂无今日待办）\n")
        else todos.take(12).forEach { t ->
            sb.append("- [").append(if (t.status == 2) "已完成" else "待完成").append("] ").append(t.title.take(70))
            sb.append("｜预计 ").append(t.estimatedMinutes).append(" 分钟\n")
        }
        docs.forEach { d ->
            sb.append("\n《").append(d.title.take(50)).append("》\n")
            sb.append(d.content.take(3000)).append("\n")
        }
        return label to sb.toString().take(15_000)
    }
}
