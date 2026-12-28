package com.tomato.clock.domain.state

/** 022 §3.3 状态事件（纯本地规则；onEvent 幂等可重放） */
sealed interface StateEvent {
    data class TodoCompleted(val todoId: Long, val subject: String, val at: Long) : StateEvent
    data class FocusEnded(
        val todoId: Long?, val plannedMinutes: Int, val actualMinutes: Int,
        val abandoned: Boolean, val at: Long
    ) : StateEvent
    data class ChatCompressed(val weakPoints: List<String>, val progress: Int, val at: Long) : StateEvent
    /** 025 写入：summaryJson 可含 weakPoints/strongPoints/sleepHours/budgetMonthCents/deviceLimits 字段 */
    data class DailyReview(val summaryJson: String, val at: Long) : StateEvent
    data class CommandResult(val command: String, val success: Boolean, val durationMs: Long, val at: Long) : StateEvent
    /** A6 被动触发产物（由 PassiveTriggerDetector 生成，021/025 消费，不弹窗） */
    data class SuggestSplit(val todoId: Long, val reason: String, val at: Long) : StateEvent
}