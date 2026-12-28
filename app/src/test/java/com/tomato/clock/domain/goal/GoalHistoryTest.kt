package com.tomato.clock.domain.goal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-27：历史能力时效衰减与相关性过滤 */
class GoalHistoryTest {

    private val now = 1_800_000_000_000L
    private val day = GoalHistory.DAY_MS

    private fun item(title: String, subject: String, daysAgo: Long) = GoalHistory.Item(
        title = title, subject = subject, minutes = 30, completedAt = now - daysAgo * day
    )

    @Test
    fun recencyWeight_threeTiers() {
        assertEquals(1.0, GoalHistory.recencyWeight(3), 0.001)
        assertEquals(0.7, GoalHistory.recencyWeight(20), 0.001)
        assertEquals(0.3, GoalHistory.recencyWeight(120), 0.001)
    }

    @Test
    fun summarize_weightsRecentMoreThanOld() {
        val s = GoalHistory.summarize(
            "通过英语六级", "",
            listOf(item("背单词", "英语", 2), item("听力练习", "英语", 20), item("旧笔记", "数学", 200)),
            now
        )
        assertEquals(2.0, s.weight, 0.001)
        assertEquals(2, s.relevantCount)
        assertTrue(s.text.contains("参考权重已下调").not())
    }

    @Test
    fun summarize_oldDataMarkedStale() {
        val s = GoalHistory.summarize(
            "学习 Kotlin", "", listOf(item("旧待办", "编程", 120), item("旧复习", "编程", 90)), now
        )
        assertEquals(0.6, s.weight, 0.001)
        assertTrue(s.stale)
        assertTrue(s.text.contains("参考权重已下调"))
    }

    @Test
    fun summarize_noRelevantWhenSubjectsUnrelated() {
        val s = GoalHistory.summarize(
            "通过英语六级", "",
            listOf(item("线性代数", "数学", 1), item("概率论", "数学", 3)), now
        )
        assertEquals(0, s.relevantCount)
        assertTrue(s.text.contains("未找到与当前目标明显相关的记录"))
    }
}
