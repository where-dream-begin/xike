package com.tomato.clock.domain.lecture

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.datastore.CryptoManager
import com.tomato.clock.data.datastore.DataStoreSettingsRepository
import com.tomato.clock.data.datastore.SettingsKeys
import com.tomato.clock.data.datastore.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/** 最小 SettingsRepository 测试替身，只驱动 OcrClientImpl 实际用到的快照与 Key 通道。 */
private class FakeOcrSettingsRepository : SettingsRepository {
    private var snapshot = AppSettings()
    private val ocrKeyFlow = MutableStateFlow<String?>(null)

    override val settings: Flow<AppSettings> = MutableStateFlow(snapshot)
    override val aiApiKey: Flow<String?> = MutableStateFlow(null)
    override val webSearchApiKey: Flow<String?> = MutableStateFlow(null)
    override val ocrApiKey: Flow<String?> = ocrKeyFlow

    override suspend fun currentSnapshot(): AppSettings = snapshot
    override suspend fun saveAiConfig(baseUrl: String, modelName: String, apiKey: String) = Unit
    override suspend fun updateApiKey(apiKey: String) = Unit
    override suspend fun clearAiConfig() = Unit
    override suspend fun setAiEnabled(enabled: Boolean) = Unit
    override suspend fun setPomodoroDurations(focusMinutes: Int, breakMinutes: Int) = Unit
    override suspend fun setDailySummary(auto: Boolean, time: String, fallbackTime: String) = Unit
    override suspend fun setReminderEnabled(enabled: Boolean) = Unit
    override suspend fun setFocusOptions(confirmSeconds: Int, capsuleEnabled: Boolean) = Unit
    override suspend fun markOnboardingDone() = Unit
    override suspend fun markBackupExported(atMillis: Long) = Unit
    override suspend fun setTodoSortMode(mode: Int) = Unit
    override suspend fun setBudgetAlertDate(date: String) = Unit
    override suspend fun setFocusAutoCompleteTodo(enabled: Boolean) = Unit
    override suspend fun setHealthConnectEnabled(enabled: Boolean) = Unit
    override suspend fun setHealthAutoAnalyze(enabled: Boolean) = Unit
    override suspend fun setHealthLastAnalyzedDate(date: String) = Unit
    override suspend fun setHealthLastWakeCheck(atMillis: Long) = Unit
    override suspend fun saveWebSearchConfig(provider: String, apiKey: String) = Unit

    override suspend fun saveOcrConfig(baseUrl: String, model: String, apiKey: String) {
        snapshot = snapshot.copy(ocrBaseUrl = baseUrl.trim(), ocrModel = model.trim())
        ocrKeyFlow.value = apiKey.trim().ifBlank { null }
    }

    override suspend fun clearOcrConfig() {
        snapshot = snapshot.copy(ocrBaseUrl = "", ocrModel = "")
        ocrKeyFlow.value = null
    }

    fun configure(baseUrl: String, model: String = "gpt-4o-mini", apiKey: String = "sk-ocr-secret") {
        snapshot = snapshot.copy(ocrBaseUrl = baseUrl, ocrModel = model)
        ocrKeyFlow.value = apiKey.ifBlank { null }
    }

    fun setOcrKey(apiKey: String?) {
        ocrKeyFlow.value = apiKey
    }
}

class OcrClientTest {

    private lateinit var server: MockWebServer
    private lateinit var repo: FakeOcrSettingsRepository
    private lateinit var client: OcrClientImpl

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repo = FakeOcrSettingsRepository()
        client = OcrClientImpl(repo, OkHttpClient.Builder().retryOnConnectionFailure(false).build())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun configure() {
        repo.configure(server.url("/v1").toString(), "gpt-4o-mini", "sk-ocr-secret")
    }

    private fun completion(contentJson: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody("""{"choices":[{"message":{"content":$contentJson}}]}""")

    @Test
    fun success_sendsOpenAiVisionRequestAndReturnsRecognizedText() = runBlocking {
        configure()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"choices":[{"message":{"content":"  第 1 题 已知 x+1=2，求 x。  "}}]}""")
        )
        val imageBase64 = "aGVsbG8taW1hZ2U="

        val result = client.recognize(imageBase64, hint = "只识别选择题")

        assertTrue(result is OcrResult.Success)
        result as OcrResult.Success
        assertEquals("第 1 题 已知 x+1=2，求 x。", result.text)
        assertEquals("gpt-4o-mini", result.model)

        val recorded = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("POST", recorded.method)
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer sk-ocr-secret", recorded.getHeader("Authorization"))
        assertTrue(recorded.getHeader("Content-Type").orEmpty().startsWith("application/json"))

        val body = Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        assertEquals("gpt-4o-mini", body["model"]!!.jsonPrimitive.content)
        assertEquals(0, body["temperature"]!!.jsonPrimitive.int)
        assertEquals(2000, body["max_tokens"]!!.jsonPrimitive.int)
        val content = body["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals("text", content[0].jsonObject["type"]!!.jsonPrimitive.content)
        val prompt = content[0].jsonObject["text"]!!.jsonPrimitive.content
        assertTrue(prompt.contains("数学题 OCR 助手"))
        assertTrue(prompt.contains("不要解答、不要编造"))
        assertTrue(prompt.contains("只识别选择题"))
        assertEquals("image_url", content[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(
            "data:image/jpeg;base64,$imageBase64",
            content[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
        )
    }

    @Test
    fun unconfigured_returnsNeedsConfigAndSendsNoRequest() = runBlocking {
        val result = client.recognize("aGVsbG8=")

        assertTrue(result is OcrResult.Failure)
        result as OcrResult.Failure
        assertEquals(OcrClientImpl.NOT_CONFIGURED_MESSAGE, result.message)
        assertTrue(result.needsConfig)
        assertEquals(0, server.requestCount)
        assertFalse(client.isConfigured())
    }

    @Test
    fun missingApiKey_isNotConfiguredAndSendsNoRequest() = runBlocking {
        repo.configure(server.url("/v1").toString())
        repo.setOcrKey(null)

        assertFalse(client.isConfigured())
        val result = client.recognize("aGVsbG8=")
        assertTrue(result is OcrResult.Failure)
        assertTrue((result as OcrResult.Failure).needsConfig)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun http401_mapsToInvalidKeyMessage() = runBlocking {
        configure()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"invalid key"}"""))

        val result = client.recognize("aGVsbG8=")

        assertTrue(result is OcrResult.Failure)
        result as OcrResult.Failure
        assertEquals("OCR 密钥无效或无权限（HTTP 401）", result.message)
        assertFalse(result.needsConfig)
        assertFalse(result.message.contains("sk-ocr-secret"))
    }

    @Test
    fun http404_mentionsBaseUrlAndInterfaceCompatibility() = runBlocking {
        configure()
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))

        val result = client.recognize("aGVsbG8=")

        assertTrue(result is OcrResult.Failure)
        val message = (result as OcrResult.Failure).message
        assertTrue(message.contains("Base URL"))
        assertTrue(message.contains("兼容"))
        assertTrue(message.contains("404"))
    }

    @Test
    fun contentArray_isJoinedAndFenceStripped() = runBlocking {
        configure()
        server.enqueue(
            completion(
                """[
                    {"type":"text","text":"```markdown\n第 2 题：求 x。"},
                    {"type":"text","text":"要求写出步骤。\n```"}
                ]"""
            )
        )

        val result = client.recognize("aGVsbG8=")

        assertTrue(result is OcrResult.Success)
        assertEquals("第 2 题：求 x。要求写出步骤。", (result as OcrResult.Success).text)
    }

    @Test
    fun fencedPlainString_isUnwrappedWithoutLosingContent() = runBlocking {
        configure()
        server.enqueue(completion("\"```text\\n第 3 题：已知 a+b=5，求 2a+2b。\\n```\""))

        val result = client.recognize("aGVsbG8=")

        assertTrue(result is OcrResult.Success)
        assertEquals("第 3 题：已知 a+b=5，求 2a+2b。", (result as OcrResult.Success).text)
    }

    @Test
    fun emptyContent_returnsEmptyRecognitionFailure() = runBlocking {
        configure()
        server.enqueue(completion("\"   \""))

        val result = client.recognize("aGVsbG8=")

        assertTrue(result is OcrResult.Failure)
        assertEquals(OcrClientImpl.EMPTY_RESULT_MESSAGE, (result as OcrResult.Failure).message)
        assertFalse(result.needsConfig)
    }

    @Test
    fun normalizeEndpoint_handlesV1TrailingSlashAndFullChatPath() {
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            normalizeOcrEndpoint(" https://api.example.com/v1/ ")
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            normalizeOcrEndpoint("https://api.example.com/v1/chat/completions/")
        )
        assertEquals(
            "https://api.example.com/chat/completions",
            normalizeOcrEndpoint("https://api.example.com")
        )
        assertEquals(
            "https://api.example.com/chat/completions",
            normalizeOcrEndpoint("https://api.example.com/chat/completions")
        )
    }

    @Test
    fun fullChatPathInSettings_isNotDuplicated() = runBlocking {
        repo.configure(server.url("/v1/chat/completions").toString(), "qwen-vl-max", "sk-qwen")
        server.enqueue(completion("\"第 4 题\""))

        val result = client.recognize("aGVsbG8=")

        assertTrue(result is OcrResult.Success)
        assertEquals("/v1/chat/completions", server.takeRequest(1, TimeUnit.SECONDS)!!.path)
    }
}

private class OcrFakeCryptoManager : CryptoManager {
    override fun encrypt(plainText: String): String = PREFIX + plainText.reversed()
    override fun decrypt(cipherBase64: String): String? =
        if (cipherBase64.startsWith(PREFIX)) cipherBase64.removePrefix(PREFIX).reversed() else null

    companion object {
        private const val PREFIX = "ocr-cipher:"
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class OcrSettingsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repository: DataStoreSettingsRepository

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tempFolder.root, "settings.preferences_pb") }
        )
        repository = DataStoreSettingsRepository(dataStore, OcrFakeCryptoManager())
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun saveOcrConfig_trimsAndEncryptsKeyWithoutExposingItInSnapshot() = runBlocking {
        repository.saveOcrConfig("  https://ocr.example.com/v1/  ", "  qwen-vl-max  ", "sk-ocr-secret")

        val snapshot = repository.currentSnapshot()
        assertEquals("https://ocr.example.com/v1/", snapshot.ocrBaseUrl)
        assertEquals("qwen-vl-max", snapshot.ocrModel)
        assertEquals("sk-ocr-secret", repository.ocrApiKey.first())
        val storedCipher = dataStore.data.first()[SettingsKeys.OCR_API_KEY_CIPHER]
        assertTrue(!storedCipher.isNullOrBlank())
        assertFalse(storedCipher == "sk-ocr-secret")
        val fieldNames = AppSettings::class.java.declaredFields.map { it.name.lowercase() }
        assertTrue(fieldNames.none { it.contains("apikey") || it.contains("api_key") })
    }

    @Test
    fun saveOcrConfig_blankKeyRemovesStoredKey() = runBlocking {
        repository.saveOcrConfig("https://ocr.example.com/v1", "gpt-4o-mini", "sk-ocr-secret")
        repository.saveOcrConfig(" https://ocr.example.com/v2 ", " qwen-vl-max ", "   ")

        val snapshot = repository.currentSnapshot()
        assertEquals("https://ocr.example.com/v2", snapshot.ocrBaseUrl)
        assertEquals("qwen-vl-max", snapshot.ocrModel)
        assertNull(repository.ocrApiKey.first())
    }

    @Test
    fun clearOcrConfig_removesUrlModelAndKey() = runBlocking {
        repository.saveOcrConfig("https://ocr.example.com/v1", "gpt-4o-mini", "sk-ocr-secret")

        repository.clearOcrConfig()

        val snapshot = repository.currentSnapshot()
        assertEquals("", snapshot.ocrBaseUrl)
        assertEquals("", snapshot.ocrModel)
        assertNull(repository.ocrApiKey.first())
    }

    @Test
    fun ocrApiKey_isNullWhenDecryptionFails() = runBlocking {
        dataStore.edit { it[SettingsKeys.OCR_API_KEY_CIPHER] = "broken-cipher" }

        assertNull(repository.ocrApiKey.first())
    }
}
