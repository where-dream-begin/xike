package com.tomato.clock.ai

import com.tomato.clock.domain.lecture.LectureInput
import com.tomato.clock.domain.lecture.LecturePipeline
import com.tomato.clock.domain.lecture.LectureResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 0.4.61：AI 错误库——智能归类、同类去重、持久化与备课前提示注入。 */
class AiErrorLibraryTest {

    @Test
    fun classifiesValidationIssuesIntoStableTypes() {
        val issues = listOf(
            "outline 有效步骤不足 3 条（当前 1 条），每项必须有非空 title",
            "outline 步骤标题存在重复",
            "steps[0] 缺少非空 narration",
            "缺少 steps 数组（至少 3 步完整分镜）",
            "上一次输出无法解析为合法 JSON（truncated）"
        )
        val types = issues.mapNotNull { AiErrorLibrary.detectIssue(it)?.key }
        assertEquals(
            listOf(
                "outline_steps_too_few",
                "outline_title_duplicate",
                "step_narration_blank",
                "steps_missing",
                "parse_truncated"
            ),
            types
        )
        assertEquals("parse_single_quote", AiErrorLibrary.detectParse("single_quote").key)
        assertEquals("timeout", AiErrorLibrary.detectParse("timeout").key)
    }

    @Test
    fun deduplicatesSameErrorTypeAndInjectsHints() {
        val lib = AiErrorLibrary(now = { 100L })
        // 同一批里重复的同类问题只记 1 次
        lib.recordIssues(
            "outline",
            listOf(
                "outline 有效步骤不足 3 条（当前 2 条），每项必须有非空 title",
                "outline 有效步骤不足 3 条（当前 2 条），每项必须有非空 title"
            ),
            "raw"
        )
        // 下次同类错误只累加次数，不新增条目
        lib.recordIssues(
            "outline",
            listOf("outline 有效步骤不足 3 条（当前 1 条），每项必须有非空 title"),
            "raw2"
        )
        val list = lib.entries("outline")
        assertEquals(1, list.size)
        assertEquals("outline_steps_too_few", list[0].key)
        assertEquals(2, list[0].count)
        val hints = lib.promptHints("outline")
        assertTrue(hints.contains("历史易错库提醒"))
        assertTrue(hints.contains("整课大纲有效步骤不足 3 条"))
        assertTrue(hints.contains("已出现 2 次"))
        // 其它任务互不干扰
        assertTrue(lib.promptHints("stepOne").isEmpty())
        // 解析失败 / 自动修复同样归类入库
        lib.recordParseFailure("continue", "truncated", "{\"steps\":[")
        lib.recordRepairs("stepOne", listOf("trailing_comma"), "{}")
        assertEquals("parse_truncated", lib.entries("continue").single().key)
        assertEquals("repair_trailing_comma", lib.entries("stepOne").single().key)
    }

    @Test
    fun persistsEntriesAcrossInstancesAndDeduplicatesOnLoad() {
        val file = File(System.getProperty("java.io.tmpdir"), "xike_error_lib_test_${System.nanoTime()}.jsonl")
        try {
            val first = AiErrorLibrary(file = file, now = { 10L })
            first.recordIssues("outline", listOf("缺少 outline 数组（至少 3 步课程大纲）"), "raw")
            first.recordIssues("outline", listOf("缺少 outline 数组（至少 3 步课程大纲）"), "raw")
            first.flush() // 0.4.65 落盘改后台线程，测试需要等待写完成
            val second = AiErrorLibrary(file = file, now = { 20L })
            val entries = second.entries("outline")
            assertEquals(1, entries.size)
            assertEquals("outline_missing", entries[0].key)
            assertEquals(2, entries[0].count)
            assertTrue(second.promptHints("outline").contains("未返回 outline 数组"))
            second.clear()
            assertTrue(AiErrorLibrary(file = file).entries().isEmpty())
            assertFalse(file.exists())
        } finally {
            runCatching { file.delete() }
        }
    }

    @Test
    fun decaysUnhitFingerprintsAfterNinetyDays() {
        val day = 24L * 60 * 60 * 1000
        val base = 1_000_000L
        assertEquals(4.0, AiErrorLibrary.decayedWeight(4, base, base), 0.0001)
        assertEquals(2.0, AiErrorLibrary.decayedWeight(4, base, base + 90 * day), 0.01)
        assertEquals(1.0, AiErrorLibrary.decayedWeight(4, base, base + 180 * day), 0.01)

        var t = base
        val lib = AiErrorLibrary(now = { t })
        lib.record("outline", "outline_missing", "未返回 outline 数组", "补 outline", "raw", "m1")
        t = base + 90 * day
        lib.record("stepOne", "step_title_blank", "分镜步骤缺少 title", "补 title", "raw2", "m1")
        // 新错误权重 1.0 排在 90 天未命中的旧错误（权重 0.5）之前
        assertEquals("stepOne", lib.entries().first().task)
        assertTrue(lib.promptHints("outline", model = "m1").contains("已降权至 0.5"))
    }

    @Test
    fun marksFingerprintRepairedAfterModelUpgradeAndRevivesIfItReturns() {
        val lib = AiErrorLibrary(now = { 1000L })
        lib.recordIssues("outline", listOf("缺少 outline 数组（至少 3 步课程大纲）"), "raw", model = "old-model")
        // 新模型第 1 次仍提醒，但累计一次「未复发」
        val first = lib.promptHints("outline", model = "new-model")
        assertTrue(first.contains("未返回 outline 数组"))
        assertEquals(1, lib.entries("outline").single().missStreak)
        // 新模型连续第 2 次仍未复发 → 标记已修复，不再前置拦截
        val second = lib.promptHints("outline", model = "new-model")
        assertFalse(second.contains("未返回 outline 数组"))
        assertTrue(lib.entries("outline").single().repaired)
        // 若之后再次出现，自动复活并更新模型
        lib.recordIssues("outline", listOf("缺少 outline 数组（至少 3 步课程大纲）"), "raw3", model = "new-model")
        val revived = lib.entries("outline").single()
        assertFalse(revived.repaired)
        assertEquals(0, revived.missStreak)
        assertEquals("new-model", revived.model)
        assertEquals(2, revived.count)
        assertTrue(lib.promptHints("outline", model = "new-model").contains("未返回 outline 数组"))
    }

    @Test
    fun keepsTwoDistinctRawSamplesPerFingerprint() {
        val lib = AiErrorLibrary(now = { 5L })
        val issue = listOf("outline 有效步骤不足 3 条（当前 2 条），每项必须有非空 title")
        lib.recordIssues("outline", issue, "sample-1", "m1")
        lib.recordIssues("outline", issue, "sample-1", "m1")
        lib.recordIssues("outline", issue, "sample-2", "m1")
        lib.recordIssues("outline", issue, "sample-3", "m1")
        val e = lib.entries("outline").single()
        assertEquals(listOf("sample-2", "sample-3"), e.samples)
        assertEquals("sample-3", e.sample)
        assertEquals(4, e.count)
    }

    @Test
    fun accumulatesFieldStatsAndEmitsProactivePreventionHintsOnceEnoughData() {
        val lib = AiErrorLibrary(now = { 10L })
        val issue = "outline 有效步骤不足 3 条（当前 2 条），每项必须有非空 title"
        repeat(3) { lib.recordIssues("outline", listOf(issue), "raw", "m1") }
        // 累计权重 3 < 4：还不输出主动预防段
        assertFalse(lib.promptHints("outline", model = "m1").contains("高频易错字段·主动预防"))
        lib.recordIssues("stepOne", listOf("steps[0] 缺少非空 narration"), "raw2", "m1")
        // 累计权重 4 ≥ 4：反向统计高频易错字段，outline 排第一，narration 也被强调
        val hints = lib.promptHints("outline", model = "m1")
        assertTrue(hints.contains("高频易错字段·主动预防"))
        assertTrue(hints.contains("1. outline"))
        assertTrue(hints.contains("narration"))
        assertEquals("outline", lib.fieldStats().first().first)
    }

    // ------------------------------------------------------------------
    // 流水线接入：失败自动入库去重 + 下次备课前注入避坑提示
    // ------------------------------------------------------------------

    private class FakePrepAi : AiClient {
        val requests = mutableListOf<ChatRequest>()
        private var outlineCalls = 0

        override suspend fun isConfigured(): Boolean = true

        override suspend fun complete(request: ChatRequest): AiResult<ChatResponse> =
            AiResult.Failure.Disabled

        override suspend fun completeJsonObject(request: ChatRequest): AiResult<JsonObject> {
            requests += request
            val u = testUserText(request)
            return when {
                u.contains("【题目重写要求】") -> AiResult.Success(
                    buildJsonObject {
                        put("title", "二次函数最值")
                        put("subject", "数学")
                        put("normalizedText", "已知 f(x)=x^2-4x+3，x∈[0,3]，求最值。")
                        put("answer", "最大值 3，最小值 -1")
                        put("keyMethod", "配方看顶点")
                        put("difficulty", "中等")
                    }
                )
                u.contains("【第一级：只出整课大纲】") -> {
                    outlineCalls += 1
                    // 每次运行首轮只给 1 步大纲（触发校验失败并入库），重试时给 3 步合法大纲
                    if (outlineCalls % 2 == 1) {
                        AiResult.Success(
                            buildJsonObject {
                                put("title", "二次函数最值")
                                put("outline", JsonArray(listOf(JsonObject(mapOf("title" to JsonPrimitive("只有一步"))))))
                            }
                        )
                    } else {
                        AiResult.Success(
                            buildJsonObject {
                                put("title", "二次函数最值")
                                put("outline", JsonArray(listOf("读题", "配方", "结论").map { t ->
                                    buildJsonObject {
                                        put("title", t)
                                        put("seconds", 20)
                                        put("keyPoint", "要点")
                                    }
                                }))
                            }
                        )
                    }
                }
                u.contains("【分段输出·第二级") -> AiResult.Success(
                    buildJsonObject {
                        put("steps", JsonArray(listOf("读题", "配方", "结论").map { t ->
                            buildJsonObject {
                                put("title", t)
                                put("narration", "这是第 $t 步的讲解旁白，用来验证错误库提示注入。")
                                put("board", "板书 $t")
                                put("estimatedSeconds", 20)
                                put("keyPoint", "要点")
                            }
                        }))
                    }
                )
                else -> AiResult.Failure.Parse("unexpected prompt")
            }
        }

        override suspend fun completeStream(
            request: ChatRequest,
            onEvent: suspend (AiStreamEvent) -> Unit
        ): AiResult<ChatResponse> = when (val r = completeJsonObject(request)) {
            is AiResult.Success -> {
                val text = r.data.toString()
                text.chunked(64).forEach { onEvent(AiStreamEvent.Content(it)) }
                onEvent(AiStreamEvent.Done(0, 0))
                AiResult.Success(ChatResponse(content = text, promptTokens = 0, completionTokens = 0))
            }
            is AiResult.Failure -> r
        }
    }

    @Test
    fun pipelineRecordsDedupesAndInjectsHintsBeforeNextPrepare() = runBlocking {
        val lib = AiErrorLibrary(now = { 1L })
        val ai = FakePrepAi()
        val pipeline = LecturePipeline(ai, null, null, errorLibrary = lib)

        val first = pipeline.run(LectureInput(text = "求二次函数最值"))
        assertTrue(first is LectureResult.Success)
        val afterFirst = lib.entries("outline")
        assertEquals(1, afterFirst.size)
        assertEquals("outline_steps_too_few", afterFirst[0].key)
        assertEquals(1, afterFirst[0].count)

        val second = pipeline.run(LectureInput(text = "求二次函数最值"))
        assertTrue(second is LectureResult.Success)
        // 同类错误再次出现：只累加次数，不重复入库
        val afterSecond = lib.entries("outline")
        assertEquals(1, afterSecond.size)
        assertEquals(2, afterSecond[0].count)
        // 第二次备课首轮请求已经带上错误库提醒
        val outlineRequests = ai.requests.filter { testUserText(it).contains("【第一级：只出整课大纲】") }
        assertEquals(4, outlineRequests.size)
        assertFalse(testUserText(outlineRequests[0]).contains("历史易错库提醒"))
        assertTrue(testUserText(outlineRequests[2]).contains("历史易错库提醒"))
        assertTrue(testUserText(outlineRequests[2]).contains("整课大纲有效步骤不足 3 条"))
    }
}

private fun testUserText(req: ChatRequest): String =
    req.messages.mapNotNull { (it.content as? ChatContent.Text)?.text }.joinToString("\n")
