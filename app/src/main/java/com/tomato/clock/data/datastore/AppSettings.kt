package com.tomato.clock.data.datastore

/** 快照对象。默认值 = 000 §4.3 各 key 的默认值。刻意不包含 Key 明文/密文字段。 */
data class AppSettings(
    val aiBaseUrl: String = "",
    val aiModelName: String = "",
    /** 2026-12-27 v10.3：备用模型列表（主模型失败时按顺序自动切换） */
    val aiModelPool: List<String> = emptyList(),
    /** 2026-12-27 v10.4：auto 开关——开启后失败自动切换下一个模型；关闭只用第一个模型 */
    val aiAutoModel: Boolean = true,
    /** 2026-12-27 0.2.5：模型提供商列表（各自的 API 地址与模型；Key 单独加密存取） */
    val aiProviders: List<com.tomato.clock.ai.AiProvider> = emptyList(),
    val aiEnabled: Boolean = false,
    val pomodoroFocusMinutes: Int = 25,
    val pomodoroBreakMinutes: Int = 5,
    val dailySummaryTime: String = "21:30",
    val dailySummaryFallbackTime: String = "07:00",
    val dailySummaryAuto: Boolean = true,
    val reminderEnabled: Boolean = true,
    val focusConfirmSeconds: Int = 3,
    val focusCapsuleEnabled: Boolean = true,
    val onboardingDone: Boolean = false,
    val backupLastExportAt: Long = 0,
    val todoSortMode: Int = 0,        // 0=本地规则 1=AI（000 v1.4 第 15 个 key）
    val budgetAlertDate: String = "", // 超支提醒当日去重（000 v1.5 第 16 个 key）
    val focusAutoCompleteTodo: Boolean = true, // 专注自然结束自动完成待办（000 v1.6 第 17 个 key）
    val healthConnectEnabled: Boolean = false,   // Health Connect / Gadgetbridge 睡眠同步开关（第 18 个 key）
    val healthAutoAnalyze: Boolean = true,       // 识别起床后自动分析并通知（第 19 个 key）
    val healthLastAnalyzedDate: String = "",     // 起床分析去重日期 yyyy-MM-dd（第 20 个 key）
    val healthLastWakeCheck: Long = 0,           // 上次起床检查时刻，排程兜底（第 21 个 key）
    val webSearchProvider: String = "auto",      // 联网检索 auto(免Key多源)/jina/tavily/bocha/off（第 22 个 key）
    // 2026-12-27 v9：重排锚点、自动导出
    val dayEndHour: Int = 4,                     // 「一天结束时间」小时（0-23），默认 04:00
    val planFeedbackDay: String = "",            // 已执行负反馈的逻辑日（yyyy-MM-dd），跨日去重
    val autoExportEnabled: Boolean = false,      // 自动导出学习数据（JSON）
    val autoExportIntervalDays: Int = 7,         // 自动导出间隔
    val autoExportLastAt: Long = 0,              // 上次自动导出时刻
    // 2026-12-27：AI 讲题 OCR 模型（用户自配，OpenAI 兼容 /chat/completions；Key 只以密文单独存取）
    val ocrBaseUrl: String = "",
    val ocrModel: String = "",
    /** 0.4.2 严格模式：未完成今日待办前固定应用、禁止退出（0.4.4 起往期遗留不拦人） */
    val strictModeEnabled: Boolean = false,
    /** 0.4.2 支付后自动记账（通知监听 + 无障碍两条通道，默认关闭） */
    val autoRecordEnabled: Boolean = false,
    /** 0.4.23：自动记账通道健康度——最近一次成功捕获的时间/渠道/脱敏摘要与累计笔数 */
    val paymentLastCaptureAt: Long = 0,
    val paymentLastCaptureChannel: String = "",
    val paymentLastCaptureNote: String = "",
    val paymentAutoRecordCount: Int = 0,
    /** 0.4.23：自动检测更新与大陆镜像优先 */
    val updateAutoCheck: Boolean = true,
    val updateMirrorFirst: Boolean = true,
    val updateLastCheckAt: Long = 0,
    val updateLastNotifiedVersion: String = "",
    /** 0.4.26：讲题读题专用模型名（留空 = 跟随会话模型）；读图能力通常与聊天模型不同 */
    val lectureReadModel: String = "",
    /** 0.4.27：AI 讲题朗读倍速（0.5–3.0） */
    val lectureSpeed: Float = 1f,
    /** 0.4.28：用户已在厂商自启动页面确认开启 */
    val autostartConfirmed: Boolean = false,
    /** 0.4.47：护眼灰度模式（本应用灰度 + 降亮度；其他应用用悬浮窗遮罩） */
    val eyeCareEnabled: Boolean = false,
    /** 0.4.47：护眼模式下进一步轻微降低对比度 */
    val eyeCareReduceContrast: Boolean = false
)
