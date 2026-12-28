package com.tomato.clock.data.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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

/** 手写可逆假加密器：JVM/Robolectric 无 AndroidKeyStore，真实加密器由设备级验证承担（003 §6） */
private class FakeCryptoManager : CryptoManager {
    override fun encrypt(plainText: String): String = PREFIX + plainText
    override fun decrypt(cipherBase64: String): String? =
        if (cipherBase64.startsWith(PREFIX)) cipherBase64.removePrefix(PREFIX) else null

    companion object {
        private const val PREFIX = "fake-cipher:"
    }
}

@RunWith(RobolectricTestRunner::class)
// SDK 低于 26 时 DataStore 用 File.renameTo 落盘，Windows 上覆盖已存在目标必失败（E-006）
@Config(sdk = [26])
class SettingsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var repository: SettingsRepository

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tempFolder.root, "settings.preferences_pb") }
        )
        repository = DataStoreSettingsRepository(dataStore, FakeCryptoManager())
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun defaultsMatch000() = runTest {
        val snapshot = repository.currentSnapshot()
        assertEquals(AppSettings(), snapshot)
        assertEquals("21:30", snapshot.dailySummaryTime)
        assertEquals("07:00", snapshot.dailySummaryFallbackTime)
        assertEquals(0, snapshot.todoSortMode)
        assertEquals("", snapshot.budgetAlertDate)
    }

    @Test
    fun saveAiConfigRoundTrip() = runTest {
        repository.saveAiConfig("https://api.example.com", "gpt-x", "sk-test-key-1")
        val snapshot = repository.currentSnapshot()
        assertEquals("https://api.example.com", snapshot.aiBaseUrl)
        assertEquals("gpt-x", snapshot.aiModelName)
        assertEquals("sk-test-key-1", repository.aiApiKey.first())
        // 快照数据类不得包含任何 Key 字段
        val fieldNames = AppSettings::class.java.declaredFields.map { it.name.lowercase() }
        assertTrue(fieldNames.none { it.contains("apikey") || it.contains("api_key") })
    }

    @Test
    fun clearAiConfig() = runTest {
        repository.saveAiConfig("https://api.example.com", "gpt-x", "sk-test-key-1")
        repository.setAiEnabled(true)
        repository.clearAiConfig()
        val snapshot = repository.currentSnapshot()
        assertNull(repository.aiApiKey.first())
        assertFalse(snapshot.aiEnabled)
        assertEquals("", snapshot.aiBaseUrl)
        assertEquals("", snapshot.aiModelName)
    }

    @Test
    fun setDailySummaryPersists() = runTest {
        repository.setDailySummary(auto = false, time = "22:15", fallbackTime = "08:30")
        val snapshot = repository.currentSnapshot()
        assertFalse(snapshot.dailySummaryAuto)
        assertEquals("22:15", snapshot.dailySummaryTime)
        assertEquals("08:30", snapshot.dailySummaryFallbackTime)
    }

    @Test
    fun setPomodoroDurationsPersists() = runTest {
        repository.setPomodoroDurations(focusMinutes = 45, breakMinutes = 10)
        val snapshot = repository.currentSnapshot()
        assertEquals(45, snapshot.pomodoroFocusMinutes)
        assertEquals(10, snapshot.pomodoroBreakMinutes)
    }

    @Test
    fun setFocusOptionsPersists() = runTest {
        repository.setFocusOptions(confirmSeconds = 5, capsuleEnabled = false)
        val snapshot = repository.currentSnapshot()
        assertEquals(5, snapshot.focusConfirmSeconds)
        assertFalse(snapshot.focusCapsuleEnabled)
    }

    @Test
    fun repeatedWritesPersistLastValue() = runTest {
        repository.setTodoSortMode(1)
        assertEquals(1, repository.currentSnapshot().todoSortMode)
        repository.setTodoSortMode(0)
        assertEquals(0, repository.currentSnapshot().todoSortMode)
    }
}
