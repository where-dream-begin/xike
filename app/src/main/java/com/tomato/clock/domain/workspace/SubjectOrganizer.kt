package com.tomato.clock.domain.workspace

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.AiTaskProfile
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.ai.describe
import com.tomato.clock.data.db.WorkspaceDocEntity
import com.tomato.clock.data.repository.SubjectNames
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** 一次 AI 学科分诊给出的「文档 → 学科」决定。 */
data class SubjectAssignment(val docId: Long, val subject: String)

/** 分诊只做提议，写入由 ViewModel/Repository 执行，便于在写入前展示与单测。 */
data class SubjectPlan(
    val assignments: List<SubjectAssignment> = emptyList(),
    /** 某一批请求失败时的可读原因；其它批仍可继续产出方案。 */
    val errors: List<String> = emptyList()
) {
    val isSuccess: Boolean get() = errors.isEmpty() && assignments.isNotEmpty()
}

/**
 * 0.4.9 管家 AI 文件分诊：读取每份资料的标题、标签与正文开头，按真实内容选择最合适的学科。
 * 提示词要求优先复用已有学科，只有确实不合适才新建；不在本地用关键词拍脑袋。
 */
class SubjectOrganizer(private val aiClient: AiClient) {
    suspend fun plan(
        docs: List<WorkspaceDocEntity>,
        existingSubjects: List<String>
    ): SubjectPlan {
        if (docs.isEmpty()) return SubjectPlan()
        val validIds = docs.map { it.id }.toSet()
        val known = existingSubjects.map(SubjectNames::clean)
            .filter { it.isNotEmpty() && it != SubjectNames.UNASSIGNED }.distinct()
        val assignments = LinkedHashMap<Long, String>()
        val errors = ArrayList<String>()
        docs.chunked(BATCH_SIZE).forEachIndexed { index, batch ->
            try {
                val obj = requestBatch(batch, known)
                parseAssignments(obj, validIds, known).forEach { a -> assignments[a.docId] = a.subject }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Exception) {
                errors += "第 ${index + 1} 批资料分诊失败：${t.message?.takeIf { it.isNotBlank() } ?: "AI 返回格式异常"}"
            }
        }
        return SubjectPlan(assignments.map { SubjectAssignment(it.key, it.value) }, errors)
    }

    private suspend fun requestBatch(batch: List<WorkspaceDocEntity>, known: List<String>): JsonObject {
        val request = ChatRequest(
            messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text(buildPrompt(batch, known)))),
            jsonMode = true,
            temperature = 0.0,
            maxTokens = 1200,
            profile = AiTaskProfile.FAST
        )
        val first = aiClient.completeJsonObject(request)
        if (first is AiResult.Success) return first.data
        if (first is AiResult.Failure.Parse) {
            extractJsonObject(first.raw)?.let { return it }
        }
        // 部分兼容网关不支持 response_format，回退纯文本后自行抽取。
        val retry = aiClient.complete(request.copy(jsonMode = false))
        return when (retry) {
            is AiResult.Success -> extractJsonObject(retry.data.content)
                ?: throw IllegalStateException("AI 返回内容不是合法 JSON")
            is AiResult.Failure -> throw IllegalStateException(retry.describe())
        }
    }

    private fun buildPrompt(batch: List<WorkspaceDocEntity>, known: List<String>): String = buildString {
        appendLine("你是「习刻」的学习资料管家。请根据资料的真实内容为学生分配学科，不能只凭文件扩展名猜测。")
        appendLine("已有学科：" + known.joinToString("、").ifBlank { "（还没有，请新建合适的学科）" })
        appendLine("规则：")
        appendLine("1. 优先归入已有学科；只有内容确实不属于任何已有学科时，才提出一个新的学科名。")
        appendLine("2. 新学科名用 2–8 个字的常见学科称呼（如 数学、物理、英语、生物、历史、政治、地理、化学），不要带解释、标点或「学科」二字。")
        appendLine("3. 每份资料只能选一个最相关学科；不要把同一门课拆出多个名字，也不要使用「未分学科」。")
        appendLine("4. 只输出一个合法 JSON 对象，不要代码围栏或解释：{\"assignments\":[{\"id\":资料编号,\"subject\":\"学科名\"}]}")
        appendLine("需要归类的资料：")
        batch.forEach { d ->
            appendLine("--- 编号 ${d.id} | 标题：${d.title.take(160)} | 标签：${d.tags.take(160)} | 正文预览：")
            appendLine(d.content.replace(Regex("\\s+"), " ").take(1200))
        }
    }

    companion object {
        private const val BATCH_SIZE = 10
        private val json = Json { isLenient = true; ignoreUnknownKeys = true }

        /** 解析模型 JSON；过滤不属于本批的编号与不合法学科名，防止模型幻觉写入脏数据。 */
        fun parseAssignments(
            obj: JsonObject,
            validIds: Set<Long>,
            existingSubjects: List<String>
        ): List<SubjectAssignment> {
            val raw = (obj["assignments"] as? JsonArray)
                ?: (obj["items"] as? JsonArray)
                ?: (obj["results"] as? JsonArray)
                ?: return emptyList()
            val out = LinkedHashMap<Long, String>()
            raw.forEach { el ->
                val item = el as? JsonObject ?: return@forEach
                val id = when (val v = item["id"] ?: item["docId"] ?: item["doc_id"]) {
                    is JsonPrimitive -> v.longOrNull ?: v.contentOrNull?.trim()?.toLongOrNull()
                    else -> null
                } ?: return@forEach
                if (id !in validIds) return@forEach
                val proposed = (item["subject"] ?: item["category"] ?: item["学科"]) as? JsonPrimitive
                val cleaned = SubjectNames.clean(proposed?.contentOrNull.orEmpty())
                if (SubjectNames.validate(cleaned) != null) return@forEach
                val canonical = existingSubjects.firstOrNull { it.equals(cleaned, ignoreCase = true) } ?: cleaned
                out[id] = canonical
            }
            return out.map { SubjectAssignment(it.key, it.value) }
        }

        /** 容忍 ```json 围栏与前后说明，取最外层对象。 */
        fun extractJsonObject(raw: String): JsonObject? {
            val text = raw.trim()
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            return runCatching { json.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject }.getOrNull()
        }
    }
}
