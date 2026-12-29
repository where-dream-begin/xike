package com.tomato.clock.domain.lecture

/**
 * 0.4.29：讲题播放器的有限状态机。
 * 把「未开始 / 讲解中 / 等待后续分镜（思考）/ 暂停 / 已完成」显式建模，
 * UI 才能稳定展示“正在思考”“正在讲解”等状态，避免用户面对空白等待。
 */
enum class LecturePlaybackPhase { IDLE, THINKING, SPEAKING, PAUSED, COMPLETED }

object LecturePlaybackRules {

    fun phase(
        everPlayed: Boolean,
        playing: Boolean,
        waitingForMore: Boolean,
        completed: Boolean
    ): LecturePlaybackPhase = when {
        !everPlayed -> LecturePlaybackPhase.IDLE
        completed -> LecturePlaybackPhase.COMPLETED
        waitingForMore -> LecturePlaybackPhase.THINKING
        playing -> LecturePlaybackPhase.SPEAKING
        else -> LecturePlaybackPhase.PAUSED
    }

    fun phaseLabel(phase: LecturePlaybackPhase): String = when (phase) {
        LecturePlaybackPhase.IDLE -> "待开始"
        LecturePlaybackPhase.THINKING -> "正在生成下一段…"
        LecturePlaybackPhase.SPEAKING -> "讲解中"
        LecturePlaybackPhase.PAUSED -> "已暂停"
        LecturePlaybackPhase.COMPLETED -> "已讲完"
    }

    /**
     * 字幕渐进显示目标字数：
     * 未开始/已完成直接给全量；朗读中按已念字数露出（云 TTS 词级边界），
     * 刚起播尚未收到边界时先露 1 字避免整行空白；暂停时保持当前位置。
     */
    fun revealTarget(
        everPlayed: Boolean,
        completed: Boolean,
        playing: Boolean,
        spoken: Int,
        totalLength: Int
    ): Int {
        if (totalLength <= 0) return 0
        return when {
            !everPlayed || completed -> totalLength
            spoken > 0 -> spoken.coerceIn(0, totalLength)
            playing -> 1.coerceAtMost(totalLength)
            else -> 0
        }
    }
}
