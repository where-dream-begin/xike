package com.tomato.clock.domain.recommend

import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.domain.state.PerformanceStateJson
import com.tomato.clock.domain.state.UserStateJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationEngineTest {

    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun todo(
        id: Long,
        title: String,
        subject: String = "",
        priority: Int = 2,
        estimatedMinutes: Int = 25,
        status: Int = 0,
        createdAt: Long = now,
        completedAt: Long? = null
    ) = TodoEntity(
        id = id, title = title, subject = subject, detail = "", priority = priority,
        estimatedMinutes = estimatedMinutes, startTime = null, status = status,
        aiGenerated = false, sortWeight = 0.0, createdAt = createdAt, updatedAt = createdAt,
        completedAt = completedAt
    )

    private val weakJson = UserStateJson.empty()
        .copy(performance = PerformanceStateJson(weakPoints = listOf("英语"))).toJson()

    // 1) 仅 status==0 的待办进入候选
    @Test
    fun candidates_onlyOpenTodos() {
        val todos = listOf(
            todo(1, "待办"), todo(2, "已完成", status = 2, completedAt = now - day),
            todo(3, "已取消", status = 3), todo(4, "已过期", status = 4),
            todo(5, "进行中", status = 1)
        )
        val out = RecommendationEngine.candidates(todos, null, emptyMap(), now)
        assertEquals(listOf(1L), out.map { it.todoId })
    }

    // 2) 逾期优先于高优先级
    @Test
    fun candidates_overdueOutranksHighPriority() {
        val overdue = todo(1, "逾期", priority = 3)
        val high = todo(2, "高优先", priority = 1)
        val out = RecommendationEngine.candidates(listOf(high, overdue), null, mapOf(1L to now - 2 * day), now)
        assertEquals(listOf(1L, 2L), out.map { it.todoId })
        assertTrue(out[0].score > out[1].score)
        assertTrue(out[0].reason.contains("已超目标截止 2 天"))
    }

    // 3) 临近截止（≤2 天）优先于高优先级
    @Test
    fun candidates_dueSoonOutranksHighPriority() {
        val soon = todo(1, "临近", priority = 3)
        val high = todo(2, "高优先", priority = 1)
        val out = RecommendationEngine.candidates(listOf(high, soon), null, mapOf(1L to now + day), now)
        assertEquals(listOf(1L, 2L), out.map { it.todoId })
        assertTrue(out[0].reason.contains("距目标截止还有 1 天"))
    }

    // 4) 薄弱点匹配（subject 或标题）提权；无效画像/空画像不影响
    @Test
    fun candidates_weakPointMatchBoosts() {
        val match = todo(1, "背单词", subject = "英语")
        val plain = todo(2, "整理房间")
        val out = RecommendationEngine.candidates(listOf(plain, match), weakJson, emptyMap(), now)
        assertEquals(listOf(1L, 2L), out.map { it.todoId })
        assertTrue(out[0].reason.contains("薄弱点「英语」"))
        assertTrue(out[0].score > out[1].score)
        // 不匹配的 weak 词不产生加分
        val other = RecommendationEngine.candidates(listOf(plain), weakJson, emptyMap(), now)
        assertEquals(0, other[0].score)
    }

    // 5) 近 7 日已完成同名待办降权（避免刚做完立刻又推荐）
    @Test
    fun candidates_recentDoneSameTitlePenalized() {
        val todos = listOf(
            todo(1, "背单词", createdAt = now, completedAt = null),
            todo(2, "背单词", status = 2, completedAt = now - day),
            todo(3, "读书", createdAt = now)
        )
        val out = RecommendationEngine.candidates(todos, null, emptyMap(), now)
        assertEquals(listOf(3L, 1L), out.map { it.todoId })
        assertEquals(-40, out[1].score)
    }

    // 6) 超过 7 日的历史完成不再降权
    @Test
    fun candidates_oldCompletionNotPenalized() {
        val todos = listOf(
            todo(1, "背单词"),
            todo(2, "背单词", status = 2, completedAt = now - 8 * day)
        )
        val out = RecommendationEngine.candidates(todos, null, emptyMap(), now)
        assertEquals(0, out[0].score)
    }

    // 7) 同分时创建早者优先，再按 id 升序
    @Test
    fun candidates_tieBreakEarlierCreatedThenId() {
        val todos = listOf(
            todo(10, "新"), todo(11, "早A", createdAt = now - 3 * day),
            todo(9, "早B", createdAt = now - 3 * day), todo(12, "中", createdAt = now - day)
        )
        val out = RecommendationEngine.candidates(todos, null, emptyMap(), now)
        assertEquals(listOf(9L, 11L, 12L, 10L), out.map { it.todoId })
    }

    // 8) stateJson 为 null 或损坏时退化为纯规则，不抛异常
    @Test
    fun candidates_nullOrInvalidStateJsonFallsBackToRules() {
        val todos = listOf(todo(1, "背单词", subject = "英语"))
        val a = RecommendationEngine.candidates(todos, null, emptyMap(), now)
        val b = RecommendationEngine.candidates(todos, "{not json", emptyMap(), now)
        assertEquals(1, a.size)
        assertEquals(a[0].score, b[0].score)
        assertEquals("「英语」待办已就绪，适合现在专注", a[0].reason)
        assertEquals("待办已就绪，适合现在专注", RecommendationEngine.reasonFor(todo(9, "无科目"), null, null, now))
    }

    // 9) 输出始终按 score 降序、候选不丢失
    @Test
    fun candidates_sortedDescendingAndComplete() {
        val todos = listOf(
            todo(1, "普通"),
            todo(2, "高优先", priority = 1),
            todo(3, "逾期", priority = 3),
            todo(4, "薄弱", subject = "英语")
        )
        val out = RecommendationEngine.candidates(todos, weakJson, mapOf(3L to now - day), now)
        assertEquals(4, out.size)
        assertEquals(listOf(3L, 2L, 4L, 1L), out.map { it.todoId })
        assertEquals(out.map { it.score }, out.map { it.score }.sortedDescending())
    }

    // 10) reasonFor：高优先级 / 中性 / 多处理由拼接
    @Test
    fun reasonFor_coversPriorityAndCombinations() {
        val high = todo(1, "高优先", priority = 1)
        assertTrue(RecommendationEngine.reasonFor(high, null, null, now).contains("高优先级"))
        val combo = RecommendationEngine.reasonFor(
            todo(2, "背单词", subject = "英语", priority = 1), weakJson, now - day, now
        )
        assertTrue(combo.contains("已超目标截止"))
        assertTrue(combo.contains("薄弱点「英语」"))
        assertTrue(combo.contains("高优先级"))
        val subjectOnly = RecommendationEngine.reasonFor(
            todo(3, "作业", subject = "数学"), null, null, now
        )
        assertTrue(subjectOnly.contains("「数学」"))
        assertFalse(subjectOnly.contains("薄弱点"))
    }

    // 11) 候选推荐数据字段原样透传 + 临期边界 2 天窗口
    @Test
    fun candidates_fieldsAndTwoDayBoundary() {
        val justInside = todo(1, "刚好 2 天", estimatedMinutes = 40)
        val justOutside = todo(2, "超过 2 天", priority = 1)
        val out = RecommendationEngine.candidates(
            listOf(justOutside, justInside), null,
            mapOf(1L to now + 2 * day, 2L to now + 2 * day + 60_000L), now
        )
        assertEquals(listOf(1L, 2L), out.map { it.todoId })
        assertEquals("刚好 2 天", out[0].title)
        assertEquals(40, out[0].estimatedMinutes)
        // 超出 2 天窗口的截止不进入理由，只剩高优先级
        assertEquals("高优先级，优先处理", out[1].reason)
        assertTrue(out[0].reason.contains("距目标截止还有 2 天"))
    }

    // 12) 无待办返回空列表（首页回退自由番茄的判断依据）
    @Test
    fun candidates_emptyWhenNoTodos() {
        assertTrue(RecommendationEngine.candidates(emptyList(), weakJson, emptyMap(), now).isEmpty())
        assertTrue(RecommendationEngine.candidates(
            listOf(todo(1, "完成了", status = 2, completedAt = now)), weakJson, emptyMap(), now
        ).isEmpty())
    }
}
