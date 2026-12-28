package com.tomato.clock.domain.state

/** 022 §3.5 A6 被动触发检测器（纯函数、不弹窗） */
object PassiveTriggerDetector {
    private val WEAK_EXPRESSIONS = listOf("不会", "太难", "看不懂", "听不懂")

    const val REASON_TOO_FINE = "颗粒度过大"
    const val REASON_TOO_HARD = "难度过高"

    /** recentFocus: 该待办近次会话 actual/planned 分钟对；recentChatTexts: 该待办对话近 10 条正文 */
    fun shouldSuggestSplit(
        recentFocus: List<Pair<Int, Int>>,
        recentChatTexts: List<String>
    ): Pair<Boolean, String> {
        val tail = recentFocus.takeLast(2)
        if (tail.size >= 2 && tail.all { (actual, planned) -> planned > 0 && actual * 100 / planned < 60 }) {
            return true to REASON_TOO_FINE
        }
        val weak = recentChatTexts.takeLast(10).count { text ->
            WEAK_EXPRESSIONS.any { text.contains(it) }
        }
        if (weak >= 3) return true to REASON_TOO_HARD
        return false to ""
    }
}