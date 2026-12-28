package com.tomato.clock.domain.workspace

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatResponse
import com.tomato.clock.data.db.WorkspaceDocEntity
import com.tomato.clock.data.repository.SubjectNames
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubjectOrganizerTest {
    private fun doc(id: Long, title: String, content: String = "正文") = WorkspaceDocEntity(
        id = id, kind = "upload", subject = "", title = title, content = content,
        createdAt = 1L, updatedAt = 1L
    )

    @Test
    fun parsesOnlyValidIdsAndCanonicalizesExistingSubjects() {
        val obj = Json.parseToJsonElement(
            """{"assignments":[{"id":1,"subject":" 数学 "},{"id":999,"subject":"物理"},{"id":2,"subject":"英语"},{"id":3,"subject":""},{"id":4,"subject":"未分学科"}]}"""
        ).jsonObject
        val got = SubjectOrganizer.parseAssignments(obj, validIds = setOf(1L, 2L, 3L, 4L), existingSubjects = listOf("数学", "English"))
        assertEquals(listOf(SubjectAssignment(1L, "数学"), SubjectAssignment(2L, "英语")), got)
    }

    @Test
    fun parsesFencedAndExplainedJsonResponse() {
        val obj = SubjectOrganizer.extractJsonObject("下面是结果：\n```json\n{\"assignments\":[{\"id\":7,\"subject\":\"物理\"}]}\n```\n完成")
        assertEquals("物理", obj?.get("assignments")?.let { SubjectOrganizer.parseAssignments(obj, setOf(7L), emptyList()).firstOrNull()?.subject })
        assertNull(SubjectOrganizer.extractJsonObject("没有 JSON"))
    }

    @Test
    fun namesAreTrimmedValidatedAndCannotClobberInbox() {
        assertEquals("高等 数学", SubjectNames.clean("  高等\u3000数学  "))
        assertNull(SubjectNames.validate("数学"))
        assertEquals("学科名不能为空", SubjectNames.validate("  "))
        assertEquals("「未分学科」是系统分组，不能用作自定义学科名", SubjectNames.validate(SubjectNames.UNASSIGNED))
        assertTrue(SubjectNames.validate("x".repeat(SubjectNames.MAX_LENGTH + 1)) != null)
    }

    @Test
    fun organizerReadsDocumentContentAndProposesAssignments() = runBlocking {
        val ai = object : AiClient {
            var seen = ""
            override suspend fun isConfigured() = true
            override suspend fun complete(request: ChatRequest) = AiResult.Failure.Disabled
            override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> {
                seen = request.messages.joinToString { (it.content as? com.tomato.clock.ai.ChatContent.Text)?.text.orEmpty() }
                return AiResult.Success(Json.parseToJsonElement("{\"assignments\":[{\"id\":5,\"subject\":\"物理\"}]}").jsonObject)
            }
        }
        val plan = SubjectOrganizer(ai).plan(
            listOf(doc(5L, "牛顿第二定律", "加速度与合外力的关系")),
            listOf("数学")
        )
        assertTrue(plan.isSuccess)
        assertEquals(listOf(SubjectAssignment(5L, "物理")), plan.assignments)
        assertTrue(ai.seen.contains("牛顿第二定律"))
        assertTrue(ai.seen.contains("加速度与合外力的关系"))
    }

    @Test
    fun organizerKeepsGoodAssignmentsWhenAnotherBatchFails() = runBlocking {
        var call = 0
        val ai = object : AiClient {
            override suspend fun isConfigured() = true
            override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> = AiResult.Failure.Disabled
            override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> {
                call++
                if (call == 1) throw IllegalStateException("网络断开")
                return AiResult.Success(Json.parseToJsonElement("{\"assignments\":[{\"id\":11,\"subject\":\"历史\"}]}").jsonObject)
            }
        }
        val docs = (1L..11L).map { doc(it, "资料$it") }
        val plan = SubjectOrganizer(ai).plan(docs, emptyList())
        assertEquals(2, call)
        assertEquals(listOf(SubjectAssignment(11L, "历史")), plan.assignments)
        assertEquals(1, plan.errors.size)
        assertFalse(plan.isSuccess)
    }
}
