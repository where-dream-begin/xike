package com.tomato.clock.data.datastore

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/** key 名与 000 §4.3 表逐项对应，禁止增删改 */
object SettingsKeys {
    val AI_BASE_URL = stringPreferencesKey("ai_base_url")
    val AI_MODEL_NAME = stringPreferencesKey("ai_model_name")
    // 2026-12-27 v10.3：备用模型清单（换行分隔），主模型失败时按顺序自动切换
    val AI_MODEL_POOL = stringPreferencesKey("ai_model_pool")
    // 2026-12-27 v10.4：auto 开关（失败自动切换模型）
    val AI_AUTO_MODEL = booleanPreferencesKey("ai_auto_model")
    val AI_API_KEY_CIPHER = stringPreferencesKey("ai_api_key_cipher")
    // 2026-12-27 0.2.5：模型提供商列表（JSON，不含 Key）与各提供商 Key 密文映射（JSON）
    val AI_PROVIDERS = stringPreferencesKey("ai_providers")
    val AI_PROVIDER_KEYS = stringPreferencesKey("ai_provider_keys")
    val AI_ENABLED = booleanPreferencesKey("ai_enabled")
    val POMODORO_FOCUS_MINUTES = intPreferencesKey("pomodoro_focus_minutes")
    val POMODORO_BREAK_MINUTES = intPreferencesKey("pomodoro_break_minutes")
    val DAILY_SUMMARY_TIME = stringPreferencesKey("daily_summary_time")
    val DAILY_SUMMARY_FALLBACK_TIME = stringPreferencesKey("daily_summary_fallback_time")
    val DAILY_SUMMARY_AUTO = booleanPreferencesKey("daily_summary_auto")
    val REMINDER_ENABLED = booleanPreferencesKey("reminder_enabled")
    val FOCUS_CONFIRM_SECONDS = intPreferencesKey("focus_confirm_seconds")
    val FOCUS_CAPSULE_ENABLED = booleanPreferencesKey("focus_capsule_enabled")
    val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    val BACKUP_LAST_EXPORT_AT = longPreferencesKey("backup_last_export_at")
    val TODO_SORT_MODE = intPreferencesKey("todo_sort_mode")
    val BUDGET_ALERT_DATE = stringPreferencesKey("budget_alert_date")
    val FOCUS_AUTO_COMPLETE_TODO = booleanPreferencesKey("focus_auto_complete_todo")
    // 2026-12-26：Health Connect / Gadgetbridge 睡眠同步（新增 key，不改动既有 key）
    val HEALTH_CONNECT_ENABLED = booleanPreferencesKey("health_connect_enabled")
    val HEALTH_AUTO_ANALYZE = booleanPreferencesKey("health_auto_analyze")
    val HEALTH_LAST_ANALYZED_DATE = stringPreferencesKey("health_last_analyzed_date")
    val HEALTH_LAST_WAKE_CHECK = longPreferencesKey("health_last_wake_check")
    // 2026-12-27：AI 分解目标时的联网检索（Tavily / 博查），不填 key 时不联网
    val WEB_SEARCH_PROVIDER = stringPreferencesKey("web_search_provider")
    val WEB_SEARCH_API_KEY_CIPHER = stringPreferencesKey("web_search_api_key_cipher")
    // 2026-12-27 v9：重排日界线 + 自动导出
    val DAY_END_HOUR = intPreferencesKey("day_end_hour")
    val PLAN_FEEDBACK_DAY = stringPreferencesKey("plan_feedback_day")
    val AUTO_EXPORT_ENABLED = booleanPreferencesKey("auto_export_enabled")
    val AUTO_EXPORT_INTERVAL_DAYS = intPreferencesKey("auto_export_interval_days")
    val AUTO_EXPORT_LAST_AT = longPreferencesKey("auto_export_last_at")
    // 2026-12-27：AI 讲题 OCR 模型（用户自配；Key 只存密文）
    val OCR_BASE_URL = stringPreferencesKey("ocr_base_url")
    val OCR_MODEL = stringPreferencesKey("ocr_model")
    val OCR_API_KEY_CIPHER = stringPreferencesKey("ocr_api_key_cipher")
    // 0.4.2 严格模式开关（0.4.4 起：未完成今日待办前禁止退出应用）
    val STRICT_MODE_ENABLED = booleanPreferencesKey("strict_mode_enabled")
    // 0.4.2 支付后自动记账（通知监听 / 无障碍读到支付宝·微信付款成功即入账）
    val AUTO_RECORD_ENABLED = booleanPreferencesKey("auto_record_enabled")
    // 0.4.26：讲题读题专用模型（留空 = 跟随当前会话模型）
    val LECTURE_READ_MODEL = stringPreferencesKey("lecture_read_model")
    // 0.4.27：AI 讲题朗读倍速（0.5–3.0，1.0 = 原速）
    val LECTURE_SPEED = floatPreferencesKey("lecture_speed")
    // 0.4.28：厂商自启动设置无法程序化查询，由用户在厂商页面开启后手动确认
    val AUTOSTART_CONFIRMED = booleanPreferencesKey("autostart_confirmed")
    // 0.4.23：自动记账通道健康度
    val PAYMENT_LAST_CAPTURE_AT = longPreferencesKey("payment_last_capture_at")
    val PAYMENT_LAST_CAPTURE_CHANNEL = stringPreferencesKey("payment_last_capture_channel")
    val PAYMENT_LAST_CAPTURE_NOTE = stringPreferencesKey("payment_last_capture_note")
    val PAYMENT_AUTO_RECORD_COUNT = intPreferencesKey("payment_auto_record_count")
    // 0.4.23：自动检测更新与大陆镜像优先
    val UPDATE_AUTO_CHECK = booleanPreferencesKey("update_auto_check")
    val UPDATE_MIRROR_FIRST = booleanPreferencesKey("update_mirror_first")
    val UPDATE_LAST_CHECK_AT = longPreferencesKey("update_last_check_at")
    val UPDATE_LAST_NOTIFIED_VERSION = stringPreferencesKey("update_last_notified_version")
    // 0.4.47：护眼灰度模式（本应用灰度渲染 + 其他应用悬浮窗遮罩）
    val EYE_CARE_ENABLED = booleanPreferencesKey("eye_care_enabled")
    val EYE_CARE_REDUCE_CONTRAST = booleanPreferencesKey("eye_care_reduce_contrast")
}
