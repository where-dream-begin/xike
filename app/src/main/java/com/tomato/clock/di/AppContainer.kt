package com.tomato.clock.di

import android.content.Context
import androidx.room.Room
import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiClientImpl
import com.tomato.clock.data.backup.BackupManager
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.datastore.AndroidKeystoreCryptoManager
import com.tomato.clock.data.datastore.DataStoreSettingsRepository
import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.datastore.settingsDataStore
import com.tomato.clock.data.repository.SubjectRepository
import com.tomato.clock.data.repository.SubjectRepositoryImpl
import com.tomato.clock.data.repository.WorkspaceRepository
import com.tomato.clock.data.repository.WorkspaceRepositoryImpl
import com.tomato.clock.domain.analyze.AdjustmentExecutor
import com.tomato.clock.domain.analyze.ButlerReviewGenerator
import com.tomato.clock.domain.analyze.ButlerReviewRunner
import com.tomato.clock.domain.analyze.ReviewFactsLoader
import com.tomato.clock.domain.chat.ContextAssembler
import com.tomato.clock.domain.state.StateUpdater
import com.tomato.clock.domain.termux.CommandPipeline
import com.tomato.clock.domain.termux.InstalledAppResolver
import com.tomato.clock.domain.termux.TermuxAiAdvisor
import com.tomato.clock.domain.termux.TermuxCommandExecutor
import com.tomato.clock.domain.workspace.TodoWorkspaceArchiver
import kotlinx.coroutines.flow.first

interface AppContainerProvider {
    val container: AppContainer
}

class AppContainer(private val context: Context) {

    // 002-018 各模块文档以「追加 lazy val」方式扩展本类
    // 禁止修改/删除已有成员，只允许在类体末尾追加

    /** Room 数据库单例（000 §3.2：lazy 构造，仅装配不含业务逻辑） */
    private val database: AppDatabase by lazy {
        Room.databaseBuilder(context, AppDatabase::class.java, "tomato.db")
            .addMigrations(
                AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12, AppDatabase.MIGRATION_12_13,
                AppDatabase.MIGRATION_13_14, AppDatabase.MIGRATION_14_15, AppDatabase.MIGRATION_15_16
            )
            .build()
    }

    /** 功能域子容器（002 T17 拆分；settingsRepository 由 003 T5 追加到本类） */
    val pomodoroContainer: PomodoroContainer by lazy { PomodoroContainer(database) }
    val studyContainer: StudyContainer by lazy { StudyContainer(database) }
    val budgetContainer: BudgetContainer by lazy { BudgetContainer(database) }

    /** 设置仓储（003 T5；000 §3.2 规定 AppContainer 保留 settingsRepository） */
    val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(context.settingsDataStore, AndroidKeystoreCryptoManager())
    }

    /** AI 客户端（004 §3.3：跨功能域横向层，直接放 AppContainer 本体） */
    val aiClient: AiClient by lazy {
        AiClientImpl(
            settingsRepository,
            usageRecorder = { model, prompt, completion, ok, now ->
                aiUsageRepository.record(model, prompt, completion, ok, now)
            },
            // 0.4.16：配置里缺模型模态时按随包 models.dev 目录补齐，避免视觉模型被误判为纯文本
            capabilityCatalog = { com.tomato.clock.ai.ModelCapabilityCatalog.forApp(context) }
        )
    }

    /** 备份管理器（018 追加；000 §3.2 允许的 lazy val 扩展） */
    val backupManager: BackupManager by lazy {
        BackupManager(context, database, settingsRepository)
    }

    /** 融合升级：todospace / subjectspace / 全局知识库文档仓储 */
    val workspaceRepository: WorkspaceRepository by lazy { WorkspaceRepositoryImpl(database.workspaceDao()) }

    /** 0.4.9：可新建、改名并把文档拖入的学科空间 */
    val subjectRepository: SubjectRepository by lazy {
        SubjectRepositoryImpl(database, database.subjectDao(), database.workspaceDao())
    }

    /** 021 对话上下文装配（跨域装配放 AppContainer，只装配不含逻辑；E-057） */
    val contextAssembler: ContextAssembler by lazy {
        ContextAssembler(
            todoRepository = pomodoroContainer.todoRepository,
            goalRepository = pomodoroContainer.goalRepository,
            chatRepository = pomodoroContainer.chatRepository,
            reportRepository = studyContainer.studyReportRepository,
            pomodoroRepository = pomodoroContainer.pomodoroRepository,
            sleepRepository = pomodoroContainer.sleepRepository,
            budgetRepository = budgetContainer.budgetRepository,
            userStateRepository = studyContainer.userStateRepository,
            workspaceRepository = workspaceRepository,
            notePhotoRepository = studyContainer.notePhotoRepository,
            // 2026-12-27：健康 AI 读取实时快照
            healthSnapshotProvider = { healthSnapshotStore.snapshot.first() },
            knowledgeRepository = pomodoroContainer.knowledgeRepository,
            reviewCardRepository = studyContainer.reviewCardRepository,
            reviewLogRepository = studyContainer.reviewLogRepository,
            memoryRepository = aiMemoryRepository
        )
    }

    /** 022 §3.3 画像更新器（三源事件接线；跨域装配放 AppContainer，只装配不含逻辑） */
    val stateUpdater: StateUpdater by lazy {
        StateUpdater(
            userStateRepository = studyContainer.userStateRepository,
            todoRepository = pomodoroContainer.todoRepository,
            pomodoroRepository = pomodoroContainer.pomodoroRepository,
            now = { System.currentTimeMillis() },
            chatRepository = pomodoroContainer.chatRepository,
            // 0.4.10：画像重建的事实源（目标风险 / 睡眠 / 月支出实时入模）
            goalRepository = pomodoroContainer.goalRepository,
            sleepRepository = pomodoroContainer.sleepRepository,
            budgetRepository = budgetContainer.budgetRepository,
            // 0.4.12：记忆 / 能力 / 综合评定
            knowledgeRepository = pomodoroContainer.knowledgeRepository,
            reviewCardRepository = studyContainer.reviewCardRepository,
            reviewLogRepository = studyContainer.reviewLogRepository,
            memoryRepository = aiMemoryRepository
        )
    }

    /** 025 §3.1 复盘事实只读聚合 */
    val reviewFactsLoader: ReviewFactsLoader by lazy {
        ReviewFactsLoader(
            todoRepository = pomodoroContainer.todoRepository,
            pomodoroRepository = pomodoroContainer.pomodoroRepository,
            sleepRepository = pomodoroContainer.sleepRepository,
            budgetRepository = budgetContainer.budgetRepository,
            userStateRepository = studyContainer.userStateRepository,
            cmdAuditRepository = studyContainer.cmdAuditRepository
        )
    }

    /** 025 T3：014 生成链成功后串接 ButlerReview（AI 失败回退本地规则） */
    val butlerReviewRunner: ButlerReviewRunner by lazy {
        ButlerReviewRunner { ts ->
            ButlerReviewGenerator(aiClient, reviewFactsLoader.collect(ts)).generate(ts)
        }
    }

    /** 025 §3.2 用户确认后的计划调整执行器 */
    val adjustmentExecutor: AdjustmentExecutor by lazy {
        AdjustmentExecutor(pomodoroContainer.todoRepository)
    }

    /** 024 §3.1 Termux 执行器（只装配不含逻辑） */
    val termuxCommandExecutor: TermuxCommandExecutor by lazy { TermuxCommandExecutor(context) }

    /** 024 §3.3 AI 命令规划 + 本地应用解析回退 */
    val termuxAiAdvisor: TermuxAiAdvisor by lazy {
        TermuxAiAdvisor(
            aiClient = aiClient,
            resolveAppComponent = { name -> InstalledAppResolver(context).resolve(name) }
        )
    }

    /** 024 §3.4 命令管线（分级 → 确认 → 执行 → 审计 → 画像） */
    val commandPipeline: CommandPipeline by lazy {
        CommandPipeline(
            executor = termuxCommandExecutor,
            audit = studyContainer.cmdAuditRepository,
            stateUpdater = stateUpdater,
            now = { System.currentTimeMillis() }
        )
    }

    /** 融合升级：待办完成 → todospace + 对话总结成 MD 知识文档（AI 润色失败自动本地总结） */
    val todoWorkspaceArchiver: TodoWorkspaceArchiver by lazy {
        TodoWorkspaceArchiver(
            workspaceRepository = workspaceRepository,
            todoRepository = pomodoroContainer.todoRepository,
            chatRepository = pomodoroContainer.chatRepository,
            pomodoroRepository = pomodoroContainer.pomodoroRepository,
            aiClient = aiClient
        )
    }

    // —— 2026-12-27 健康（原作息）——

    /** Health Connect 网关（只读睡眠/步数/心率/卡路里） */
    val healthConnectGateway: com.tomato.clock.service.health.HealthConnectGateway by lazy {
        com.tomato.clock.service.health.HealthConnectGateway(context)
    }

    /** 健康数据快照（独立 DataStore，不与设置/API Key 混写） */
    val healthSnapshotStore: com.tomato.clock.service.health.HealthSnapshotStore by lazy {
        com.tomato.clock.service.health.HealthSnapshotStore(context)
    }

    /** 健康同步：读 Health Connect → 快照 + 作息记录（前台轮询与后台闹钟共用） */
    val healthSyncRunner: com.tomato.clock.service.health.HealthSyncRunner by lazy {
        com.tomato.clock.service.health.HealthSyncRunner(
            gateway = healthConnectGateway,
            store = healthSnapshotStore,
            sleepRepository = pomodoroContainer.sleepRepository
        )
    }

    /** 清空所有业务数据（保留 DataStore 中的 AI 配置与 API Key） */
    val dataResetRunner: com.tomato.clock.data.repository.DataResetRunner by lazy {
        com.tomato.clock.data.repository.DataResetRunner(context, database, healthSnapshotStore)
    }

    /** 目标分解联网检索（Tavily / 博查；未配置时返回 Disabled，流程自动回退） */
    val webSearchClient: com.tomato.clock.ai.web.WebSearchClient by lazy {
        com.tomato.clock.ai.web.CachedWebSearchClient(
            com.tomato.clock.ai.web.WebSearchClientImpl(settingsRepository),
            searchCacheRepository
        )
    }

    // —— 2026-12-27 v9：检索缓存 / AI 用量 / 自动导出 ——

    /** 检索缓存（同一知识点跨目标复用，默认 7 天） */
    val searchCacheRepository: com.tomato.clock.data.repository.SearchCacheRepository by lazy {
        com.tomato.clock.data.repository.SearchCacheRepositoryImpl(database.searchCacheDao())
    }

    /** AI 用量记录（设置页「AI 用量」卡读取） */
    val aiUsageRepository: com.tomato.clock.data.repository.AiUsageRepository by lazy {
        com.tomato.clock.data.repository.AiUsageRepositoryImpl(database.aiUsageDao())
    }

    /** 学习数据自动导出（JSON 到 App 外部文件目录，保留最近 5 份） */
    val dataExporter: com.tomato.clock.data.export.DataExporter by lazy {
        com.tomato.clock.data.export.DataExporter(context, database)
    }

    val dataExportRunner: com.tomato.clock.data.export.DataExportRunner by lazy {
        com.tomato.clock.data.export.DataExportRunner(dataExporter, settingsRepository)
    }

    /** 目标负反馈执行器（跨日重排 / 每日总结共用） */    val planFeedbackRunner: com.tomato.clock.domain.goal.DailyPlanFeedbackRunner by lazy {
        com.tomato.clock.domain.goal.DailyPlanFeedbackRunner(
            goalRepository = pomodoroContainer.goalRepository,
            todoRepository = pomodoroContainer.todoRepository,
            planRepository = pomodoroContainer.goalPlanRepository,
            knowledgeRepository = pomodoroContainer.knowledgeRepository,
            replanLogRepository = pomodoroContainer.replanLogRepository
        )
    }

    /** 跨日重排锚点：首次打开 App 时判断是否已跨过「一天结束时间」 */
    val planRolloverRunner: com.tomato.clock.domain.goal.PlanRolloverRunner by lazy {
        com.tomato.clock.domain.goal.PlanRolloverRunner(settingsRepository, planFeedbackRunner)
    }

    // —— 2026-12-27 0.2.11 对话工具桥（感知 / 执行 / 记忆）——
    val aiMemoryRepository: com.tomato.clock.data.repository.AiMemoryRepository by lazy {
        com.tomato.clock.data.repository.AiMemoryRepositoryImpl(database.aiMemoryDao())
    }
    val chatDeviceStatusProvider: com.tomato.clock.domain.chat.tools.DeviceStatusProvider by lazy {
        com.tomato.clock.service.chat.AndroidDeviceStatusProvider(context)
    }
    val chatHealthFactsProvider: com.tomato.clock.domain.chat.tools.HealthFactsProvider by lazy {
        com.tomato.clock.service.chat.HealthConnectFactsProvider(healthConnectGateway) { System.currentTimeMillis() }
    }
    val chatCalendarGateway: com.tomato.clock.domain.chat.tools.CalendarGateway by lazy {
        com.tomato.clock.service.chat.AndroidCalendarGateway(context)
    }
    val chatAlarmGateway: com.tomato.clock.domain.chat.tools.AlarmGateway by lazy {
        com.tomato.clock.service.chat.AndroidAlarmGateway(context)
    }
    val chatNoteStore: com.tomato.clock.domain.chat.tools.NoteStore by lazy {
        com.tomato.clock.domain.chat.tools.FileNoteStore(java.io.File(context.filesDir, "notes"))
    }
    val chatFocusStarter: com.tomato.clock.domain.chat.tools.FocusStarter by lazy {
        com.tomato.clock.service.chat.AndroidFocusStarter(context, pomodoroContainer.pomodoroRepository) {
            System.currentTimeMillis()
        }
    }
    val chatWidgetRefresher: com.tomato.clock.domain.chat.tools.WidgetRefresher by lazy {
        com.tomato.clock.service.chat.AndroidWidgetRefresher(context)
    }

    /** 0.4.37：Activity 级 PomodoroViewModel 注册点（供 AI 工具控制开始/停止专注） */
    @Volatile
    private var pomodoroVmRef: com.tomato.clock.domain.pomodoro.PomodoroViewModel? = null
    fun attachPomodoroViewModel(vm: com.tomato.clock.domain.pomodoro.PomodoroViewModel) {
        pomodoroVmRef = vm
    }
    val chatPomodoroController: com.tomato.clock.domain.chat.tools.PomodoroController by lazy {
        com.tomato.clock.service.chat.AndroidPomodoroController(
            todoRepository = pomodoroContainer.todoRepository,
            pomodoroRepository = pomodoroContainer.pomodoroRepository,
            focusStarter = chatFocusStarter
        ) { pomodoroVmRef }
    }

    // —— 0.3.0：AI 讲题（OCR 用户自配；主 AI 做规范化/备课/讲解；联网检索沿用现有 WebSearchClient）——
    val lectureOcrClient: com.tomato.clock.domain.lecture.OcrClient by lazy {
        com.tomato.clock.domain.lecture.OcrClientImpl(settingsRepository)
    }
    val lecturePipeline: com.tomato.clock.domain.lecture.LecturePipeline by lazy {
        com.tomato.clock.domain.lecture.LecturePipeline(
            aiClient = aiClient,
            webSearchClient = webSearchClient,
            ocrClient = lectureOcrClient,
            now = { System.currentTimeMillis() },
            // 0.4.26：设置里指定的「读题模型」优先；留空时回退到会话继承模型
            readModel = {
                settingsRepository.currentSnapshot().lectureReadModel.trim()
                    .takeIf { it.isNotEmpty() }
                    ?.let { com.tomato.clock.ai.AiModelSelection(model = it) }
            },
            // 0.4.35：备课/追问时检索学生本人错题本与复习卡片
            personalKnowledge = com.tomato.clock.domain.lecture.PersonalKnowledgeBase(
                reviewCardRepository = studyContainer.reviewCardRepository
            ),
            // 0.4.34：独立复算校验（不看参考答案再解一遍）
            answerChecker = com.tomato.clock.domain.lecture.AiAnswerChecker(aiClient),
            // 0.4.61：AI 错误库（同类错误去重持久化，下次同步骤先注入避坑提示）
            errorLibrary = com.tomato.clock.ai.AiErrorLibrary(
                file = com.tomato.clock.ai.AiErrorLibrary.fileIn(context)
            )
        )
    }

    // —— 0.4.66：讲题断点落盘（进程被杀后恢复断点，已完成阶段不重复计费）——
    val lectureCheckpointStore: com.tomato.clock.domain.lecture.LectureCheckpointStore by lazy {
        com.tomato.clock.domain.lecture.LectureCheckpointStore(
            java.io.File(context.filesDir, "lecture_checkpoint")
        )
    }

    // —— 0.4.2 预算 AI：支付后自动记账（通知监听 / 无障碍两条通道共用落库出口）——
    val budgetAutoRecorder: com.tomato.clock.service.budget.PaymentRecorder by lazy {
        com.tomato.clock.service.budget.PaymentRecorder(
            budgetRepository = budgetContainer.budgetRepository,
            settingsRepository = settingsRepository,
            now = { System.currentTimeMillis() }
        )
    }

    /** 自然语言记账解析（AI 失败自动回退本地规则） */
    val budgetNlParser: com.tomato.clock.domain.budget.BudgetNlParser by lazy {
        com.tomato.clock.domain.budget.BudgetNlParser(aiClient)
    }

    /** 0.4.50：护眼系统级真灰度一键授权（Termux 自动配对 + pm grant；无 Termux 时调用方降级遮罩） */
    val eyeCareSetupManager: com.tomato.clock.domain.eyecare.EyeCareSetupManager by lazy {
        com.tomato.clock.domain.eyecare.EyeCareSetupManager(context, termuxCommandExecutor)
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as AppContainerProvider).container
