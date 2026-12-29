package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.35：个人本地知识库检索打分。 */
class PersonalKnowledgeTest {

    private val items = listOf(
        PersonalKnowledgeItem(1, "数学", "二次函数求最值：f(x)=x^2-4x+3 在区间上的最值", "先配方看顶点，再比较端点"),
        PersonalKnowledgeItem(2, "英语", "现在完成时结构", "have/has + 过去分词"),
        PersonalKnowledgeItem(3, "数学", "解一元二次方程 x^2-5x+6=0", "因式分解 (x-2)(x-3)=0"),
        PersonalKnowledgeItem(4, "物理", "牛顿第二定律应用题", "F=ma 先受力分析")
    )

    @Test
    fun ranksRelevantCardsAboveUnrelatedOnes() {
        val hits = PersonalRagRules.rank(
            query = "已知二次函数 f(x)=x^2-4x+3，求在 [0,3] 上的最值",
            knowledgePoints = listOf("二次函数", "最值"),
            subject = "数学",
            items = items
        )
        assertTrue(hits.isNotEmpty())
        assertEquals(1L, hits.first().item.id)
        assertTrue(hits.none { it.item.id == 2L })
        assertTrue(hits.none { it.item.id == 4L })
    }

    @Test
    fun respectsLimitAndThreshold() {
        val hits = PersonalRagRules.rank(
            query = "x^2-5x+6=0 怎么解",
            knowledgePoints = emptyList(),
            subject = "数学",
            items = items,
            limit = 1
        )
        assertEquals(1, hits.size)
        assertTrue(PersonalRagRules.rank("今天天气不错", emptyList(), "", items).isEmpty())
    }

    @Test
    fun formatIncludesIndexSubjectAndExcerpt() {
        val text = PersonalRagRules.format(
            listOf(PersonalKnowledgeHit(items.first(), 9))
        )
        assertTrue(text.contains("[1]（数学）"))
        assertTrue(text.contains("二次函数"))
        assertEquals("", PersonalRagRules.format(emptyList()))
    }
}
