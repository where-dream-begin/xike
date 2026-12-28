package com.tomato.clock.domain.analyze

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int

/** 分学科总结条目（000 §4.2 study_reports.subjectSummaries 的数组元素） */
data class SubjectSummary(
    val subject: String,
    val todoCompleted: Int,      // 该学科当日完成待办数
    val focusMinutes: Int,       // 该学科当日专注分钟
    val cardsReviewed: Int,      // 该学科当日复习卡数
    val photosTaken: Int,        // 该学科当日拍照数
    val text: String             // ≤100 字的学科总结
)

/** 全天事实快照（生成器输入） */
data class DayFacts(
    val date: String,                        // yyyy-MM-dd
    val todoCompleted: Int,
    val focusMinutes: Int,
    val cardsReviewed: Int,
    val photosTaken: Int,
    val subjects: List<SubjectFacts>,
    /** 0.4.23：预算联动——当日支出（分）、本月已用（分，null=无预算数据）、月度限额（分，null=未设限额） */
    val budgetTodayExpenseCents: Long = 0L,
    val budgetMonthExpenseCents: Long? = null,
    val budgetMonthLimitCents: Long? = null
)

data class SubjectFacts(
    val subject: String,
    val todoCompleted: Int,
    val focusMinutes: Int,
    val cardsReviewed: Int,
    val photosTaken: Int
)

object SummaryMerger {

    private val json = Json { ignoreUnknownKeys = true }

    /** 幂等合并（000 §4.5）：新数组的 subject 覆盖旧数组同 subject 条目，其余保留；输出按 subject 升序 */
    fun mergeSubjectSummaries(oldJson: String, newItems: List<SubjectSummary>): String {
        val old = parseOld(oldJson)
        val map = LinkedHashMap<String, SubjectSummary>()
        old.forEach { map[it.subject] = it }
        newItems.forEach { map[it.subject] = it }   // 同 subject 覆盖 = 幂等
        val merged = map.values.sortedBy { it.subject }
        return buildJsonArray {
            merged.forEach { s ->
                add(buildJsonObject {
                    put("subject", s.subject)
                    put("todoCompleted", s.todoCompleted)
                    put("focusMinutes", s.focusMinutes)
                    put("cardsReviewed", s.cardsReviewed)
                    put("photosTaken", s.photosTaken)
                    put("text", s.text)
                })
            }
        }.toString()
    }

    fun parseOld(oldJson: String): List<SubjectSummary> = try {
        val array = json.parseToJsonElement(oldJson.ifBlank { "[]" }).jsonArray
        array.mapNotNull { el ->
            val o = el.jsonObject
            val subject = o["subject"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            SubjectSummary(
                subject = subject,
                todoCompleted = o["todoCompleted"]?.jsonPrimitive?.int ?: 0,
                focusMinutes = o["focusMinutes"]?.jsonPrimitive?.int ?: 0,
                cardsReviewed = o["cardsReviewed"]?.jsonPrimitive?.int ?: 0,
                photosTaken = o["photosTaken"]?.jsonPrimitive?.int ?: 0,
                text = o["text"]?.jsonPrimitive?.contentOrNull ?: ""
            )
        }
    } catch (e: Exception) { emptyList() }
}
