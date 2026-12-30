package com.tomato.clock.domain.lecture

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 0.4.55：讲题结构化输出 JSON Schema 与 Schema 校验。
 *
 *  - schema 作为 response_format=json_schema 的约束提示给支持的模型（不支持时由 AiClient 自动降级 json_object）；
 *  - 解析/修复成功之后仍必须调用 validateXxx 做字段级校验，缺字段或类型不对就把具体问题交给下一轮反馈重试，
 *    绝不因为「能 parse」就直接放行。
 */
internal object LectureJsonSchemas {

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.strList(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()

    private fun str() = JsonObject(mapOf("type" to JsonPrimitive("string")))
    private fun num() = JsonObject(mapOf("type" to JsonPrimitive("number")))
    private fun bool() = JsonObject(mapOf("type" to JsonPrimitive("boolean")))
    private fun objAny() = JsonObject(mapOf("type" to JsonPrimitive("object")))
    private fun arrayOf(items: JsonObject) =
        JsonObject(mapOf("type" to JsonPrimitive("array"), "items" to items))

    private fun obj(props: Map<String, JsonObject>, required: List<String> = emptyList()) = JsonObject(
        buildMap {
            put("type", JsonPrimitive("object"))
            put("properties", JsonObject(props))
            if (required.isNotEmpty()) put("required", JsonArray(required.map { JsonPrimitive(it) }))
        }
    )

    private fun markSchema() = obj(
        mapOf("style" to str(), "text" to str(), "note" to str(), "target" to str()),
        listOf("style", "text")
    )

    private fun cueSchema() = obj(
        mapOf(
            "say" to str(),
            "ops" to arrayOf(objAny()),
            "focus" to arrayOf(str()),
            "board" to str(),
            "marks" to arrayOf(markSchema())
        ),
        listOf("say")
    )

    private fun stepSchema() = obj(
        mapOf(
            "title" to str(),
            "narration" to str(),
            "board" to str(),
            "formula" to str(),
            "estimatedSeconds" to num(),
            "keyPoint" to str(),
            "cues" to arrayOf(cueSchema()),
            "params" to arrayOf(objAny()),
            "visual" to objAny()
        ),
        listOf("title", "narration")
    )

    private fun approachSchema() = obj(
        mapOf(
            "name" to str(),
            "idea" to str(),
            "keySteps" to arrayOf(str()),
            "caution" to str()
        ),
        listOf("name", "idea")
    )

    /** 题目重写 + 独立求解 */
    val normalize: JsonObject = obj(
        mapOf(
            "title" to str(),
            "subject" to str(),
            "normalizedText" to str(),
            "knowledgePoints" to arrayOf(str()),
            "answer" to str(),
            "keyMethod" to str(),
            "difficulty" to str(),
            "approaches" to arrayOf(approachSchema())
        ),
        listOf("normalizedText")
    )

    /** 0.4.59：只出整课大纲（步骤标题 + 一句话要点），单次输出短、首屏快 */
    val outlineOnly: JsonObject = obj(
        mapOf(
            "title" to str(),
            "outline" to arrayOf(
                obj(
                    mapOf(
                        "title" to str(),
                        "seconds" to num(),
                        "estimatedSeconds" to num(),
                        "keyPoint" to str()
                    ),
                    listOf("title")
                )
            )
        ),
        listOf("title", "outline")
    )

    /** 0.4.59：只写第 1 步分镜（连同共用 scene 与课堂配套题） */
    val stepOne: JsonObject = obj(
        mapOf(
            "steps" to arrayOf(stepSchema()),
            "scene" to objAny(),
            "quickChecks" to arrayOf(objAny()),
            "variant" to objAny(),
            "warmups" to arrayOf(objAny()),
            "teachBack" to objAny()
        ),
        listOf("steps")
    )

    /** 备课首段：整课大纲 + 前 3 步分镜 */
    val prepare: JsonObject = obj(
        mapOf(
            "title" to str(),
            "outline" to arrayOf(
                obj(mapOf("title" to str(), "seconds" to num(), "estimatedSeconds" to num()), listOf("title"))
            ),
            "steps" to arrayOf(stepSchema()),
            "scene" to objAny(),
            "quickChecks" to arrayOf(objAny()),
            "variant" to objAny(),
            "warmups" to arrayOf(objAny()),
            "teachBack" to objAny()
        ),
        listOf("title", "outline", "steps")
    )

    /** 续写下一段分镜 */
    val continuation: JsonObject = obj(
        mapOf("steps" to arrayOf(stepSchema())),
        listOf("steps")
    )

    /** 追问 / 没听懂 */
    val followUp: JsonObject = obj(
        mapOf("say" to str(), "board" to str()),
        listOf("say")
    )

    /** 变式题 */
    val variant: JsonObject = obj(
        mapOf("question" to str(), "answer" to str(), "hint" to str(), "explanation" to str()),
        listOf("question", "answer", "hint")
    )

    /** 「换我来讲」单步判定 */
    val teachBackJudge: JsonObject = obj(
        mapOf("ok" to bool(), "reply" to str()),
        listOf("ok", "reply")
    )

    /** 「换我来讲」个人讲解整理 */
    val teachBackCompose: JsonObject = obj(
        mapOf("paragraphs" to arrayOf(str())),
        listOf("paragraphs")
    )

    // ---------------- schema 校验（解析/修复后的第二道闸门） ----------------

    fun validateNormalize(obj: JsonObject): List<String> = buildList {
        if (obj.str("normalizedText").isBlank()) add("缺少非空字段 normalizedText（完整规范的题干）")
        val approaches = obj["approaches"]
        if (approaches != null) {
            if (approaches !is JsonArray) {
                add("approaches 必须是数组")
            } else {
                approaches.forEachIndexed { i, el ->
                    val o = el as? JsonObject
                    if (o == null) add("approaches[$i] 必须是对象")
                    else if (o.str("name").isBlank() && o.str("idea").isBlank()) {
                        add("approaches[$i] 缺少 name 或 idea")
                    }
                }
            }
        }
    }

    /** 0.4.59：大纲阶段校验——至少 3 步，每步标题非空且不能重复 */
    fun validateOutline(obj: JsonObject): List<String> = buildList {
        val arr = obj["outline"] as? JsonArray
        if (arr == null) {
            add("缺少 outline 数组（至少 3 步课程大纲）")
            return@buildList
        }
        val titles = arr.mapNotNull { (it as? JsonObject)?.let { o -> o.str("title").trim().takeIf { t -> t.isNotEmpty() } } }
        if (titles.size < 3) add("outline 有效步骤不足 3 条（当前 ${titles.size} 条），每项必须有非空 title")
        if (titles.isNotEmpty() && titles.distinct().size != titles.size) add("outline 步骤标题存在重复")
    }

    /** 0.4.59：单步分镜校验（第 1 步或预取段） */
    fun validateSingleStep(obj: JsonObject): List<String> = validateSteps(obj, minSteps = 1)

    fun validatePrepare(obj: JsonObject, minSteps: Int = 3): List<String> = buildList {
        addAll(validateSteps(obj, minSteps))
        val outline = obj["outline"]
        if (outline != null && outline !is JsonArray) add("outline 必须是数组")
    }

    fun validateSteps(obj: JsonObject, minSteps: Int): List<String> = buildList {
        val arr = obj["steps"] as? JsonArray
        if (arr == null) {
            add("缺少 steps 数组（至少 $minSteps 步完整分镜）")
            return@buildList
        }
        val valid = arr.count { e ->
            val o = e as? JsonObject ?: return@count false
            o.str("title").isNotBlank() && o.str("narration").isNotBlank()
        }
        if (valid < minSteps) {
            add("steps 有效步骤不足 $minSteps 步（当前 $valid 步），每步 title、narration 都不能为空")
        }
        arr.forEachIndexed { i, el ->
            val o = el as? JsonObject
            if (o == null) {
                add("steps[$i] 必须是对象")
            } else {
                if (o.str("title").isBlank()) add("steps[$i] 缺少非空 title")
                if (o.str("narration").isBlank()) add("steps[$i] 缺少非空 narration")
            }
        }
    }

    fun validateFollowUp(obj: JsonObject): List<String> = buildList {
        if (obj.str("say").isBlank()) add("缺少非空字段 say（口头回答 60–140 字口语中文）")
    }

    fun validateVariant(obj: JsonObject): List<String> = buildList {
        if (obj.str("question").isBlank()) add("缺少非空字段 question（完整可独立作答的变式题）")
        if (obj.str("answer").isBlank()) add("缺少非空字段 answer（变式题答案）")
        if (obj.str("hint").isBlank()) add("缺少非空字段 hint（一句话思路提示）")
    }

    fun validateTeachBackJudge(obj: JsonObject): List<String> = buildList {
        if (obj["ok"] == null) add("缺少布尔字段 ok")
        if (obj.str("reply").isBlank()) add("缺少非空字段 reply")
    }

    fun validateTeachBackCompose(obj: JsonObject): List<String> = buildList {
        val paragraphs = obj.strList("paragraphs").map { it.trim() }.filter { it.isNotEmpty() }
        if (paragraphs.isEmpty()) add("缺少非空 paragraphs 数组（3–6 段个人讲解）")
    }
}
