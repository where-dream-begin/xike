package com.tomato.clock.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** DataStore 单例委托。文件名 = 000 §4.3 约定的 "tomato_settings"。 */
internal val Context.settingsDataStore: DataStore<Preferences>
    by preferencesDataStore(name = "tomato_settings")

interface SettingsRepository {
    val settings: Flow<AppSettings>
    /** 解密后的 API Key；未配置或解密失败时发射 null。禁止任何其他通道暴露 Key。 */
    val aiApiKey: Flow<String?>
    suspend fun currentSnapshot(): AppSettings
    suspend fun saveAiConfig(baseUrl: String, modelName: String, apiKey: String)

    /** 2026-12-27 v10.4：auto 开关（开启=失败自动切换下一个模型；关闭=只用第一个） */
    suspend fun setAiAutoModel(enabled: Boolean) {}

    /** 2026-12-27 v10.3：保存备用模型列表（按顺序自动切换）；默认空实现便于既有测试替身 */
    suspend fun setAiModelPool(models: List<String>) {}

    // 2026-12-27 0.2.5：多模型提供商（各自 API 地址 + Key + 模型列表）
    /** 覆盖保存提供商列表（不含 Key，Key 走 [saveProviderKey]） */
    suspend fun setProviders(providers: List<com.tomato.clock.ai.AiProvider>) {}
    /** 保存某提供商的 API Key（加密）；传空串则删除该 Key */
    suspend fun saveProviderKey(providerId: String, apiKey: String) {}
    /** 解密后的全部提供商 Key（providerId → 明文） */
    suspend fun providerApiKeys(): Map<String, String> = emptyMap()
    /** 解密后的单个提供商 Key */
    suspend fun providerApiKey(providerId: String): String? = providerApiKeys()[providerId]

    /** 仅更新 API Key，不改动 baseUrl 与 model（R1 P1-7） */
    suspend fun updateApiKey(apiKey: String)

    suspend fun clearAiConfig()
    suspend fun setAiEnabled(enabled: Boolean)
    suspend fun setPomodoroDurations(focusMinutes: Int, breakMinutes: Int)
    suspend fun setDailySummary(auto: Boolean, time: String, fallbackTime: String)
    suspend fun setReminderEnabled(enabled: Boolean)
    suspend fun setFocusOptions(confirmSeconds: Int, capsuleEnabled: Boolean)
    suspend fun markOnboardingDone()
    suspend fun markBackupExported(atMillis: Long)
    suspend fun setTodoSortMode(mode: Int)

    /** 超支提醒当日去重日期（yyyy-MM-dd；016 调用，000 v1.5 第 16 个 key） */
    suspend fun setBudgetAlertDate(date: String)

    /** 专注自然结束自动完成绑定待办（023 读写，000 v1.6 第 17 个 key） */
    suspend fun setFocusAutoCompleteTodo(enabled: Boolean)

    // 2026-12-26：Health Connect / Gadgetbridge 睡眠同步
    suspend fun setHealthConnectEnabled(enabled: Boolean)
    suspend fun setHealthAutoAnalyze(enabled: Boolean)
    suspend fun setHealthLastAnalyzedDate(date: String)
    suspend fun setHealthLastWakeCheck(atMillis: Long)

    // 2026-12-27：目标分解联网检索（Tavily / 博查）
    /** 解密后的搜索 API Key；未配置时 null。 */
    val webSearchApiKey: Flow<String?>
    /** provider = off / tavily / bocha；apiKey 为空时清空已存 Key */
    suspend fun saveWebSearchConfig(provider: String, apiKey: String)

    // 2026-12-27：AI 讲题 OCR 模型（用户自配，OpenAI 兼容视觉模型）
    /** 解密后的 OCR API Key；未配置或解密失败时发射 null。禁止任何其他通道暴露 Key。 */
    val ocrApiKey: Flow<String?>
    /** 保存 OCR Base URL 与模型（均 trim）；apiKey 为空时移除已存 Key，非空时加密保存。 */
    suspend fun saveOcrConfig(baseUrl: String, model: String, apiKey: String) {}
    /** 清除 OCR Base URL、模型与加密 Key 三件套。 */
    suspend fun clearOcrConfig() {}

    // 2026-12-27 v9：重排日界线 + 自动导出
    // 说明：给出默认空实现，避免既有测试替身（FakeSettingsRepository）因新增抽象方法而全部编译失败
    /** 「一天结束时间」小时（0-23） */
    suspend fun setDayEndHour(hour: Int) {}
    /** 记录已执行负反馈的逻辑日（yyyy-MM-dd） */
    suspend fun setPlanFeedbackDay(day: String) {}
    /** 自动导出开关与间隔（天） */
    suspend fun setAutoExport(enabled: Boolean, intervalDays: Int) {}
    suspend fun markAutoExported(atMillis: Long) {}

    /** 0.4.2 严格模式开关（默认空实现，既有测试替身无需改动） */
    suspend fun setStrictModeEnabled(enabled: Boolean) {}

    /** 0.4.2 支付后自动记账开关（默认空实现，既有测试替身无需改动） */
    suspend fun setAutoRecordEnabled(enabled: Boolean) {}

    /** 0.4.23：记录一次自动记账成功捕获（用于通道健康度看板；默认空实现兼容测试替身） */
    suspend fun markPaymentCapture(channel: String, note: String, atMillis: Long) {}

    /** 0.4.23：更新检查偏好（自动检查 + 大陆镜像优先） */
    suspend fun setUpdatePrefs(autoCheck: Boolean, mirrorFirst: Boolean) {}

    /** 0.4.23：记录最近一次检查时间与已提示过的版本 */
    suspend fun markUpdateChecked(atMillis: Long, notifiedVersion: String = "") {}

    /** 0.4.26：讲题读题专用模型（默认空实现兼容测试替身） */
    suspend fun setLectureReadModel(model: String) {}

    /** 0.4.27：AI 讲题朗读倍速 */
    suspend fun setLectureSpeed(speed: Float) {}

    /** 0.4.28：用户确认已开启厂商自启动 */
    suspend fun setAutostartConfirmed(confirmed: Boolean) {}

    /** 0.4.47：护眼灰度模式总开关（默认空实现兼容测试替身） */
    suspend fun setEyeCareEnabled(enabled: Boolean) {}

    /** 0.4.47：护眼模式下是否额外轻微降低对比度 */
    suspend fun setEyeCareReduceContrast(enabled: Boolean) {}
}

class DataStoreSettingsRepository(
    private val dataStore: DataStore<Preferences>,
    private val cryptoManager: CryptoManager
) : SettingsRepository {

    override val settings: Flow<AppSettings> = dataStore.data.map { p ->
        AppSettings(
            aiBaseUrl = p[SettingsKeys.AI_BASE_URL] ?: "",
            aiModelName = p[SettingsKeys.AI_MODEL_NAME] ?: "",
            aiModelPool = com.tomato.clock.ai.ModelPool.parse(p[SettingsKeys.AI_MODEL_POOL] ?: ""),
            aiAutoModel = p[SettingsKeys.AI_AUTO_MODEL] ?: true,
            aiProviders = com.tomato.clock.ai.ProviderPool.decode(p[SettingsKeys.AI_PROVIDERS] ?: ""),
            aiEnabled = p[SettingsKeys.AI_ENABLED] ?: false,
            pomodoroFocusMinutes = p[SettingsKeys.POMODORO_FOCUS_MINUTES] ?: 25,
            pomodoroBreakMinutes = p[SettingsKeys.POMODORO_BREAK_MINUTES] ?: 5,
            dailySummaryTime = p[SettingsKeys.DAILY_SUMMARY_TIME] ?: "21:30",
            dailySummaryFallbackTime = p[SettingsKeys.DAILY_SUMMARY_FALLBACK_TIME] ?: "07:00",
            dailySummaryAuto = p[SettingsKeys.DAILY_SUMMARY_AUTO] ?: true,
            reminderEnabled = p[SettingsKeys.REMINDER_ENABLED] ?: true,
            focusConfirmSeconds = p[SettingsKeys.FOCUS_CONFIRM_SECONDS] ?: 3,
            focusCapsuleEnabled = p[SettingsKeys.FOCUS_CAPSULE_ENABLED] ?: true,
            onboardingDone = p[SettingsKeys.ONBOARDING_DONE] ?: false,
            backupLastExportAt = p[SettingsKeys.BACKUP_LAST_EXPORT_AT] ?: 0,
            todoSortMode = p[SettingsKeys.TODO_SORT_MODE] ?: 0,
            budgetAlertDate = p[SettingsKeys.BUDGET_ALERT_DATE] ?: "",
            focusAutoCompleteTodo = p[SettingsKeys.FOCUS_AUTO_COMPLETE_TODO] ?: true,
            healthConnectEnabled = p[SettingsKeys.HEALTH_CONNECT_ENABLED] ?: false,
            healthAutoAnalyze = p[SettingsKeys.HEALTH_AUTO_ANALYZE] ?: true,
            healthLastAnalyzedDate = p[SettingsKeys.HEALTH_LAST_ANALYZED_DATE] ?: "",
            healthLastWakeCheck = p[SettingsKeys.HEALTH_LAST_WAKE_CHECK] ?: 0L,
            webSearchProvider = p[SettingsKeys.WEB_SEARCH_PROVIDER] ?: "auto",
            dayEndHour = p[SettingsKeys.DAY_END_HOUR] ?: 4,
            planFeedbackDay = p[SettingsKeys.PLAN_FEEDBACK_DAY] ?: "",
            autoExportEnabled = p[SettingsKeys.AUTO_EXPORT_ENABLED] ?: false,
            autoExportIntervalDays = p[SettingsKeys.AUTO_EXPORT_INTERVAL_DAYS] ?: 7,
            autoExportLastAt = p[SettingsKeys.AUTO_EXPORT_LAST_AT] ?: 0L,
            ocrBaseUrl = p[SettingsKeys.OCR_BASE_URL] ?: "",
            ocrModel = p[SettingsKeys.OCR_MODEL] ?: "",
            strictModeEnabled = p[SettingsKeys.STRICT_MODE_ENABLED] ?: false,
            autoRecordEnabled = p[SettingsKeys.AUTO_RECORD_ENABLED] ?: false,
            paymentLastCaptureAt = p[SettingsKeys.PAYMENT_LAST_CAPTURE_AT] ?: 0L,
            paymentLastCaptureChannel = p[SettingsKeys.PAYMENT_LAST_CAPTURE_CHANNEL] ?: "",
            paymentLastCaptureNote = p[SettingsKeys.PAYMENT_LAST_CAPTURE_NOTE] ?: "",
            paymentAutoRecordCount = p[SettingsKeys.PAYMENT_AUTO_RECORD_COUNT] ?: 0,
            updateAutoCheck = p[SettingsKeys.UPDATE_AUTO_CHECK] ?: true,
            updateMirrorFirst = p[SettingsKeys.UPDATE_MIRROR_FIRST] ?: true,
            updateLastCheckAt = p[SettingsKeys.UPDATE_LAST_CHECK_AT] ?: 0L,
            updateLastNotifiedVersion = p[SettingsKeys.UPDATE_LAST_NOTIFIED_VERSION] ?: "",
            lectureReadModel = p[SettingsKeys.LECTURE_READ_MODEL] ?: "",
            lectureSpeed = (p[SettingsKeys.LECTURE_SPEED] ?: 1f).coerceIn(0.5f, 3f),
            autostartConfirmed = p[SettingsKeys.AUTOSTART_CONFIRMED] ?: false,
            eyeCareEnabled = p[SettingsKeys.EYE_CARE_ENABLED] ?: false,
            eyeCareReduceContrast = p[SettingsKeys.EYE_CARE_REDUCE_CONTRAST] ?: false
        )
    }

    override val webSearchApiKey: Flow<String?> = dataStore.data
        .map { p ->
            val cipher = p[SettingsKeys.WEB_SEARCH_API_KEY_CIPHER] ?: ""
            if (cipher.isEmpty()) null else cryptoManager.decrypt(cipher)
        }
        .distinctUntilChanged()

    override suspend fun saveWebSearchConfig(provider: String, apiKey: String) {
        dataStore.edit { p ->
            p[SettingsKeys.WEB_SEARCH_PROVIDER] = provider
            if (apiKey.isBlank()) {
                p.remove(SettingsKeys.WEB_SEARCH_API_KEY_CIPHER)
            } else {
                p[SettingsKeys.WEB_SEARCH_API_KEY_CIPHER] = cryptoManager.encrypt(apiKey)
            }
        }
    }

    override val ocrApiKey: Flow<String?> = dataStore.data
        .map { p ->
            val cipher = p[SettingsKeys.OCR_API_KEY_CIPHER] ?: ""
            if (cipher.isEmpty()) null else cryptoManager.decrypt(cipher)
        }
        .distinctUntilChanged()

    override suspend fun saveOcrConfig(baseUrl: String, model: String, apiKey: String) {
        dataStore.edit { p ->
            p[SettingsKeys.OCR_BASE_URL] = baseUrl.trim()
            p[SettingsKeys.OCR_MODEL] = model.trim()
            if (apiKey.isBlank()) {
                p.remove(SettingsKeys.OCR_API_KEY_CIPHER)
            } else {
                p[SettingsKeys.OCR_API_KEY_CIPHER] = cryptoManager.encrypt(apiKey)
            }
        }
    }

    override suspend fun clearOcrConfig() {
        dataStore.edit { p ->
            p.remove(SettingsKeys.OCR_BASE_URL)
            p.remove(SettingsKeys.OCR_MODEL)
            p.remove(SettingsKeys.OCR_API_KEY_CIPHER)
        }
    }

    override val aiApiKey: Flow<String?> = dataStore.data
        .map { p ->
            val cipher = p[SettingsKeys.AI_API_KEY_CIPHER] ?: ""
            if (cipher.isEmpty()) null else cryptoManager.decrypt(cipher)
        }
        .distinctUntilChanged()

    override suspend fun currentSnapshot(): AppSettings = settings.first()

    override suspend fun saveAiConfig(baseUrl: String, modelName: String, apiKey: String) {
        dataStore.edit { p ->
            p[SettingsKeys.AI_BASE_URL] = baseUrl
            p[SettingsKeys.AI_MODEL_NAME] = modelName
            p[SettingsKeys.AI_API_KEY_CIPHER] = cryptoManager.encrypt(apiKey)
        }
    }

    override suspend fun setAiModelPool(models: List<String>) {
        dataStore.edit { p ->
            p[SettingsKeys.AI_MODEL_POOL] = com.tomato.clock.ai.ModelPool.encode(models)
        }
    }

    override suspend fun setAiAutoModel(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.AI_AUTO_MODEL] = enabled }
    }

    override suspend fun setProviders(providers: List<com.tomato.clock.ai.AiProvider>) {
        dataStore.edit { it[SettingsKeys.AI_PROVIDERS] = com.tomato.clock.ai.ProviderPool.encode(providers) }
    }

    override suspend fun saveProviderKey(providerId: String, apiKey: String) {
        dataStore.edit { p ->
            val keys = com.tomato.clock.ai.ProviderPool
                .decodeKeys(p[SettingsKeys.AI_PROVIDER_KEYS] ?: "").toMutableMap()
            if (apiKey.isBlank()) keys.remove(providerId)
            else keys[providerId] = cryptoManager.encrypt(apiKey)
            p[SettingsKeys.AI_PROVIDER_KEYS] = com.tomato.clock.ai.ProviderPool.encodeKeys(keys)
        }
    }

    override suspend fun providerApiKeys(): Map<String, String> {
        val raw = dataStore.data.first()[SettingsKeys.AI_PROVIDER_KEYS] ?: ""
        return com.tomato.clock.ai.ProviderPool.decodeKeys(raw)
            .mapNotNull { (id, cipher) -> cryptoManager.decrypt(cipher)?.let { id to it } }
            .toMap()
    }

    override suspend fun updateApiKey(apiKey: String) {        val cipher = if (apiKey.isBlank()) "" else cryptoManager.encrypt(apiKey)
        dataStore.edit { p -> p[SettingsKeys.AI_API_KEY_CIPHER] = cipher }
    }

    override suspend fun clearAiConfig() {
        dataStore.edit { p ->
            p.remove(SettingsKeys.AI_BASE_URL)
            p.remove(SettingsKeys.AI_MODEL_NAME)
            p.remove(SettingsKeys.AI_MODEL_POOL)
            p.remove(SettingsKeys.AI_PROVIDERS)
            p.remove(SettingsKeys.AI_PROVIDER_KEYS)
            p.remove(SettingsKeys.AI_API_KEY_CIPHER)
            p[SettingsKeys.AI_ENABLED] = false
        }
    }

    override suspend fun setAiEnabled(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.AI_ENABLED] = enabled }
    }

    override suspend fun setPomodoroDurations(focusMinutes: Int, breakMinutes: Int) {
        dataStore.edit { p ->
            p[SettingsKeys.POMODORO_FOCUS_MINUTES] = focusMinutes
            p[SettingsKeys.POMODORO_BREAK_MINUTES] = breakMinutes
        }
    }

    override suspend fun setDailySummary(auto: Boolean, time: String, fallbackTime: String) {
        dataStore.edit { p ->
            p[SettingsKeys.DAILY_SUMMARY_AUTO] = auto
            p[SettingsKeys.DAILY_SUMMARY_TIME] = time
            p[SettingsKeys.DAILY_SUMMARY_FALLBACK_TIME] = fallbackTime
        }
    }

    override suspend fun setReminderEnabled(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.REMINDER_ENABLED] = enabled }
    }

    override suspend fun setFocusOptions(confirmSeconds: Int, capsuleEnabled: Boolean) {
        dataStore.edit { p ->
            p[SettingsKeys.FOCUS_CONFIRM_SECONDS] = confirmSeconds
            p[SettingsKeys.FOCUS_CAPSULE_ENABLED] = capsuleEnabled
        }
    }

    override suspend fun markOnboardingDone() {
        dataStore.edit { it[SettingsKeys.ONBOARDING_DONE] = true }
    }

    override suspend fun markBackupExported(atMillis: Long) {
        dataStore.edit { it[SettingsKeys.BACKUP_LAST_EXPORT_AT] = atMillis }
    }

    override suspend fun setTodoSortMode(mode: Int) {
        dataStore.edit { it[SettingsKeys.TODO_SORT_MODE] = mode.coerceIn(0, 1) }
    }

    override suspend fun setBudgetAlertDate(date: String) {
        dataStore.edit { it[SettingsKeys.BUDGET_ALERT_DATE] = date }
    }

    override suspend fun setFocusAutoCompleteTodo(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.FOCUS_AUTO_COMPLETE_TODO] = enabled }
    }

    override suspend fun setHealthConnectEnabled(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.HEALTH_CONNECT_ENABLED] = enabled }
    }

    override suspend fun setHealthAutoAnalyze(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.HEALTH_AUTO_ANALYZE] = enabled }
    }

    override suspend fun setHealthLastAnalyzedDate(date: String) {
        dataStore.edit { it[SettingsKeys.HEALTH_LAST_ANALYZED_DATE] = date }
    }

    override suspend fun setHealthLastWakeCheck(atMillis: Long) {
        dataStore.edit { it[SettingsKeys.HEALTH_LAST_WAKE_CHECK] = atMillis }
    }

    override suspend fun setDayEndHour(hour: Int) {
        dataStore.edit { it[SettingsKeys.DAY_END_HOUR] = hour.coerceIn(0, 23) }
    }

    override suspend fun setPlanFeedbackDay(day: String) {
        dataStore.edit { it[SettingsKeys.PLAN_FEEDBACK_DAY] = day }
    }

    override suspend fun setAutoExport(enabled: Boolean, intervalDays: Int) {
        dataStore.edit { p ->
            p[SettingsKeys.AUTO_EXPORT_ENABLED] = enabled
            p[SettingsKeys.AUTO_EXPORT_INTERVAL_DAYS] = intervalDays.coerceIn(1, 30)
        }
    }

    override suspend fun markAutoExported(atMillis: Long) {
        dataStore.edit { it[SettingsKeys.AUTO_EXPORT_LAST_AT] = atMillis }
    }

    override suspend fun setStrictModeEnabled(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.STRICT_MODE_ENABLED] = enabled }
    }

    override suspend fun setAutoRecordEnabled(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.AUTO_RECORD_ENABLED] = enabled }
    }

    override suspend fun markPaymentCapture(channel: String, note: String, atMillis: Long) {
        dataStore.edit { p ->
            p[SettingsKeys.PAYMENT_LAST_CAPTURE_AT] = atMillis
            p[SettingsKeys.PAYMENT_LAST_CAPTURE_CHANNEL] = channel.take(16)
            p[SettingsKeys.PAYMENT_LAST_CAPTURE_NOTE] = note.take(60)
            p[SettingsKeys.PAYMENT_AUTO_RECORD_COUNT] = (p[SettingsKeys.PAYMENT_AUTO_RECORD_COUNT] ?: 0) + 1
        }
    }

    override suspend fun setUpdatePrefs(autoCheck: Boolean, mirrorFirst: Boolean) {
        dataStore.edit { p ->
            p[SettingsKeys.UPDATE_AUTO_CHECK] = autoCheck
            p[SettingsKeys.UPDATE_MIRROR_FIRST] = mirrorFirst
        }
    }

    override suspend fun markUpdateChecked(atMillis: Long, notifiedVersion: String) {
        dataStore.edit { p ->
            p[SettingsKeys.UPDATE_LAST_CHECK_AT] = atMillis
            if (notifiedVersion.isNotBlank()) p[SettingsKeys.UPDATE_LAST_NOTIFIED_VERSION] = notifiedVersion
        }
    }

    override suspend fun setLectureReadModel(model: String) {
        dataStore.edit { it[SettingsKeys.LECTURE_READ_MODEL] = model.trim().take(80) }
    }

    override suspend fun setLectureSpeed(speed: Float) {
        dataStore.edit { it[SettingsKeys.LECTURE_SPEED] = speed.coerceIn(0.5f, 3f) }
    }

    override suspend fun setAutostartConfirmed(confirmed: Boolean) {
        dataStore.edit { it[SettingsKeys.AUTOSTART_CONFIRMED] = confirmed }
    }

    override suspend fun setEyeCareEnabled(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.EYE_CARE_ENABLED] = enabled }
    }

    override suspend fun setEyeCareReduceContrast(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.EYE_CARE_REDUCE_CONTRAST] = enabled }
    }
}
