package com.tomato.clock

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.strict.StrictModeGate
import com.tomato.clock.domain.strict.StrictExternalFlow
import com.tomato.clock.service.strict.StrictDnd
import com.tomato.clock.domain.analyze.ReviewAssistant
import com.tomato.clock.domain.analyze.ReviewState
import com.tomato.clock.domain.analyze.ReviewViewModel
import com.tomato.clock.domain.fsrs.ReviewViewModel as FsrsReviewViewModel
import com.tomato.clock.domain.pomodoro.PomodoroEngine
import com.tomato.clock.domain.pomodoro.PomodoroViewModel
import com.tomato.clock.domain.pomodoro.TodoFocusAction
import com.tomato.clock.domain.pomodoro.TodoFocusPolicy
import com.tomato.clock.ui.components.InkTabBar
import com.tomato.clock.ui.components.LiquidGlassBackdrop
import com.tomato.clock.ui.screens.analyze.ReportHistoryScreen
import com.tomato.clock.ui.screens.analyze.ReportDetailScreen
import com.tomato.clock.ui.screens.analyze.ReviewDialog
import com.tomato.clock.ui.screens.budget.BudgetScreen
import com.tomato.clock.ui.screens.chat.ChatScreen
import com.tomato.clock.ui.screens.dashboard.DashboardScreen
import com.tomato.clock.ui.screens.backup.SettingsScreen
import com.tomato.clock.ui.screens.guide.GuideScreen
import com.tomato.clock.ui.screens.permission.PermissionCenterScreen
import com.tomato.clock.ui.screens.focus.FocusScreen
import com.tomato.clock.ui.screens.goal.GoalDetailScreen
import com.tomato.clock.ui.screens.goal.GoalInputScreen
import com.tomato.clock.ui.screens.goal.GoalListScreen
import com.tomato.clock.ui.screens.health.HealthCheckScreen
import com.tomato.clock.ui.screens.health.HealthHomeScreen
import com.tomato.clock.ui.screens.health.HealthDetailScreen
import com.tomato.clock.ui.screens.lecture.LectureScreen
import com.tomato.clock.ui.screens.note.CaptureScreen
import com.tomato.clock.ui.screens.note.NoteListScreen
import com.tomato.clock.ui.screens.pomodoro.PomodoroScreen
import com.tomato.clock.ui.screens.podcast.PodcastScreen
import com.tomato.clock.domain.podcast.PodcastDraftStore
import com.tomato.clock.domain.lecture.LectureReplayHolder
import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.podcast.PodcastScript
import com.tomato.clock.ui.screens.review.ReviewScreen
import com.tomato.clock.ui.screens.todo.TodoListScreen
import com.tomato.clock.ui.screens.whitelist.WhitelistScreen
import com.tomato.clock.ui.screens.workspace.WorkspaceScreen
import com.tomato.clock.ui.theme.TomatoTheme
import com.tomato.clock.ui.theme.eyeCareGrayscale
import com.tomato.clock.domain.eyecare.EyeCareSystemGray

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TomatoTheme {
                TomatoApp()
            }
        }
    }
}

@Composable
private fun TomatoApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val context = LocalContext.current
    val container = context.appContainer
    // 0.4.4 严格模式：屏幕固定 + 拦截返回 + 切走即拉回；今日待办全部完成自动解除（往期遗留不拦人）
    val strictSettings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val strictTodos by container.pomodoroContainer.todoRepository.observeTodos()
        .collectAsState(initial = emptyList())
    val strictEnabled = strictSettings.strictModeEnabled
    val strictUnlocked = StrictModeGate.isUnlocked(strictTodos, System.currentTimeMillis())
    val strictLocked = strictEnabled && !strictUnlocked
    val activity = context as? ComponentActivity

    // 0.4.50：护眼灰度优先使用系统级真灰度（已通过 Termux 授权 WRITE_SECURE_SETTINGS 时）
    var eyeCareResumeTick by remember { mutableStateOf(0) }
    var systemGrayActive by remember { mutableStateOf(false) }
    val eyeCareLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(eyeCareLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) eyeCareResumeTick++
        }
        eyeCareLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { eyeCareLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(strictSettings.eyeCareEnabled, eyeCareResumeTick) {
        val ctx = context.applicationContext
        if (strictSettings.eyeCareEnabled) {
            if (EyeCareSystemGray.hasPermission(ctx)) {
                if (!EyeCareSystemGray.isSystemGrayscaleOn(ctx)) {
                    EyeCareSystemGray.setSystemGrayscale(ctx, true)
                }
            }
        } else if (EyeCareSystemGray.hasPermission(ctx)) {
            // 关闭护眼时恢复用户原本的色彩校正设置（若此前由本应用改过）
            EyeCareSystemGray.setSystemGrayscale(ctx, false)
        }
        systemGrayActive = strictSettings.eyeCareEnabled && EyeCareSystemGray.isSystemGrayscaleOn(ctx)
    }

    // 0.4.3：屏幕固定改为跟随 locked（而不是只看开关）。Activity 重建/锁屏解锁会丢固定，
    // 这里在每次进入锁定时重新固定，配合无障碍守护挡住桌面与其他应用。
    LaunchedEffect(strictLocked) {
        val act = activity ?: return@LaunchedEffect
        val ok = if (strictLocked) runCatching { act.startLockTask() }.isSuccess
        else runCatching { act.stopLockTask() }.isSuccess
        if (strictLocked && !ok) {
            Toast.makeText(
                context,
                "系统未允许固定应用：仍会拦截返回并把你拉回，可在系统里允许「屏幕固定」",
                Toast.LENGTH_LONG
            ).show()
        }
    }
    // 今日待办全部完成 → 立刻解除严格模式（往期遗留不拦人）
    LaunchedEffect(strictEnabled, strictUnlocked) {
        if (strictEnabled && strictUnlocked) {
            container.settingsRepository.setStrictModeEnabled(false)
            StrictDnd.restore(context)
            Toast.makeText(context, "今日待办已全部完成，严格模式自动解除", Toast.LENGTH_SHORT).show()
        }
    }
    // 0.4.3 最高等级：锁定期间自动开勿扰，解锁/关闭后还原原档位
    LaunchedEffect(strictLocked) {
        if (strictLocked) {
            val ok = StrictDnd.enable(context)
            if (!ok) {
                Toast.makeText(
                    context,
                    "未授予「勿扰权限」，通知不会自动静音；可在严格模式卡片里授权",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            StrictDnd.restore(context)
        }
    }
    BackHandler(enabled = strictLocked) {
        Toast.makeText(context, "严格模式：完成今日待办前不能离开应用", Toast.LENGTH_SHORT).show()
    }
    // 切后台 / 按 Home → 立刻把自己拉回前台（这就是「固定占主屏」）
    val lockedState = rememberUpdatedState(strictLocked)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && lockedState.value) {
                // 回到习刻：结束白名单应用的定向放行，并补一次屏幕固定。
                com.tomato.clock.domain.strict.StrictExternalFlow.endPackage()
                // 回到前台时补一次固定（锁屏/被系统回收后固定会丢）
                val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                if (am.lockTaskModeState == android.app.ActivityManager.LOCK_TASK_MODE_NONE) {
                    (context as? ComponentActivity)?.let { act -> runCatching { act.startLockTask() } }
                }
            }
            // 0.4.4：应用内上传打开系统文件选择器期间临时放行，不然 ON_STOP 会把自己重新拉回前台把选择器踢掉
            if (event == Lifecycle.Event.ON_STOP && lockedState.value && !StrictExternalFlow.hasAllowance()) {
                val intent = Intent(context, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                }
                runCatching { context.startActivity(intent) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 2026-12-27 v9：首次打开 App 时做跨日重排（日界线可配置）+ 按频率自动导出数据
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { container.planRolloverRunner.runIfDue(now) }
            runCatching { container.dataExportRunner.runIfDue(now) }
            // 0.4.8：从随包 models.dev 目录给未知模态补全（不覆盖手动 / 探针 / API 结果），让多模态模型立即被优先使用
            runCatching {
                val snap = container.settingsRepository.currentSnapshot()
                if (snap.aiProviders.isNotEmpty()) {
                    val filled = com.tomato.clock.ai.ModelCapabilityCatalog.forApp(context)
                        .fillMissing(snap.aiProviders, now)
                    if (filled != snap.aiProviders) container.settingsRepository.setProviders(filled)
                }
            }
        }
    }
    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    // 011 T6：复盘 VM 挂 activity 作用域（跨路由存活），对话框在 Scaffold 层托管
    val reviewVm: ReviewViewModel = viewModel {
        ReviewViewModel(
            todoRepository = container.pomodoroContainer.todoRepository,
            pomodoroRepository = container.pomodoroContainer.pomodoroRepository,
            studyReportRepository = container.studyContainer.studyReportRepository,
            settingsRepository = container.settingsRepository,
            sleepRepository = container.pomodoroContainer.sleepRepository,
            assistant = ReviewAssistant(container.aiClient),
            now = { System.currentTimeMillis() },
            // 0.4.63：复盘生成的行动规则写入长期记忆，下次 AI 规划待办自动参考
            memoryRepository = container.aiMemoryRepository
        )
    }
    val reviewState by reviewVm.reviewState.collectAsState()
    // 0.3.0：共享 activity 级 PomodoroViewModel，待办页点卡片可直接为这条待办开始计时
    val pomodoroVm: PomodoroViewModel = viewModel {
        PomodoroViewModel(
            pomodoroRepository = container.pomodoroContainer.pomodoroRepository,
            settingsRepository = container.settingsRepository,
            engine = PomodoroEngine { System.currentTimeMillis() },
            stateUpdater = container.stateUpdater,
            todoRepository = container.pomodoroContainer.todoRepository,
            workspaceArchiver = container.todoWorkspaceArchiver,
            // 0.4.63：待办计时完成/提前结束时弹出 AI 教练复盘（修复计时完成后不显示复盘）
            onReviewTriggered = { todoId -> reviewVm.startReview(todoId) }
        )
    }
    // 0.4.37：把共享 VM 注册给 AI 工具（start_todo / stop_todo / start_study / stop_study）
    container.attachPomodoroViewModel(pomodoroVm)
    val startTodoFocus: (Long) -> Unit = { todoId ->
        val st = pomodoroVm.uiState.value
        when (TodoFocusPolicy.action(st.phase, st.todoId, todoId)) {
            TodoFocusAction.START -> {
                pomodoroVm.startFocus(todoId = todoId)
                navController.navigate("focus")
            }
            TodoFocusAction.CONTINUE -> navController.navigate("focus")
            TodoFocusAction.BUSY -> Toast.makeText(
                context.applicationContext,
                "已有专注在进行中，先结束当前番茄再开始这项计时",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
    // 013 T5：FSRS 复习 VM 挂 activity 作用域（待办页建卡入口与复习页共用数据源）
    val fsrsVm: FsrsReviewViewModel = viewModel {
        FsrsReviewViewModel(
            cardRepository = container.studyContainer.reviewCardRepository,
            logRepository = container.studyContainer.reviewLogRepository,
            now = { System.currentTimeMillis() }
        )
    }

    val goMain: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo("pomodoro") { inclusive = true }
            launchSingleTop = true
        }
    }
    // 0.3.0：AI 讲题页（/AI 讲题 技能或 teach_problem 工具）
    val openLecture: (String, String, Int, Long, String) -> Unit = { question, subject, originType, originId, originSubject ->
        navController.navigate(
            "lecture?question=${Uri.encode(question)}&subject=${Uri.encode(subject)}" +
                "&auto=${if (question.isNotBlank()) 1 else 0}" +
                "&originType=$originType&originId=$originId&originSubject=${Uri.encode(originSubject)}&replay=0"
        )
    }
    // 0.4.6：学习播客是 AI 工具（generate_podcast / 自然语言），不是首页入口；带入当前对话与 space 上下文
    val openPodcast: (String, Int, Long, String) -> Unit = { topic, originType, originId, originSubject ->
        navController.navigate(
            "podcast?topic=${Uri.encode(topic)}&originType=$originType&originId=$originId" +
                "&originSubject=${Uri.encode(originSubject)}&auto=1"
        )
    }
    // 0.4.7：「再听一次」——用消息里保存的结果快照原路回到同一讲题 / 同一播客，不重新调用 AI
    val replayLecture: (LectureLesson, Int, Long, String) -> Unit = { lesson, originType, originId, originSubject ->
        LectureReplayHolder.pending = lesson
        navController.navigate(
            "lecture?question=&subject=${Uri.encode(lesson.subject)}&auto=0" +
                "&originType=$originType&originId=$originId&originSubject=${Uri.encode(originSubject)}&replay=1"
        )
    }
    val replayPodcast: (PodcastScript, Int, Long, String) -> Unit = { script, originType, originId, originSubject ->
        PodcastDraftStore.last = script
        PodcastDraftStore.lastSourceLabel = "再听一次 · 原对话播客"
        PodcastDraftStore.lastTodoId = null
        PodcastDraftStore.lastScopeKey =
            if (originType >= 0) "scope:$originType:$originId:${originSubject.trim().lowercase()}" else "today"
        navController.navigate(
            "podcast?topic=&originType=$originType&originId=$originId" +
                "&originSubject=${Uri.encode(originSubject)}&auto=0"
        )
    }
    Box(
        Modifier.fillMaxSize().eyeCareGrayscale(
            // 系统级真灰度已生效时不再叠加 Compose 灰度，避免二次压暗
            enabled = strictSettings.eyeCareEnabled && !systemGrayActive,
            reduceContrast = strictSettings.eyeCareReduceContrast
        )
    ) {
    // 2026-12-26 UI 统一：全局铺液态玻璃环境光，各页透明背景叠在其上
    LiquidGlassBackdrop(Modifier.matchParentSize())
    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            // 墨刻底栏：仅四个主路由显示（子页面自带返回顶栏）
            if (!imeVisible && (currentRoute == "pomodoro" || currentRoute == "todos" ||
                currentRoute == "sleep" || currentRoute == "dashboard" || currentRoute == "butler" || currentRoute == "goals")
            ) {
                InkTabBar(currentRoute = currentRoute ?: "pomodoro", onSelect = goMain)
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "pomodoro",
            modifier = Modifier.padding(innerPadding).imePadding()
        ) {
            composable("pomodoro") {
                PomodoroScreen(
                    onEnterFocus = { navController.navigate("focus") },
                    onOpenTodos = { goMain("todos") },
                    onOpenSleep = { goMain("sleep") },
                    onOpenReport = { navController.navigate("history") },
                    onOpenDashboard = { goMain("dashboard") }
                )
            }
            composable("focus") {
                FocusScreen(
                    onSessionEnd = { navController.popBackStack() },
                    onManageWhitelist = { navController.navigate("whitelist") },
                    onOpenTodoChat = { id -> navController.navigate("chat?scopeType=2&scopeId=$id") }
                )
            }
            composable("whitelist") { WhitelistScreen(onClose = { navController.popBackStack() }) }
            composable(
                "goal_input?todoId={todoId}",
                arguments = listOf(navArgument("todoId") { type = NavType.LongType; defaultValue = -1L })
            ) { entry ->
                GoalInputScreen(
                    onClose = { navController.popBackStack() },
                    prefillTodoId = entry.arguments?.getLong("todoId") ?: -1L
                )
            }
            composable(
                "chat?scopeType={scopeType}&scopeId={scopeId}&subjectName={subjectName}",
                arguments = listOf(
                    navArgument("scopeType") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("scopeId") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("subjectName") { type = NavType.StringType; defaultValue = "" }
                )
            ) { entry ->
                ChatScreen(
                    scopeType = entry.arguments?.getInt("scopeType") ?: 0,
                    scopeId = entry.arguments?.getLong("scopeId") ?: 0L,
                    onClose = { navController.popBackStack() },
                    onOpenSplit = { id -> navController.navigate("goal_input?todoId=$id") },
                    subjectName = entry.arguments?.getString("subjectName") ?: "",
                    onOpenFiles = { navController.navigate("workspace") },
                    onOpenNotes = {
                        val sid = entry.arguments?.getLong("scopeId") ?: 0L
                        navController.navigate("notes?todoId=$sid")
                    },
                    onOpenLecture = openLecture,
                    onOpenPodcast = openPodcast,
                    onReplayLecture = replayLecture,
                    onReplayPodcast = replayPodcast
                )
            }
            composable(
                "lecture?question={question}&subject={subject}&auto={auto}&originType={originType}&originId={originId}&originSubject={originSubject}&replay={replay}",
                arguments = listOf(
                    navArgument("question") { type = NavType.StringType; defaultValue = "" },
                    navArgument("subject") { type = NavType.StringType; defaultValue = "" },
                    navArgument("auto") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("originType") { type = NavType.IntType; defaultValue = -1 },
                    navArgument("originId") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("originSubject") { type = NavType.StringType; defaultValue = "" },
                    navArgument("replay") { type = NavType.IntType; defaultValue = 0 }
                )
            ) { entry ->
                val isReplay = (entry.arguments?.getInt("replay") ?: 0) == 1
                LectureScreen(
                    initialQuestion = entry.arguments?.getString("question") ?: "",
                    initialSubject = entry.arguments?.getString("subject") ?: "",
                    autoStart = (entry.arguments?.getInt("auto") ?: 0) == 1,
                    onClose = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate("settings") },
                    chatScopeType = entry.arguments?.getInt("originType") ?: -1,
                    chatScopeId = entry.arguments?.getLong("originId") ?: 0L,
                    chatSubjectName = entry.arguments?.getString("originSubject") ?: "",
                    replayLesson = if (isReplay) LectureReplayHolder.pending else null
                )
            }
            composable("butler") {
                ChatScreen(
                    scopeType = 0,
                    scopeId = 0L,
                    onClose = { goMain("pomodoro") },
                    onOpenSplit = { id -> navController.navigate("goal_input?todoId=$id") },
                    onOpenFiles = { navController.navigate("workspace") },
                    onOpenLecture = openLecture,
                    onOpenPodcast = openPodcast,
                    onReplayLecture = replayLecture,
                    onReplayPodcast = replayPodcast
                )
            }
            composable("workspace") {
                WorkspaceScreen(
                    onClose = { navController.popBackStack() },
                    onOpenSubjectChat = { subject ->
                        navController.navigate(
                            "chat?scopeType=3&scopeId=${ChatScope.subjectId(subject)}&subjectName=${Uri.encode(subject)}"
                        )
                    }
                )
            }
            composable("goals") {
                GoalListScreen(
                    onClose = { goMain("pomodoro") },
                    onOpenDetail = { id -> navController.navigate("goal/$id") },
                    onNewGoal = { navController.navigate("goal_input") }
                )
            }
            composable(
                "goal/{goalId}",
                arguments = listOf(navArgument("goalId") { type = NavType.LongType })
            ) { entry ->
                GoalDetailScreen(
                    goalId = entry.arguments?.getLong("goalId") ?: -1L,
                    onClose = { navController.popBackStack() },
                    onOpenGoalChat = { id -> navController.navigate("chat?scopeType=1&scopeId=$id") }
                )
            }
            composable("todos") {
                TodoListScreen(
                    onOpenHealth = { navController.navigate("health") },
                    onOpenGuide = { navController.navigate("guide") },
                    onReview = { reviewVm.startReview(it) },
                    onOpenTodoChat = { id -> navController.navigate("chat?scopeType=2&scopeId=$id") },
                    onOpenReview = { navController.navigate("review") },
                    onMakeCard = { item ->
                        fsrsVm.addCard(
                            subject = item.subject, front = item.title,
                            back = item.detail.ifBlank { item.title },
                            todoId = item.id
                        )
                    },
                    onStartTodoFocus = startTodoFocus
                )
            }
            composable(
                "podcast?topic={topic}&originType={originType}&originId={originId}&originSubject={originSubject}&auto={auto}",
                arguments = listOf(
                    navArgument("topic") { type = NavType.StringType; defaultValue = "" },
                    navArgument("originType") { type = NavType.IntType; defaultValue = -1 },
                    navArgument("originId") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("originSubject") { type = NavType.StringType; defaultValue = "" },
                    navArgument("auto") { type = NavType.IntType; defaultValue = 0 }
                )
            ) { entry ->
                PodcastScreen(
                    onClose = { navController.popBackStack() },
                    initialTopic = entry.arguments?.getString("topic") ?: "",
                    autoStart = (entry.arguments?.getInt("auto") ?: 0) == 1,
                    chatScopeType = entry.arguments?.getInt("originType") ?: -1,
                    chatScopeId = entry.arguments?.getLong("originId") ?: 0L,
                    chatSubjectName = entry.arguments?.getString("originSubject") ?: ""
                )
            }
            composable("health") { HealthCheckScreen(onClose = { navController.popBackStack() }) }
            composable("sleep") {
                HealthHomeScreen(
                    onOpenHealthAi = { navController.navigate("health_ai") },
                    onOpenReport = { navController.navigate("history") },
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenDetail = { metric -> navController.navigate("health_detail/$metric") }
                )
            }
            composable(
                "health_detail/{metric}",
                arguments = listOf(navArgument("metric") { type = NavType.StringType })
            ) { entry ->
                HealthDetailScreen(
                    metric = entry.arguments?.getString("metric") ?: "steps",
                    onClose = { navController.popBackStack() }
                )
            }
            composable("health_ai") {
                ChatScreen(
                    scopeType = ChatScope.HEALTH,
                    scopeId = 0L,
                    onClose = { navController.popBackStack() },
                    onOpenLecture = openLecture,
                    onOpenPodcast = openPodcast,
                    onReplayLecture = replayLecture,
                    onReplayPodcast = replayPodcast
                )
            }
            composable("dashboard") {
                DashboardScreen(
                    onOpenBudget = { navController.navigate("budget") },
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenReport = { navController.navigate("history") },
                    onOpenSleep = { goMain("sleep") }
                )
            }
            composable("settings") {
                SettingsScreen(
                    onClose = { navController.popBackStack() },
                    onOpenHealth = { navController.navigate("health") },
                    onOpenGuide = { navController.navigate("guide") },
                    onOpenPermissions = { navController.navigate("permissions") }
                )
            }
            // 0.4.27：用户指引与权限中心（全部系统授权集中一页）
            composable("guide") {
                GuideScreen(
                    onClose = { navController.popBackStack() },
                    onOpenPermissions = { navController.navigate("permissions") },
                    onOpenHome = { navController.popBackStack() }
                )
            }
            composable("permissions") {
                PermissionCenterScreen(
                    onClose = { navController.popBackStack() },
                    onOpenGuide = { navController.navigate("guide") }
                )
            }
            composable("budget") {
                BudgetScreen(
                    onClose = { navController.popBackStack() },
                    onOpenBudgetAi = { navController.navigate("chat?scopeType=${ChatScope.BUDGET}&scopeId=0") }
                )
            }
            composable("history") {
                ReportHistoryScreen(
                    onClose = { navController.popBackStack() },
                    onOpenDetail = { d -> navController.navigate("report_detail/$d") }
                )
            }
            composable(
                "report_detail/{date}",
                arguments = listOf(navArgument("date") { type = NavType.StringType })
            ) { entry ->
                ReportDetailScreen(
                    date = entry.arguments?.getString("date"),
                    onClose = { navController.popBackStack() },
                    onOpenSplit = { id -> navController.navigate("goal_input?todoId=$id") }
                )
            }
            composable("review") { ReviewScreen(onClose = { navController.popBackStack() }) }
            composable(
                "notes?todoId={todoId}",
                arguments = listOf(navArgument("todoId") { type = NavType.LongType; defaultValue = -1L })
            ) { entry ->
                val todoId = entry.arguments?.getLong("todoId")?.takeIf { it > 0L }
                NoteListScreen(
                    onClose = { navController.popBackStack() },
                    onCapture = {
                        navController.navigate(if (todoId != null) "capture?todoId=$todoId" else "capture")
                    }
                )
            }
            composable(
                "capture?todoId={todoId}",
                arguments = listOf(navArgument("todoId") { type = NavType.LongType; defaultValue = -1L })
            ) { entry ->
                val todoId = entry.arguments?.getLong("todoId")?.takeIf { it > 0L }
                CaptureScreen(todoId = todoId, onDone = { navController.popBackStack() })
            }
        }
        // 011 T5/T6：完成待办触发的复盘对话框（Idle 之外四态均展示）
        if (reviewState !is ReviewState.Idle) {
            ReviewDialog(
                state = reviewState,
                onSubmit = { reviewVm.submitAnswers(it) },
                onDismiss = { reviewVm.dismiss() }
            )
        }
    }
    }
}
