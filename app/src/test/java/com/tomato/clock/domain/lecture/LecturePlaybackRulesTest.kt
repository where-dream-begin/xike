package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.4.29：讲题播放状态机与渐进字幕露出规则。 */
class LecturePlaybackRulesTest {

    @Test
    fun mapsPlaybackFlagsToExplicitPhases() {
        assertEquals(LecturePlaybackPhase.IDLE, LecturePlaybackRules.phase(false, true, false, false))
        assertEquals(
            LecturePlaybackPhase.COMPLETED,
            LecturePlaybackRules.phase(true, false, false, true)
        )
        // 听最后一句但后台还在写下一段：显示「正在生成下一段」而不是空白等待
        assertEquals(
            LecturePlaybackPhase.THINKING,
            LecturePlaybackRules.phase(true, true, true, false)
        )
        assertEquals(LecturePlaybackPhase.SPEAKING, LecturePlaybackRules.phase(true, true, false, false))
        assertEquals(LecturePlaybackPhase.PAUSED, LecturePlaybackRules.phase(true, false, false, false))
    }

    @Test
    fun boardTailWaitsForRemainingStepsBeforeSummary() {
        // 还在讲已生成步骤
        assertEquals(LecturePlaybackRules.BoardTail(), LecturePlaybackRules.boardTail(1, 3, generationComplete = false))
        // 讲到已生成内容末尾、后续分镜仍在生成：停在「正在思考」，不提前出课堂小结
        assertEquals(
            LecturePlaybackRules.BoardTail(waitingForMore = true),
            LecturePlaybackRules.boardTail(3, 3, generationComplete = false)
        )
        // 全部分镜完成才出课堂小结
        assertEquals(
            LecturePlaybackRules.BoardTail(finished = true),
            LecturePlaybackRules.boardTail(3, 3, generationComplete = true)
        )
        // 续写中断：显示继续生成入口，也不出小结
        assertEquals(
            LecturePlaybackRules.BoardTail(interrupted = true),
            LecturePlaybackRules.boardTail(3, 3, false, "续写失败")
        )
        // 示例课按已完成处理
        assertEquals(
            LecturePlaybackRules.BoardTail(finished = true),
            LecturePlaybackRules.boardTail(3, 3, false, null, demo = true)
        )
        // 没有板书行时不误判
        assertEquals(LecturePlaybackRules.BoardTail(), LecturePlaybackRules.boardTail(0, 0, false))
    }

    @Test
    fun revealTargetRewritesProgressiveSubtitleWithoutBlankFrames() {
        // 未开始直接显示全文（标题/预览用）
        assertEquals(10, LecturePlaybackRules.revealTarget(false, false, true, 0, 10))
        // 云 TTS 刚起播、词边界未回来：至少露 1 字
        assertEquals(1, LecturePlaybackRules.revealTarget(true, false, true, 0, 10))
        // 朗读中按已念字数露出
        assertEquals(4, LecturePlaybackRules.revealTarget(true, false, true, 4, 10))
        // 暂停时保持当前位置（不回退成 0）
        assertEquals(4, LecturePlaybackRules.revealTarget(true, false, false, 4, 10))
        // 已完成显示全文
        assertEquals(10, LecturePlaybackRules.revealTarget(true, true, false, 10, 10))
        // 越界保护
        assertEquals(10, LecturePlaybackRules.revealTarget(true, false, true, 99, 10))
        assertEquals(0, LecturePlaybackRules.revealTarget(true, false, true, 0, 0))
    }
}
