package com.tomato.clock.domain.lecture

import com.tomato.clock.data.repository.ReviewCardRepository

/** 0.4.35：个人知识库条目（来自错题本 / 复习卡片）。 */
data class PersonalKnowledgeItem(
    val id: Long = 0L,
    val subject: String = "",
    val front: String = "",
    val back: String = ""
)

data class PersonalKnowledgeHit(val item: PersonalKnowledgeItem, val score: Int)

/**
 * 0.4.35：个人本地知识库检索纯规则。
 * 不联网、不引入向量库：用中文二元组 + 英文/数字词 + 知识点原词命中 + 学科加权打分。
 */
object PersonalRagRules {

    private val ASCII_WORD = Regex("""[a-z0-9]{2,}""")

    fun tokens(text: String): Set<String> {
        val clean = text.lowercase()
        val out = HashSet<String>()
        ASCII_WORD.findAll(clean).forEach { out += it.value }
        val cjk = clean.filter { it.code in 0x4E00..0x9FFF }
        for (i in 0 until cjk.length - 1) out += cjk.substring(i, i + 2)
        return out
    }

    fun score(queryTokens: Set<String>, knowledgePoints: List<String>, subject: String, item: PersonalKnowledgeItem): Int {
        val text = (item.front + " " + item.back).lowercase()
        val itemTokens = tokens(text)
        var s = (queryTokens intersect itemTokens).size
        if (knowledgePoints.isNotEmpty()) {
            s += knowledgePoints.count { kp ->
                val k = kp.trim().lowercase()
                k.length >= 2 && text.contains(k)
            } * 3
        }
        val a = subject.trim().lowercase()
        val b = item.subject.trim().lowercase()
        if (a.isNotEmpty() && b.isNotEmpty() && (a.contains(b) || b.contains(a))) s += 2
        if (item.front.isBlank()) s = 0
        return s
    }

    fun rank(
        query: String,
        knowledgePoints: List<String>,
        subject: String,
        items: List<PersonalKnowledgeItem>,
        limit: Int = 3,
        minScore: Int = 3
    ): List<PersonalKnowledgeHit> {
        val qTokens = tokens(query)
        if (qTokens.isEmpty()) return emptyList()
        return items
            .map { PersonalKnowledgeHit(it, score(qTokens, knowledgePoints, subject, it)) }
            .filter { it.score >= minScore }
            .sortedByDescending { it.score }
            .take(limit)
    }

    fun format(hits: List<PersonalKnowledgeHit>): String {
        if (hits.isEmpty()) return ""
        return hits.mapIndexed { i, h ->
            val subject = h.item.subject.ifBlank { "未分类" }
            "[${i + 1}]（$subject）问题：" + h.item.front.replace(Regex("\\s+"), " ").take(140) +
                "\n    笔记/答案：" + h.item.back.replace(Regex("\\s+"), " ").take(200)
        }.joinToString("\n")
    }
}

/** 从复习卡片仓库取学生历史错题/笔记，按题目相关性检索。 */
class PersonalKnowledgeBase(private val reviewCardRepository: ReviewCardRepository) {

    suspend fun retrieve(problem: LectureProblem, limit: Int = 3): List<PersonalKnowledgeHit> {
        val cards = runCatching { reviewCardRepository.getAll() }.getOrNull().orEmpty()
        val items = cards.map {
            PersonalKnowledgeItem(id = it.id, subject = it.subject, front = it.front, back = it.back)
        }
        return PersonalRagRules.rank(
            query = problem.normalizedText,
            knowledgePoints = problem.knowledgePoints,
            subject = problem.subject,
            items = items,
            limit = limit
        )
    }

    suspend fun retrieveText(problem: LectureProblem, limit: Int = 3): String =
        PersonalRagRules.format(retrieve(problem, limit))
}
