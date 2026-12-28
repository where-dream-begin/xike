package com.tomato.clock.domain.fsrs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.data.repository.ReviewCardRepository
import com.tomato.clock.data.repository.ReviewLogRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ReviewViewModel(
    private val cardRepository: ReviewCardRepository,
    private val logRepository: ReviewLogRepository,
    private val now: () -> Long
) : ViewModel() {

    val dueCards: StateFlow<List<com.tomato.clock.data.db.ReviewCardEntity>> =
        cardRepository.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val current = MutableStateFlow<com.tomato.clock.data.db.ReviewCardEntity?>(null)
    val currentCard: StateFlow<com.tomato.clock.data.db.ReviewCardEntity?> = current

    fun startSession(limit: Int = 20) {
        viewModelScope.launch {
            current.value = cardRepository.getDue(now(), limit).firstOrNull()
        }
    }

    fun refreshCount(): Int = dueCards.value.count { it.dueAt <= now() }

    /** 评分 → FsrsScheduler → 卡片更新 + 日志落库 → 推进下一张 */
    fun rate(rating: Int) {
        val card = current.value ?: return
        viewModelScope.launch {
            val result = FsrsScheduler.schedule(
                rating = rating, stability = card.stability, difficulty = card.difficulty,
                lastReviewAt = card.lastReviewAt, reviewCount = card.reviewCount,
                phase = card.phase, nowMillis = now()
            )
            cardRepository.updateCard(
                card.copy(
                    stability = result.stability, difficulty = result.difficulty,
                    intervalDays = result.intervalDays, dueAt = result.dueAt,
                    lastReviewAt = now(), reviewCount = card.reviewCount + 1,
                    lapses = if (rating == 1) card.lapses + 1 else card.lapses,
                    phase = result.phase
                )
            )
            logRepository.record(card.id, rating, now(), result.elapsedDays)
            current.value = cardRepository.getDue(now(), 20).firstOrNull()
        }
    }

    /** 手动建卡；从待办生成的入口复用本方法（front=title, back=detail） */
    // E-036：todoId 可选参数——000 §4.2 实体语义「由哪个待办派生；null=手动创建」，
    // spec 调用点漏传导致待办建卡丢失关联，落盘时按数据契约补参数（默认 null 保持手动路径不变）
    fun addCard(subject: String, front: String, back: String, todoId: Long? = null) {
        if (front.isBlank() || back.isBlank()) return
        viewModelScope.launch {
            cardRepository.add(
                subject = subject.take(30), front = front.take(200), back = back.take(200),
                todoId = todoId, dueAt = now(), createdAt = now()
            )
            // E-032：建卡后立即刷新 current（spec addCard 原文不刷新，与 §1「到期即出现在复习页」验收冲突）
            current.value = cardRepository.getDue(now(), 20).firstOrNull()
        }
    }

    fun skip() {
        viewModelScope.launch {
            current.value = cardRepository.getDue(now(), 20).firstOrNull()
        }
    }
}
