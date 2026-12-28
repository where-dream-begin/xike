package com.tomato.clock.domain.pomodoro

/** 0.3.0：点待办卡片进入该待办计时时的三种结果 */
enum class TodoFocusAction { START, CONTINUE, BUSY }

/**
 * 纯函数：待办卡片点击 → 计时动作。
 * - IDLE：为这张卡片开始一轮新番茄；
 * - FOCUS 且正在计时的就是这张待办：直接回到专注页继续；
 * - 正在进行别的计时：不抢走当前专注，提示先结束当前番茄。
 */
object TodoFocusPolicy {
    fun action(phase: PomodoroPhase, currentTodoId: Long?, targetTodoId: Long): TodoFocusAction = when (phase) {
        PomodoroPhase.IDLE -> TodoFocusAction.START
        else -> if (currentTodoId == targetTodoId) TodoFocusAction.CONTINUE else TodoFocusAction.BUSY
    }
}
