package com.tomato.clock.domain.pomodoro

/** 可注入的时钟；测试用 fake 固定时间 */
fun interface PomodoroClock {
    fun nowMillis(): Long
}

enum class PomodoroPhase { IDLE, FOCUS, BREAK }

data class PomodoroUiState(
    val phase: PomodoroPhase = PomodoroPhase.IDLE,
    val sessionDbId: Long? = null,   // FOCUS 进行中对应的 pomodoro_sessions 行 id
    val todoId: Long? = null,        // 本次番茄关联的待办；null=自由专注
    val phaseStartAt: Long = 0,      // 本段开始时刻 epochMillis
    val phaseEndAt: Long = 0,        // 本段计划结束时刻 epochMillis
    val focusCountToday: Int = 0,    // 今日已完成番茄数（UI 展示）
    /** 0.4.15：番茄循环上下文；普通番茄全为 0 / null。休息段 todoId 指向即将开始的下一轮。 */
    val cycleGroupId: Long? = null,
    val cycleIndex: Int = 0,
    val cycleTotal: Int = 0,
    val cycleBreakMinutes: Int = 0
)

class PomodoroEngine(private val clock: PomodoroClock) {

    fun nowMillis(): Long = clock.nowMillis()

    fun startFocus(focusMinutes: Int, todoId: Long?, sessionDbId: Long): PomodoroUiState {
        val now = clock.nowMillis()
        return PomodoroUiState(
            phase = PomodoroPhase.FOCUS,
            sessionDbId = sessionDbId,
            todoId = todoId,
            phaseStartAt = now,
            phaseEndAt = now + focusMinutes * 60_000L
        )
    }

    fun startBreak(breakMinutes: Int, focusCountToday: Int): PomodoroUiState {
        val now = clock.nowMillis()
        return PomodoroUiState(
            phase = PomodoroPhase.BREAK,
            phaseStartAt = now,
            phaseEndAt = now + breakMinutes * 60_000L,
            focusCountToday = focusCountToday
        )
    }

    fun remainingMillis(state: PomodoroUiState): Long =
        if (state.phase == PomodoroPhase.IDLE) 0L
        else (state.phaseEndAt - clock.nowMillis()).coerceAtLeast(0L)

    fun isPhaseFinished(state: PomodoroUiState): Boolean =
        state.phase != PomodoroPhase.IDLE && clock.nowMillis() >= state.phaseEndAt

    /** 倒计时文本，恒为 "MM:SS"；超过 99:59 时钳制为 "99:59"，负数钳制为 "00:00" */
    fun formatCountdown(remainingMillis: Long): String {
        val totalSeconds = (remainingMillis / 1000).coerceIn(0, 99 * 60 + 59)
        return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
    }
}
