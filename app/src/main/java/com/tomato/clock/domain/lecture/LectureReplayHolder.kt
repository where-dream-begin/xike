package com.tomato.clock.domain.lecture

/** 0.4.7：讲题「再听一次」的临时传递槽——Chat 消息快照解码后的 Lesson，交给 lecture 路由立即消费。 */
object LectureReplayHolder {
    @Volatile var pending: LectureLesson? = null
}
