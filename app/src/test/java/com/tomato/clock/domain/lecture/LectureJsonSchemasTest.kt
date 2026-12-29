package com.tomato.clock.domain.lecture

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertTrue
import org.junit.Test

class LectureJsonSchemasTest {

    private fun obj(raw: String) = Json.parseToJsonElement(raw).jsonObject

    @Test
    fun normalizeValidationCatchesMissingFields() {
        val issues = LectureJsonSchemas.validateNormalize(obj("""{"title":"t"}"""))
        assertTrue(issues.any { it.contains("normalizedText") })
        // approaches 可选（旧模型/简化输出不强制），但给出时必须是对象数组
        assertTrue(LectureJsonSchemas.validateNormalize(obj("""{"normalizedText":"x=1"}""")).isEmpty())
        val badApproach = LectureJsonSchemas.validateNormalize(
            obj("""{"normalizedText":"x=1","approaches":[{"name":"","idea":""}]}""")
        )
        assertTrue(badApproach.any { it.contains("approaches[0]") })
        assertTrue(LectureJsonSchemas.validateNormalize(
            obj("""{"normalizedText":"x=1","approaches":[{"name":"代入","idea":"直接代入"}]}""")
        ).isEmpty())
    }

    @Test
    fun stepsValidationReportsMissingTitleAndNarration() {
        val issues = LectureJsonSchemas.validateSteps(
            obj("""{"steps":[{"title":"","narration":"n"},{"title":"t","narration":""}]}"""),
            minSteps = 3
        )
        assertTrue(issues.any { it.contains("steps[0] 缺少非空 title") })
        assertTrue(issues.any { it.contains("steps[1] 缺少非空 narration") })
        assertTrue(issues.any { it.contains("有效步骤不足 3 步") })
        assertTrue(LectureJsonSchemas.validateSteps(
            obj("""{"steps":[{"title":"读题","narration":"先看条件"}]}"""),
            minSteps = 1
        ).isEmpty())
    }

    @Test
    fun schemasDeclareObjectTypeAndRequired() {
        assertTrue(LectureJsonSchemas.prepare.toString().contains("\"steps\""))
        assertTrue(LectureJsonSchemas.normalize.toString().contains("\"required\""))
        assertTrue(LectureJsonSchemas.followUp.toString().contains("\"say\""))
    }
}
