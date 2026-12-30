package com.tomato.clock.ai

import com.tomato.clock.data.datastore.CryptoManager
import com.tomato.clock.data.datastore.DataStoreSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.io.File

/** 手写可逆假加密器：与 003 T6 同款夹具（003 未抽出独立文件，004 §6 指定本任务内声明） */
private class FakeCryptoManager : CryptoManager {
    override fun encrypt(plainText: String): String = PREFIX + plainText
    override fun decrypt(cipherBase64: String): String? =
        if (cipherBase64.startsWith(PREFIX)) cipherBase64.removePrefix(PREFIX) else null

    companion object {
        private const val PREFIX = "fake-cipher:"
    }
}

// SDK 低于 26 时 DataStore 走 File.renameTo，Windows 覆盖已存在目标必失败（E-006 同因）
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class AiClientImplTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var repository: DataStoreSettingsRepository
    private lateinit var client: AiClientImpl

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tempFolder.root, "settings.preferences_pb") }
        )
        repository = DataStoreSettingsRepository(dataStore, FakeCryptoManager())
        client = AiClientImpl(repository)
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
        scope.cancel()
    }

    /** 按规格错误映射表配置：baseUrl 指向 MockWebServer，model/key 固定，ai_enabled 打开 */
    private suspend fun enableConfig() {
        repository.saveAiConfig(server.url("/").toString(), "test-model", "sk-test-key")
        repository.setAiEnabled(true)
    }

    private fun userRequest(text: String = "hi") =
        ChatRequest(messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text(text))))

    @Test
    fun success_parsesContentAndUsage() = runTest {
        enableConfig()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"choices":[{"message":{"role":"assistant","content":"hello world"},"finish_reason":"stop"}],"usage":{"prompt_tokens":10,"completion_tokens":5}}"""
            )
        )

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Success)
        val success = result as AiResult.Success<ChatResponse>
        assertEquals("hello world", success.data.content)
        assertEquals(10, success.data.promptTokens)
        assertEquals(5, success.data.completionTokens)
    }

    @Test
    fun unauthorized_mapsToAuth() = runTest {
        enableConfig()
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(403))

        val r401 = client.complete(userRequest())
        val r403 = client.complete(userRequest())

        assertTrue(r401 is AiResult.Failure.Auth)
        assertEquals(401, (r401 as AiResult.Failure.Auth).httpCode)
        assertTrue(r403 is AiResult.Failure.Auth)
        assertEquals(403, (r403 as AiResult.Failure.Auth).httpCode)
    }

    @Test
    fun quota_mapsToQuota() = runTest {
        enableConfig()
        server.enqueue(MockResponse().setResponseCode(402))
        server.enqueue(MockResponse().setResponseCode(429))

        val r402 = client.complete(userRequest())
        val r429 = client.complete(userRequest())

        assertTrue(r402 is AiResult.Failure.Quota)
        assertEquals(402, (r402 as AiResult.Failure.Quota).httpCode)
        assertTrue(r429 is AiResult.Failure.Quota)
        assertEquals(429, (r429 as AiResult.Failure.Quota).httpCode)
    }

    @Test
    fun serverError_mapsToNetwork() = runTest {
        enableConfig()
        server.enqueue(MockResponse().setResponseCode(500))

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Failure.Network)
    }

    /** 2026-12-27 v10.3：主模型 429 时自动切到备用模型并成功 */
    @Test
    fun quota_rotatesToNextModel() = runTest {
        enableConfig()
        repository.setAiModelPool(listOf("backup-model"))
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"choices":[{"message":{"role":"assistant","content":"from backup"}}],"usage":{"prompt_tokens":1,"completion_tokens":1}}"""
            )
        )

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Success)
        assertEquals("from backup", (result as AiResult.Success<ChatResponse>).data.content)
        val firstBody = server.takeRequest().body.readUtf8()
        val secondBody = server.takeRequest().body.readUtf8()
        assertTrue(firstBody.contains("test-model"))
        assertTrue(secondBody.contains("backup-model"))
    }

    /** Key 类错误不会换模型（换模型也没用，避免白烧请求） */
    @Test
    fun auth_doesNotRotate() = runTest {
        enableConfig()
        repository.setAiModelPool(listOf("backup-model"))
        server.enqueue(MockResponse().setResponseCode(401))

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Failure.Auth)
        assertEquals(1, server.requestCount)
    }

    /** 2026-12-27 v10.4：关闭 auto 后 429 不再切换，只请求一次 */
    @Test
    fun autoOff_doesNotRotate() = runTest {
        enableConfig()
        repository.setAiModelPool(listOf("backup-model"))
        repository.setAiAutoModel(false)
        server.enqueue(MockResponse().setResponseCode(429))

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Failure.Quota)
        assertEquals(1, server.requestCount)
    }

    /** 会话内手动指定模型：优先使用指定模型 */
    @Test
    fun modelOverride_isPreferred() = runTest {
        enableConfig()
        repository.setAiModelPool(listOf("backup-model"))
        client.setModelOverride("manual-model")
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"choices":[{"message":{"role":"assistant","content":"ok"}}],"usage":{"prompt_tokens":1,"completion_tokens":1}}"""
            )
        )

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Success)
        assertTrue(server.takeRequest().body.readUtf8().contains("manual-model"))
        // 复位，避免影响其他用例（同一 client 实例）
        client.setModelOverride(null)
    }

    /** 所有候选模型都失败时返回最后一次失败 */
    @Test
    fun allModelsFail_returnsLastFailure() = runTest {
        enableConfig()
        repository.setAiModelPool(listOf("backup-model"))
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(MockResponse().setResponseCode(429))

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Failure.Quota)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun malformedBody_mapsToParse() = runTest {
        enableConfig()
        // 用例 5 两半：非合法 JSON + 结构不符合 §4.2（逐级缺失，命中解析链各 null 分支）
        val badBodies = listOf(
            "this is not json at all",                       // 非法 JSON
            "{}",                                            // 缺 choices
            """{"choices":[]}""",                            // choices 空数组
            """{"choices":[{}]}""",                          // 缺 message
            """{"choices":[{"message":{}}]}"""               // 缺 content
        )
        for (body in badBodies) {
            server.enqueue(MockResponse().setResponseCode(200).setBody(body))
            val result = client.complete(userRequest())
            assertTrue("body=$body", result is AiResult.Failure.Parse)
            assertTrue((result as AiResult.Failure.Parse).raw.length <= 500)
        }
    }

    @Test
    fun socketDisconnect_mapsToNetwork() = runTest {
        enableConfig()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Failure.Network)
    }

    @Test
    fun disabled_shortCircuitsWithoutNetwork() = runTest {
        // 场景 1：ai_enabled=false（默认值）
        repository.saveAiConfig(server.url("/").toString(), "test-model", "sk-test-key")
        val disabled = client.complete(userRequest())
        assertTrue(disabled is AiResult.Failure.Disabled)

        // 场景 2：ai_enabled=true 但 baseUrl 空白
        repository.saveAiConfig("", "test-model", "sk-test-key")
        repository.setAiEnabled(true)
        val blankBase = client.complete(userRequest())
        assertTrue(blankBase is AiResult.Failure.Disabled)

        assertEquals(0, server.requestCount)
    }

    @Test
    fun requestShape_captured() = runTest {
        // 0.4.8：带图片的请求要求模型能力里明确声明支持 IMAGE；未检测的 legacy 配置按纯文本处理
        repository.setProviders(
            listOf(
                AiProvider(
                    id = "vision", name = "Vision", baseUrl = server.url("/").toString(),
                    models = listOf("test-model"),
                    modelCapabilities = mapOf(
                        "test-model" to ModelCapabilities(
                            inputs = setOf(InputModality.TEXT, InputModality.IMAGE),
                            source = ModelCapabilities.SOURCE_MANUAL
                        )
                    )
                )
            )
        )
        repository.saveProviderKey("vision", "sk-test-key")
        repository.setAiEnabled(true)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"ok"}}]}"""))

        assertTrue(client.supportsInput(InputModality.IMAGE))
        client.complete(
            ChatRequest(
                messages = listOf(ChatMessage(ChatRole.USER, ChatContent.WithImage("describe", "QUJDRA=="))),
                jsonMode = true,
                temperature = 0.5,
                maxTokens = 100
            )
        )

        val recorded = server.takeRequest()
        assertEquals("Bearer sk-test-key", recorded.getHeader("Authorization"))
        assertTrue(recorded.getHeader("Content-Type")!!.startsWith("application/json"))
        val body = recorded.body.readUtf8()
        assertTrue(body.contains("\"response_format\":{\"type\":\"json_object\"}"))
        assertTrue(body.contains("\"data:image/jpeg;base64,QUJDRA==\""))
        val root = Json.parseToJsonElement(body).jsonObject
        val content = root["messages"]!!.jsonArray[0].jsonObject["content"]
        assertTrue(content is JsonArray)
    }

    @Test
    fun jsonSchemaRequest_sendsJsonSchemaAndFallsBackOn400() = runTest {
        enableConfig()
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"say":{"type":"string"}},"required":["say"]}"""
        ).jsonObject
        // 第一发：网关不认识 json_schema，回 400；第二发自动退回 json_object 成功
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"unsupported response_format json_schema"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"{\"say\":\"ok\"}"}}]}"""))
        val result = client.complete(
            ChatRequest(
                messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text("hi"))),
                jsonMode = true,
                jsonSchema = schema,
                jsonSchemaName = "xike_test"
            )
        )
        assertTrue(result is AiResult.Success)
        val first = server.takeRequest().body.readUtf8()
        assertTrue(first.contains("\"response_format\":{\"type\":\"json_schema\""))
        assertTrue(first.contains("\"name\":\"xike_test\""))
        assertTrue(first.contains("\"strict\":false"))
        val second = server.takeRequest().body.readUtf8()
        assertTrue(second.contains("\"response_format\":{\"type\":\"json_object\"}"))

        // 记住该 provider/model 不支持 schema：下一次直接发 json_object，不再先打 400
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"{\"say\":\"ok\"}"}}]}"""))
        client.complete(
            ChatRequest(
                messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text("hi again"))),
                jsonMode = true,
                jsonSchema = schema,
                jsonSchemaName = "xike_test"
            )
        )
        val third = server.takeRequest().body.readUtf8()
        assertTrue(third.contains("\"response_format\":{\"type\":\"json_object\"}"))
        assertTrue(!third.contains("json_schema"))
    }

    @Test
    fun imageRequestOnTextOnlyModel_failsUnsupportedWithoutNetwork() = runTest {
        enableConfig()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"should not be used"}}]}"""))
        val result = client.complete(
            ChatRequest(messages = listOf(ChatMessage(ChatRole.USER, ChatContent.WithImage("describe", "QUJDRA=="))))
        )
        assertTrue(result is AiResult.Failure.Unsupported)
        assertEquals(0, server.requestCount)
        assertTrue(!client.supportsInput(InputModality.IMAGE))
    }

    @Test
    fun legacyConfig_fillsImageCapabilityFromBundledCatalogBeforeRequest() = runTest {
        // 0.4.16 回归：旧版单模型配置没有 modelCapabilities，不能因此把视觉模型当成纯文本
        val catalog = ModelCapabilityCatalog.parse(
            """{"openai":{"name":"OpenAI","api":"https://api.openai.com/v1","models":{"test-model":{"input":["text","image"],"output":["text"]}}}}"""
        )
        val withCatalog = AiClientImpl(repository, capabilityCatalog = { catalog })
        enableConfig()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"ok"}}]}"""))

        assertTrue(withCatalog.supportsInput(InputModality.IMAGE))
        val result = withCatalog.complete(
            ChatRequest(messages = listOf(ChatMessage(ChatRole.USER, ChatContent.WithImage("describe", "QUJDRA=="))))
        )
        assertTrue(result is AiResult.Success)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("data:image/jpeg;base64,QUJDRA=="))
    }

    @Test
    fun jsonMode_contentNotJson_mapsToParse() = runTest {
        enableConfig()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"choices":[{"message":{"content":"plain text not json"}}]}"""
            )
        )

        val result = client.completeJsonObject(userRequest())

        assertTrue(result is AiResult.Failure.Parse)
        assertTrue((result as AiResult.Failure.Parse).raw.length <= 500)
    }

    // ———————— 流式输出 / 思维链（E-075 后的新能力） ————————

    @Test
    fun completeStream_parsesSseReasoningContentAndUsage() = runTest {
        enableConfig()
        val sse = listOf(
            "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"先看目标，\"}}]}",
            "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"再定下一步。\"}}]}",
            "data: {\"choices\":[{\"delta\":{\"content\":\"先做\"}}]}",
            "data: {\"choices\":[{\"delta\":{\"content\":\"最小的一步。\"}}]}",
            "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":7}}",
            "data: [DONE]",
            ""
        ).joinToString("\n")
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream; charset=utf-8")
                .setBody(sse)
        )

        val events = mutableListOf<AiStreamEvent>()
        val result = client.completeStream(userRequest("我该先做什么？")) { events += it }

        assertTrue(result is AiResult.Success)
        val data = (result as AiResult.Success<ChatResponse>).data
        assertEquals("先看目标，再定下一步。", data.reasoning)
        assertEquals("先做最小的一步。", data.content)
        assertEquals(12, data.promptTokens)
        assertEquals(7, data.completionTokens)
        assertEquals(
            listOf(
                AiStreamEvent.Reasoning("先看目标，"),
                AiStreamEvent.Reasoning("再定下一步。"),
                AiStreamEvent.Content("先做"),
                AiStreamEvent.Content("最小的一步。"),
                AiStreamEvent.Done(12, 7)
            ),
            events
        )
        val body = server.takeRequest().body.readUtf8()
        assertTrue("stream=true must be in request body", body.contains("\"stream\":true"))
    }

    @Test
    fun completeStream_acceptsReasoningAliasAndIgnoresHeartbeat() = runTest {
        enableConfig()
        val sse = ": keep-alive\n\nevent: message\ndata: {\"choices\":[{\"delta\":{\"reasoning\":\"先想\"}}]}\n\ndata: {\"choices\":[{\"delta\":{\"content\":\"答案\"}}]}\n\ndata: [DONE]\n"
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/event-stream").setBody(sse))

        val events = mutableListOf<AiStreamEvent>()
        val result = client.completeStream(userRequest()) { events += it }

        val data = (result as AiResult.Success<ChatResponse>).data
        assertEquals("先想", data.reasoning)
        assertEquals("答案", data.content)
        assertEquals(0, data.promptTokens)
        assertEquals(0, data.completionTokens)
        assertTrue(events.first() is AiStreamEvent.Reasoning)
        assertTrue(events.last() is AiStreamEvent.Done)
    }

    @Test
    fun completeStream_http401MapsToAuthWithoutEvents() = runTest {
        enableConfig()
        server.enqueue(MockResponse().setResponseCode(401).setHeader("Content-Type", "text/event-stream"))

        val events = mutableListOf<AiStreamEvent>()
        val result = client.completeStream(userRequest()) { events += it }

        assertTrue(result is AiResult.Failure.Auth)
        assertEquals(401, (result as AiResult.Failure.Auth).httpCode)
        assertTrue(events.isEmpty())
    }

    @Test
    fun completeStream_plainJsonFallbackStillEmitsEvents() = runTest {
        enableConfig()
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("{\"choices\":[{\"message\":{\"content\":\"你好\",\"reasoning_content\":\"先想\"}}]}")
        )

        val events = mutableListOf<AiStreamEvent>()
        val result = client.completeStream(userRequest()) { events += it }

        assertTrue(result is AiResult.Success)
        assertEquals("先想", (result as AiResult.Success<ChatResponse>).data.reasoning)
        assertEquals("你好", result.data.content)
        assertEquals(
            listOf(AiStreamEvent.Reasoning("先想"), AiStreamEvent.Content("你好"), AiStreamEvent.Done(0, 0)),
            events
        )
    }

    @Test
    fun completeStream_errorObjectMapsToNetwork() = runTest {
        enableConfig()
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"error\":{\"message\":\"rate limit\"}}\n\n")
        )

        val result = client.completeStream(userRequest()) { }

        assertTrue(result is AiResult.Failure.Network)
    }

    @Test
    fun completeStream_doneWithoutAnyDeltaMapsToParse() = runTest {
        enableConfig()
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"choices\":[{\"delta\":{}}]}\n\ndata: [DONE]\n")
        )

        val result = client.completeStream(userRequest()) { }

        assertTrue(result is AiResult.Failure.Parse)
    }

    @Test
    fun completeStream_parsesReasoningTokensAndSendsIncludeUsage() = runTest {
        enableConfig()
        val sse = listOf(
            "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"想\"}}]}",
            "data: {\"choices\":[{\"delta\":{\"content\":\"答\"}}]}",
            "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":20,\"completion_tokens\":30,\"completion_tokens_details\":{\"reasoning_tokens\":18}}}",
            "data: [DONE]",
            ""
        ).joinToString("\n")
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val events = mutableListOf<AiStreamEvent>()
        val result = client.completeStream(userRequest()) { events += it }

        assertTrue(result is AiResult.Success)
        val data = (result as AiResult.Success<ChatResponse>).data
        assertEquals(20, data.promptTokens)
        assertEquals(30, data.completionTokens)
        assertEquals(18, data.reasoningTokens)
        assertEquals(AiStreamEvent.Done(20, 30), events.last())
        val body = server.takeRequest().body.readUtf8()
        assertTrue("include_usage must be requested", body.contains("\"stream_options\":{\"include_usage\":true}"))
    }

    @Test
    fun complete_parsesReasoningTokensInPlainResponse() = runTest {
        enableConfig()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                "{\"choices\":[{\"message\":{\"content\":\"答\",\"reasoning_content\":\"想\"}}]," +
                    "\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":9,\"completion_tokens_details\":{\"reasoning_tokens\":4}}}"
            )
        )

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Success)
        val data = (result as AiResult.Success<ChatResponse>).data
        assertEquals("想", data.reasoning)
        assertEquals(9, data.completionTokens)
        assertEquals(4, data.reasoningTokens)
    }

    // ———————— 2026-12-27 0.2.5 多模型提供商 ————————

    /** 第一个提供商 429 时自动切到下一个提供商的模型（跨 provider 切换） */
    @Test
    fun providerRotation_switchesToNextProvider() = runTest {
        val base = server.url("/").toString()
        repository.setProviders(
            listOf(
                AiProvider(id = "p1", name = "P1", baseUrl = base, models = listOf("p1-model")),
                AiProvider(id = "p2", name = "P2", baseUrl = base, models = listOf("p2-model"))
            )
        )
        repository.saveProviderKey("p1", "key-one")
        repository.saveProviderKey("p2", "key-two")
        repository.setAiEnabled(true)
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"choices":[{"message":{"content":"from p2"}}],"usage":{"prompt_tokens":1,"completion_tokens":1}}"""
            )
        )

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Success)
        assertEquals("from p2", (result as AiResult.Success<ChatResponse>).data.content)
        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("Bearer key-one", first.getHeader("Authorization"))
        assertTrue(first.body.readUtf8().contains("p1-model"))
        assertEquals("Bearer key-two", second.getHeader("Authorization"))
        assertTrue(second.body.readUtf8().contains("p2-model"))
    }

    /** auto 关闭时只用第一个候选（不跨 provider 切换） */
    @Test
    fun providerRotation_autoOffUsesOnlyFirst() = runTest {
        val base = server.url("/").toString()
        repository.setProviders(
            listOf(
                AiProvider(id = "p1", name = "P1", baseUrl = base, models = listOf("p1-model")),
                AiProvider(id = "p2", name = "P2", baseUrl = base, models = listOf("p2-model"))
            )
        )
        repository.saveProviderKey("p1", "key-one")
        repository.saveProviderKey("p2", "key-two")
        repository.setAiEnabled(true)
        repository.setAiAutoModel(false)
        server.enqueue(MockResponse().setResponseCode(429))

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Failure.Quota)
        assertEquals(1, server.requestCount)
    }

    /** 配置了提供商时以提供商为准，忽略旧版单配置字段 */
    @Test
    fun providers_takePrecedenceOverLegacyConfig() = runTest {
        enableConfig()
        repository.setProviders(
            listOf(AiProvider(id = "p1", name = "P1", baseUrl = server.url("/").toString(), models = listOf("new-model")))
        )
        repository.saveProviderKey("p1", "new-key")
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"ok"}}]}""")
        )

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Success)
        val recorded = server.takeRequest()
        assertEquals("Bearer new-key", recorded.getHeader("Authorization"))
        assertTrue(recorded.body.readUtf8().contains("new-model"))
    }

    /** 提供商缺少 Key 时不发请求（视为未配置） */
    @Test
    fun providerWithoutKey_isDisabled() = runTest {
        repository.setProviders(
            listOf(AiProvider(id = "p1", name = "P1", baseUrl = server.url("/").toString(), models = listOf("m")))
        )
        repository.setAiEnabled(true)

        val result = client.complete(userRequest())

        assertTrue(result is AiResult.Failure.Disabled)
        assertEquals(0, server.requestCount)
    }

    // ———————— 2026-12-27 0.2.9 官方原生联网（tools 透传 + 400 自动降级） ————————

    private suspend fun enableNativeSearchProvider() {
        repository.setProviders(
            listOf(
                AiProvider(
                    id = "mimo", name = "MiMo", baseUrl = server.url("/").toString(),
                    models = listOf("mimo-flash"), nativeSearch = true
                )
            )
        )
        repository.saveProviderKey("mimo", "sk-test-key")
        repository.setAiEnabled(true)
    }

    @Test
    fun nativeSearch_providerSendsWebSearchTool() = runTest {
        enableNativeSearchProvider()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"ok"}}]}""")
        )

        val result = client.complete(userRequest("最新 AI 新闻"))

        assertTrue(result is AiResult.Success)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("\"tools\""))
        assertTrue(body.contains("web_search"))
    }

    @Test
    fun nativeSearch_400FallsBackToPlainProtocol() = runTest {
        enableNativeSearchProvider()
        // 网关不认识 tools 参数
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"unknown field tools"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"ok"}}]}""")
        )

        val result = client.complete(userRequest("最新 AI 新闻"))

        assertTrue(result is AiResult.Success)
        val first = server.takeRequest()
        val second = server.takeRequest()
        assertTrue(first.body.readUtf8().contains("web_search"))
        assertTrue(!second.body.readUtf8().contains("web_search"))
        // 400 降级不会切换模型/提供商，只把这一次请求重发成纯文本协议
        assertEquals(2, server.requestCount)
    }

    @Test
    fun nativeSearch_offByDefault_neverSendsTools() = runTest {
        repository.setProviders(
            listOf(AiProvider(id = "p1", name = "P1", baseUrl = server.url("/").toString(), models = listOf("m")))
        )
        repository.saveProviderKey("p1", "sk-test-key")
        repository.setAiEnabled(true)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"ok"}}]}""")
        )

        client.complete(userRequest())

        assertTrue(!server.takeRequest().body.readUtf8().contains("web_search"))
    }

    // ———————— 0.4.71 默认厂商兼容（DeepSeek 为首）：422 降级 / 推理模型 / 地址归一化 ————————

    private suspend fun enableProvider(id: String, model: String, nativeSearch: Boolean = false) {
        repository.setProviders(
            listOf(
                AiProvider(
                    id = id, name = id, baseUrl = server.url("/").toString(),
                    models = listOf(model), nativeSearch = nativeSearch
                )
            )
        )
        repository.saveProviderKey(id, "sk-test-key")
        repository.setAiEnabled(true)
    }

    @Test
    fun nativeSearch_422DeepSeekGatewayFallsBackToPlainProtocol() = runTest {
        enableProvider("deepseek", "deepseek-chat", nativeSearch = true)
        // 真机实测：DeepSeek 系网关对未知 tools variant 返回 422 而非 400
        server.enqueue(
            MockResponse().setResponseCode(422).setBody(
                """{"error":{"message":"Failed to deserialize the JSON body: tools[0].type: unknown variant `web_search`, expected `function`"}}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"ok"}}]}""")
        )

        val result = client.complete(userRequest("你好"))

        assertTrue(result is AiResult.Success)
        val first = server.takeRequest().body.readUtf8()
        val second = server.takeRequest().body.readUtf8()
        assertTrue(first.contains("web_search"))
        assertTrue(!second.contains("web_search"))
        // 降级结果被记住：下一次请求不再带 tools
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"ok2"}}]}""")
        )
        assertTrue(client.complete(userRequest("再试一次")) is AiResult.Success)
        assertTrue(!server.takeRequest().body.readUtf8().contains("web_search"))
    }

    @Test
    fun deepseekReasoner_omitsResponseFormatTemperatureAndTools() = runTest {
        enableProvider("deepseek", "deepseek-reasoner", nativeSearch = true)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"choices":[{"message":{"content":"{\"say\":\"ok\"}","reasoning_content":"想一想"}}]}"""
            )
        )

        val result = client.complete(
            ChatRequest(
                messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text("只输出 JSON"))),
                jsonMode = true,
                jsonSchema = buildJsonObject { put("type", "object") }
            )
        )

        assertTrue(result is AiResult.Success)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(!body.contains("response_format"))
        assertTrue(!body.contains("temperature"))
        assertTrue(!body.contains("web_search"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun jsonSchema_422LadderFallsBackToJsonObjectThenPlain() = runTest {
        enableProvider("deepseek", "deepseek-chat")
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error":"unknown field json_schema"}"""))
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error":"response_format json_object unsupported"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"choices":[{"message":{"content":"{\"say\":\"ok\"}"}}]}""")
        )

        val result = client.complete(
            ChatRequest(
                messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text("只输出 JSON"))),
                jsonMode = true,
                jsonSchema = buildJsonObject { put("type", "object") }
            )
        )

        assertTrue(result is AiResult.Success)
        val r1 = server.takeRequest().body.readUtf8()
        val r2 = server.takeRequest().body.readUtf8()
        val r3 = server.takeRequest().body.readUtf8()
        assertTrue(r1.contains("json_schema"))
        assertTrue(r2.contains("json_object") && !r2.contains("json_schema"))
        assertTrue(!r3.contains("response_format"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun streamNativeSearch_422FallsBackToPlainProtocol() = runTest {
        enableProvider("deepseek", "deepseek-chat", nativeSearch = true)
        server.enqueue(
            MockResponse().setResponseCode(422).setBody("""{"error":"tools[0].type: unknown variant web_search"}""")
        )
        val sse = "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\ndata: [DONE]\n\n"
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/event-stream").setBody(sse))

        val events = mutableListOf<AiStreamEvent>()
        val result = client.completeStream(userRequest("你好")) { events.add(it) }

        assertTrue(result is AiResult.Success)
        val first = server.takeRequest().body.readUtf8()
        val second = server.takeRequest().body.readUtf8()
        assertTrue(first.contains("web_search"))
        assertTrue(!second.contains("web_search"))
        assertTrue(events.any { it is AiStreamEvent.Content && it.delta == "ok" })
    }

    @Test
    fun vendorCompat_normalizesBaseUrlAndDetectsReasoningModels() {
        assertEquals("https://api.deepseek.com/v1", AiVendorCompat.normalizeBaseUrl(" https://api.deepseek.com/v1/ "))
        assertEquals(
            "https://api.deepseek.com",
            AiVendorCompat.normalizeBaseUrl("https://api.deepseek.com/chat/completions")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiVendorCompat.chatCompletionsUrl("https://api.deepseek.com/v1/")
        )
        assertTrue(AiVendorCompat.isReasoningModel("deepseek-reasoner"))
        assertTrue(AiVendorCompat.isReasoningModel("deepseek-r1"))
        assertTrue(AiVendorCompat.isReasoningModel("o3-mini"))
        assertTrue(!AiVendorCompat.isReasoningModel("deepseek-chat"))
        assertTrue(!AiVendorCompat.isReasoningModel("mimo-flash"))
        assertTrue(!AiVendorCompat.isReasoningModel("gpt-4o"))
        assertTrue(AiVendorCompat.isParamReject(400))
        assertTrue(AiVendorCompat.isParamReject(422))
        assertTrue(!AiVendorCompat.isParamReject(429))
    }

    // ———————— 2026-12-27 0.2.13 finish_reason（截断检测） ————————

    @Test
    fun completeStream_capturesFinishReasonLengthEvenWithUsageChunk() = runTest {
        enableConfig()
        val sse = listOf(
            "data: {\"choices\":[{\"delta\":{\"content\":\"前半\"},\"finish_reason\":null}]}",
            "data: {\"choices\":[{\"delta\":{\"content\":\"，\"},\"finish_reason\":\"length\"}]}",
            "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":5}}",
            "data: [DONE]",
            ""
        ).joinToString("\n")
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/event-stream").setBody(sse))

        val result = client.completeStream(userRequest()) { }

        assertTrue(result is AiResult.Success)
        val data = (result as AiResult.Success<ChatResponse>).data
        assertEquals("length", data.finishReason)
        assertEquals("前半，", data.content)
    }

    @Test
    fun complete_readsFinishReasonFromChoice() = runTest {
        enableConfig()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                "{\"choices\":[{\"message\":{\"content\":\"完整\"},\"finish_reason\":\"stop\"}]}"
            )
        )
        val result = client.complete(userRequest())
        assertTrue(result is AiResult.Success)
        assertEquals("stop", (result as AiResult.Success<ChatResponse>).data.finishReason)
    }
}
