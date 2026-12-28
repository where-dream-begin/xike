package com.tomato.clock.widget

import com.tomato.clock.domain.pomodoro.PomodoroPhase

data class WidgetUiState(
    val focusCountToday: Int,
    val phase: PomodoroPhase,
    val remainingMillis: Long,       // phase != IDLE 时的剩余；IDLE 为 0
    val stateUpdatedAt: Long
)

object WidgetStateMapper {

    /** 主状态行文案 */
    fun statusLine(state: WidgetUiState): String = when (state.phase) {
        PomodoroPhase.IDLE -> "点击开始番茄"
        PomodoroPhase.FOCUS -> "专注中 " + formatRemaining(state.remainingMillis)
        PomodoroPhase.BREAK -> "休息中 " + formatRemaining(state.remainingMillis)
    }

    fun formatRemaining(remainingMillis: Long): String {
        val totalSeconds = (remainingMillis / 1000).coerceIn(0, 99 * 60 + 59)
        return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
    }

    /** 刷新优先级：phase 变化 > 计数变化 > 时间推进；IDLE 且数据未变时返回 false（跳过刷新） */
    fun shouldRefresh(old: WidgetUiState?, new: WidgetUiState): Boolean {
        if (old == null) return true
        if (old.phase != new.phase) return true
        if (old.focusCountToday != new.focusCountToday) return true
        if (new.phase == PomodoroPhase.IDLE) return false
        return kotlin.math.abs(old.remainingMillis - new.remainingMillis) >= 1000
    }
}
