package com.tomato.clock.ui.screens.todo

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.tomato.clock.data.db.ReviewCardEntity
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.conflict.ConflictViewModel
import com.tomato.clock.domain.conflict.TodoConflictInput
import com.tomato.clock.domain.todo.CycleGroupProgress
import com.tomato.clock.domain.todo.TodoAiAssistant
import com.tomato.clock.domain.todo.TodoAiState
import com.tomato.clock.domain.todo.TodoCycleRules
import com.tomato.clock.domain.todo.TodoCycleSplitter
import com.tomato.clock.domain.todo.TodoDisplayEntry
import com.tomato.clock.domain.todo.TodoUiItem
import com.tomato.clock.domain.todo.TodoViewModel
import com.tomato.clock.domain.todo.TodayTodoScope
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassNotice
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkTone
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.LiquidGlassBackdrop
import com.tomato.clock.ui.screens.chat.RefractedBackdrop
import com.tomato.clock.ui.theme.rememberGlassPalette
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 016 待办页 —— 液态玻璃版。
 * 与 AI 对话共用 Warm glass 语言：暖光底、烟色玻璃卡、月白正文与低饱和朱砂点缀；
 * 数据、回调与 011–017 的行为口径不变（快速添加 / AI 生成 / AI 排序 / 冲突面板 / 对话入口）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TodoListScreen(
    modifier: Modifier = Modifier,
    onOpenHealth: (() -> Unit)? = null,
    /** 0.4.27：首次启动自动打开用户指引（可跳权限中心），避免一上来就直接弹健康自检 */
    onOpenGuide: (() -> Unit)? = null,
    onReview: ((Long) -> Unit)? = null,
    onOpenReview: (() -> Unit)? = null,
    onOpenTodoChat: ((Long) -> Unit)? = null,
    onMakeCard: ((TodoUiItem) -> Unit)? = null,
    /** 0.3.0：点待办卡片 → 直接为这条待办开始专注计时（MainActivity 负责启动 + 去专注页） */
    onStartTodoFocus: ((Long) -> Unit)? = null
) {
    val container = LocalContext.current.applicationContext.appContainer
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val p = rememberGlassPalette()
    val vm: TodoViewModel = viewModel {
        TodoViewModel(
            todoRepository = container.pomodoroContainer.todoRepository,
            settingsRepository = container.settingsRepository,
            aiAssistant = TodoAiAssistant(container.aiClient),
            now = { System.currentTimeMillis() }
            , stateUpdater = container.stateUpdater
            , workspaceArchiver = container.todoWorkspaceArchiver
            // 0.4.63：AI 规划待办前读取复盘沉淀的行动规则
            , memoryRepository = container.aiMemoryRepository
        )
    }
    val todos by vm.todos.collectAsState()
    val aiState by vm.aiUiState.collectAsState()
    val cycleNotice by vm.cycleNoticeState.collectAsState()
    // 013 徽标：到期卡计数（红点 countDue > 0）
    val reviewCards by container.studyContainer.reviewCardRepository.observeAll()
        .collectAsState(initial = emptyList())
    val dueCount = reviewCards.count { it.dueAt <= System.currentTimeMillis() }
    var showAdd by remember { mutableStateOf(false) }
    // 0.4.21：待办列表内手动拆成番茄循环的目标与弹窗
    var splitTarget by remember { mutableStateOf<TodoUiItem?>(null) }
    // 0.4.22：循环待办默认堆叠为一张卡，可单独展开查看全部轮次
    var expandedCycleGroups by remember { mutableStateOf(setOf<Long>()) }
    // 0.4.23：删除整个循环前二次确认（明确告知会同时删掉其余轮次）
    var deleteCycleRequest by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    // 2026-12-27 v10.1：AI 拆解前自动追问（输入缺少时间线索时）
    var clarifyInput by remember { mutableStateOf<String?>(null) }
    var quickInput by remember { mutableStateOf("") }
    // 0.4.6：待办输入舱直接用 AI 拆解；模型选择与 AI 对话输入舱保持一致（auto / 提供商模型）
    val appSettings by container.settingsRepository.settings
        .collectAsState(initial = com.tomato.clock.data.datastore.AppSettings())
    var todoModel by remember { mutableStateOf<String?>(null) }
    var todoProvider by remember { mutableStateOf<String?>(null) }
    var showModelPicker by remember { mutableStateOf(false) }
    LaunchedEffect(todoProvider, todoModel) {
        container.aiClient.setModelSelection(todoProvider, todoModel)
    }
    val modelGroups = remember(
        appSettings.aiProviders, appSettings.aiBaseUrl, appSettings.aiModelName, appSettings.aiModelPool
    ) {
        com.tomato.clock.ai.ProviderPool.groups(
            com.tomato.clock.ai.ProviderPool.effective(
                providers = appSettings.aiProviders,
                legacyBaseUrl = appSettings.aiBaseUrl,
                legacyModels = com.tomato.clock.ai.ModelPool
                    .candidates(appSettings.aiModelName, appSettings.aiModelPool)
            )
        )
    }
    var tab by remember { mutableIntStateOf(0) }   // 0 全部 / 1 今日 / 2 已完成 / 3 复习
    val snackbarHostState = remember { SnackbarHostState() }
    // 2026-12-27：完成待办后的即时验证（关联知识点时弹出）
    val verifyScope = androidx.compose.runtime.rememberCoroutineScope()
    var verifyTarget by remember { mutableStateOf<QuickVerifyTarget?>(null) }
    var pendingReviewTodoId by remember { mutableStateOf<Long?>(null) }
    // 017：冲突检测——声明须先于 Scaffold（顶栏提示引用）；面板挂载在页面底部
    var showConflictPanel by remember { mutableStateOf(false) }
    val conflictVm: ConflictViewModel = viewModel {
        ConflictViewModel(
            todoRepository = container.pomodoroContainer.todoRepository,
            now = { System.currentTimeMillis() }
        )
    }
    val conflictGroups by conflictVm.conflictGroups.collectAsState()
    LaunchedEffect(Unit) {
        conflictVm.observe(vm.todos.map { list -> list.map { it.toConflictInput() } })
    }

    // 与严格模式解锁共用同一口径（含快速添加的当日无排期待办）
    val todayTodos = remember(todos) {
        val range = TodayTodoScope.dayRange(System.currentTimeMillis())
        todos.filter { TodayTodoScope.isToday(it.status, it.startTimeMillis, it.createdAt, range) }
    }
    val doneTodos = todos.filter { it.status == 2 }
    // 0.4.21：按实际存在的轮次统计每组完成/剩余进度（删除某轮后不会把已删轮次算入剩余）
    val cycleProgressByGroup = remember(todos) {
        todos.mapNotNull { it.cycleGroupId }.distinct()
            .associateWith { gid -> TodoCycleRules.progress(gid, todos) }
    }
    val filtered = when (tab) {
        1 -> todayTodos
        2 -> doneTodos
        3 -> emptyList()
        else -> todos
    }
    val dateLabel = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
    // 0.4.22：把循环组折叠为一个堆叠卡条目（普通待办仍是单条）
    val displayEntries = remember(filtered) { TodoCycleRules.buildDisplayEntries(filtered) }

    // 单条待办的行渲染（普通待办与循环展开后的各轮共用同一套交互）
    val renderTodoRow: @Composable (TodoUiItem) -> Unit = { item ->
        TodoRow(
            item = item,
            cycleProgress = item.cycleGroupId?.let { cycleProgressByGroup[it] },
            onToggle = { checked ->
                vm.changeStatus(item.id, if (checked) 2 else 0)
                if (checked) {
                    verifyScope.launch {
                        val points = runCatching {
                            container.pomodoroContainer.knowledgeRepository
                                .pointsForTodo(item.id)
                        }.getOrDefault(emptyList())
                        if (points.isNotEmpty()) {
                            val goalId = runCatching {
                                container.pomodoroContainer.todoRepository.get(item.id)?.goalId
                            }.getOrNull()
                            pendingReviewTodoId = item.id
                            verifyTarget = QuickVerifyTarget(item.id, item.title, goalId, points)
                        } else {
                            onReview?.invoke(item.id)
                        }
                    }
                }
            },
            onDelete = { vm.delete(item.id) },
            onDeleteCycle = item.cycleGroupId?.let { gid ->
                {
                    val total = todos.count { it.cycleGroupId == gid }
                    deleteCycleRequest = gid to total
                }
            },
            onSplitCycle = if (item.cycleTotal <= 1 && item.status == 0 &&
                item.estimatedMinutes > TodoCycleSplitter.MIN_FOCUS_MINUTES
            ) ({ splitTarget = item }) else null,
            onMakeCard = onMakeCard,
            onOpenChat = onOpenTodoChat,
            onStartFocus = onStartTodoFocus?.let { start -> { start(item.id) } }
        )
    }

    // aiState 为 Failed/Succeeded 时底部 SnackBar，点「知道了」dismiss；生成成功同时关闭对话框
    LaunchedEffect(aiState) {
        val state = aiState
        if (state is TodoAiState.Failed || state is TodoAiState.Succeeded) {
            snackbarHostState.showSnackbar(
                message = when (state) {
                    is TodoAiState.Failed -> state.message
                    is TodoAiState.Succeeded -> state.message
                    else -> ""
                },
                actionLabel = "知道了"
            )
            vm.dismissAiState()
        }
    }

    // 0.4.21：循环拆解/整组删除结果提示
    LaunchedEffect(cycleNotice) {
        val notice = cycleNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = notice, actionLabel = "知道了")
        vm.dismissCycleNotice()
    }

    // ③ 首次启动自动打开一次（000 §9.5：onboarding_done=true 或全部通过后不再自动打开）
    // E-019 修正：LocalContext.current 为 @Composable 属性，须在组合上下文读取、闭包捕获进 LaunchedEffect
    val healthCtx = LocalContext.current
    LaunchedEffect(Unit) {
        val done = healthCtx.appContainer.settingsRepository.currentSnapshot().onboardingDone
        if (!done) {
            // 0.4.27：首次启动先给用户指引（里面可跳权限中心），而不是直接弹健康自检
            // 0.4.28：保活自检不通过也不再强制跳转，避免用户被拦在待办页面之外
            onOpenGuide?.invoke() ?: onOpenHealth?.invoke()
        }
    }

    fun submitQuickAdd() {
        val t = quickInput.trim()
        if (t.isEmpty() || aiState is TodoAiState.Running) return
        quickInput = ""
        if (appSettings.aiEnabled) {
            // 0.4.6：底部输入舱就是 AI 输入舱——直接交给待办 AI 拆解（信息不全时先自动追问）
            if (com.tomato.clock.domain.clarify.ClarifyTrigger
                    .shouldAsk(com.tomato.clock.domain.clarify.ClarifyScene.TODO_CREATE, t)
            ) {
                clarifyInput = t
            } else {
                vm.generateFromInput(t)
            }
        } else {
            // 未启用 AI 时退回本地记一条，保证离线可用
            vm.addManual(t, "", "", 2, 30, null)
        }
    }

    // 0.4.7：整页滚动 = header + 分段栏 + 列表放进同一个 LazyColumn；分段栏 stickyHeader 吸顶。
    // 输入舱在列表外固定，使用 todoLayer 记录待办列表的实时画面做折射背景。
    val listState = rememberLazyListState()
    val todoLayer = rememberGraphicsLayer()
    var todoContentOrigin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(tab) { runCatching { listState.scrollToItem(0) } }

    val density = LocalDensity.current
    var bottomOverlayPx by remember { mutableStateOf(0) }
    val bottomInset = with(density) { (bottomOverlayPx + 6.dp.roundToPx()).toDp() }

    Box(modifier.fillMaxSize()) {
        LiquidGlassBackdrop(Modifier.matchParentSize())
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
            // 0.4.7：列表铺满整屏、输入舱悬浮在列表上方（与 AI 对话一致）——这样 todoLayer
            // 才真的记录了输入舱背后的待办，RefractedBackdrop 才能折射出来。
            Box(Modifier.fillMaxSize().padding(innerPadding)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { todoContentOrigin = it.positionInRoot() }
                        .drawWithContent {
                            todoLayer.record { this@drawWithContent.drawContent() }
                            drawLayer(todoLayer)
                        }
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = bottomInset),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        item(key = "todo-header") {
                            TodoGlassHeader(
                                conflictCount = conflictGroups.size,
                                onAiSort = { vm.applyAiSort() },
                                onAdd = { showAdd = true },
                                onConflict = { showConflictPanel = true },
                                todayCount = todayTodos.size,
                                totalCount = todos.size
                            )
                        }
                        stickyHeader(key = "todo-tabs") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(p.strongBottom.copy(alpha = 0.99f))
                                    .padding(top = 4.dp, bottom = 4.dp)
                            ) {
                                TodoGlassSegmented(
                                    options = listOf(
                                        "全部 " + todos.size,
                                        "今日 " + todayTodos.size,
                                        "已完成 " + doneTodos.size,
                                        "复习 " + dueCount
                                    ),
                                    selected = tab,
                                    onSelect = { tab = it }
                                )
                            }
                        }
                        item(key = "todo-section-title") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when (tab) {
                                        1 -> "今日清单"
                                        2 -> "已完成"
                                        3 -> "到期复习"
                                        else -> "全部待办"
                                    },
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 19.sp,
                                    color = p.text
                                )
                                Spacer(Modifier.weight(1f))
                                Text(if (tab == 3) "到期 $dueCount 张" else dateLabel, fontSize = 12.sp, color = p.muted)
                            }
                        }
                        if (tab == 3) {
                            item(key = "todo-review-panel") {
                                ReviewTabPanel(
                                    cards = reviewCards,
                                    dueCount = dueCount,
                                    onStart = { onOpenReview?.invoke() },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        } else if (displayEntries.isEmpty()) {
                            item(key = "todo-empty") { TodoEmptyPanel(tab) }
                        } else {
                            items(displayEntries, key = { it.key }) { entry ->
                                when (entry) {
                                    is TodoDisplayEntry.Single -> renderTodoRow(entry.item)
                                    is TodoDisplayEntry.CycleGroup -> {
                                        val expanded = entry.groupId in expandedCycleGroups
                                        CycleGroupStack(
                                            entry = entry,
                                            expanded = expanded,
                                            onToggleExpand = {
                                                expandedCycleGroups = if (expanded) {
                                                    expandedCycleGroups - entry.groupId
                                                } else {
                                                    expandedCycleGroups + entry.groupId
                                                }
                                            },
                                            row = renderTodoRow
                                        )
                                    }
                                }
                            }
                        }
                        item(key = "todo-list-tail") { Spacer(Modifier.height(1.dp)) }
                    }
                }
                if (tab != 3) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .onSizeChanged { bottomOverlayPx = it.height }
                    ) {
                        Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                            TodoQuickAddPanel(
                                input = quickInput,
                                onInputChange = { quickInput = it },
                                onSubmit = { submitQuickAdd() },
                                modelLabel = todoModel ?: "auto",
                                modelGroups = modelGroups,
                                aiEnabled = appSettings.aiEnabled,
                                aiBusy = aiState is TodoAiState.Running,
                                onModelClick = { showModelPicker = true },
                                backdropLayer = todoLayer,
                                backdropSource = todoContentOrigin
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                } else {
                    LaunchedEffect(Unit) { bottomOverlayPx = 0 }
                }
            }
        }
    }

    if (showModelPicker) {
        com.tomato.clock.ui.screens.chat.ModelPickerDialog(
            groups = modelGroups,
            currentModel = todoModel ?: "auto",
            onSelect = { providerId, model ->
                todoProvider = providerId
                todoModel = model
                showModelPicker = false
            },
            onDismiss = { showModelPicker = false }
        )
    }
    clarifyInput?.let { original ->
        com.tomato.clock.ui.components.AutoClarifyDialog(
            scene = com.tomato.clock.domain.clarify.ClarifyScene.TODO_CREATE,
            topic = original.take(40),
            context = "用户想拆解成待办的输入：$original",
            originalInput = original,
            onProceed = { enriched ->
                clarifyInput = null
                vm.generateFromInput(enriched)
            },
            onDismiss = { clarifyInput = null }
        )
    }
    if (showAdd) {
        ManualAddDialog(
            onDismiss = { showAdd = false },
            onSubmit = { t, s, d, p, m, st ->
                vm.addManual(t, s, d, p, m, st)
                showAdd = false
            }
        )
    }
    // 0.4.21：把长待办直接拆成番茄循环（与 AI 工具同一套拆解规则）
    splitTarget?.let { target ->
        SplitCycleDialog(
            item = target,
            onDismiss = { splitTarget = null },
            onSubmit = { focus, rest ->
                vm.splitIntoCycle(target.id, focus, rest)
                splitTarget = null
            }
        )
    }
    // 0.4.23：循环规则说明 + 整组删除确认，减少误操作后的困惑
    deleteCycleRequest?.let { (gid, total) ->
        AlertDialog(
            onDismissRequest = { deleteCycleRequest = null },
            title = { Text("删除整个循环？") },
            text = {
                Text(
                    "当前循环共 $total 轮，删除后会同时移除全部 $total 条轮次待办（包括已完成和未完成的轮次），且不可恢复。\n\n" +
                        "如果只想跳过其中一轮，请先展开循环，再在对应轮次上选择「仅删除本轮」（剩余轮次会自动重排编号）。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteCycleRequest = null
                    vm.deleteCycle(gid)
                }) { Text("删除整个循环") }
            },
            dismissButton = {
                TextButton(onClick = { deleteCycleRequest = null }) { Text("取消") }
            }
        )
    }
    // 2026-12-27：即时验证对话框（完成待办 → 立即校验知识点掌握度）
    verifyTarget?.let { target ->
        QuickVerifyDialog(
            target = target,
            onDismiss = {
                verifyTarget = null
                pendingReviewTodoId?.let { id -> onReview?.invoke(id) }
                pendingReviewTodoId = null
            }
        )
    }
    // 017 §3.4：冲突面板挂载（页面底部，SnackBar 区之上）
    if (showConflictPanel && conflictGroups.isNotEmpty()) {
        ConflictPanel(
            groups = conflictGroups,
            onApply = { conflictVm.applySuggestion(it) },
            onDismiss = { showConflictPanel = false }
        )
    }
}

/* ------------------------------ 液态玻璃顶栏 ------------------------------ */

@Composable
private fun TodoGlassHeader(
    conflictCount: Int,
    onAiSort: () -> Unit,
    onAdd: () -> Unit,
    onConflict: () -> Unit,
    todayCount: Int = 0,
    totalCount: Int = 0
) {
    val p = rememberGlassPalette()
    Column(Modifier.fillMaxWidth().padding(top = 1.dp, bottom = 2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "待办",
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Black,
                    fontSize = 26.sp,
                    lineHeight = 30.sp,
                    color = p.text
                )
                Text("今日 $todayCount 件 · 全部 $totalCount 件", fontSize = 10.5.sp, color = p.muted, letterSpacing = 0.3.sp)
            }
            GlassPillButton(text = "AI 排序", onClick = onAiSort, leadingGlyph = "✦")
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(p.chipFill)
                    .border(1.dp, p.chipBorder, CircleShape)
                    .clickable(role = Role.Button, onClick = onAdd),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Add, contentDescription = "手动添加", tint = p.text, modifier = Modifier.size(18.dp))
            }
        }
        if (conflictCount > 0) {
            Spacer(Modifier.height(6.dp))
            GlassNotice(
                title = "时间冲突",
                text = "有 " + conflictCount + " 组待办时间重叠，看看顺延建议或手动调整。",
                kind = InkToneKind.Warning,
                actionText = "查看",
                onAction = onConflict,
                modifier = Modifier.padding(horizontal = 14.dp)
            )
        }
    }
}


/* ------------------------------ 玻璃分段 + 空态 ------------------------------ */

@Composable
private fun TodoGlassSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val p = rememberGlassPalette()
    GlassSurface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { index, label ->
                val isSelected = index == selected
                val shape = RoundedCornerShape(18.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .then(
                            if (isSelected) Modifier.background(
                                Brush.verticalGradient(listOf(p.accentTop, p.accentBottom)), shape
                            ) else Modifier
                        )
                        .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(index) })
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) p.onAccent else p.muted
                    )
                }
            }
        }
    }
}

@Composable
private fun ReviewTabPanel(
    cards: List<ReviewCardEntity>,
    dueCount: Int,
    onStart: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = rememberGlassPalette()
    val now = System.currentTimeMillis()
    val due = cards.filter { it.dueAt <= now }.sortedBy { it.dueAt }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), strong = true) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$dueCount", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = 40.sp, color = p.text)
                    Text(" 张卡片到期", fontSize = 13.sp, color = p.muted, modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
                    Spacer(Modifier.weight(1f))
                    Text("全部 ${cards.size} 张", fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(bottom = 6.dp))
                }
                Spacer(Modifier.height(2.dp))
                Text("到期卡片优先；完成复习后按 FSRS 安排下一次。", fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
                Spacer(Modifier.height(10.dp))
                GlassPrimaryButton(text = if (dueCount > 0) "开始复习" else "查看复习", onClick = onStart)
            }
        }
        if (due.isEmpty()) {
            Text(
                text = "当前没有到期卡片。完成一个待办后，可以把要点做成卡片，到期后会出现在这里。",
                fontSize = 13.sp, lineHeight = 21.sp, color = p.muted,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)
            )
        } else {
            // 0.4.7：改为普通 Column（最多 30 张），嵌入整页的 LazyColumn，避免嵌套滚动与固定高度
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                due.take(30).forEach { c ->
                    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(c.subject.ifBlank { "未分科" }, fontSize = 10.5.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.weight(1f))
                                Text("到期 " + fmt.format(Date(c.dueAt)), fontSize = 10.5.sp, color = p.muted)
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(c.front, fontSize = 14.sp, lineHeight = 21.sp, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoEmptyPanel(tab: Int) {
    val p = rememberGlassPalette()
    val title: String
    val body: String
    when (tab) {
        1 -> {
            title = "今天还没排待办"
            body = "给今天留一件最重要的小事。"
        }
        2 -> {
            title = "还没有完成的待办"
            body = "完成一件，就刻下一笔。"
        }
        else -> {
            title = "还没有待办"
            body = "在下方输入框说出要做的事，发送后让 AI 帮你拆成待办；也可以点右上角 ＋ 手动添加。"
        }
    }
    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 20.dp)) {
            Text("✦", fontSize = 16.sp, color = p.accent)
            Spacer(Modifier.height(6.dp))
            Text(title, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = p.text)
            Spacer(Modifier.height(5.dp))
            Text(body, fontSize = 13.sp, lineHeight = 21.sp, color = p.muted)
        }
    }
}

/* ------------------------------ 快速添加 / AI 入口 ------------------------------ */

@Composable
private fun TodoQuickAddPanel(
    input: String,
    onInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modelLabel: String,
    modelGroups: List<com.tomato.clock.ai.AiModelGroup>,
    aiEnabled: Boolean,
    aiBusy: Boolean,
    onModelClick: () -> Unit,
    backdropLayer: GraphicsLayer? = null,
    backdropSource: Offset = Offset.Zero
) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxWidth()) {
        // 0.4.7：折射玻璃 —— 把上方待办列表的实时 GraphicsLayer 以 18dp 高斯模糊透出，
        // 与 AI 对话输入舱使用同一个 RefractedBackdrop（不是平涂的半透明底）。
        if (backdropLayer != null) {
            RefractedBackdrop(
                layer = backdropLayer,
                sourceOrigin = backdropSource,
                shape = shape,
                modifier = Modifier.matchParentSize()
            )
        }
        // 0.4.6：与 AI 对话输入舱同款：输入就在对话舱里，发送即 AI 拆成待办；
        // 左下角不再放「AI 生成」按钮，改为与 AI 对话一致的模型选择（auto ▾）。
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            strong = true,
            elevated = true,
            refractive = true
        ) {
            Column(Modifier.padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 9.dp)) {
                BasicTextField(
                    value = input,
                    onValueChange = onInputChange,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 30.dp, max = 90.dp),
                    textStyle = TextStyle(color = p.text, fontSize = 16.sp, lineHeight = 24.sp),
                    cursorBrush = SolidColor(p.accent),
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = KeyboardType.Text),
                    keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (input.isEmpty()) {
                                Text(
                                    text = if (aiEnabled) "要做什么？例：背单词 30 分钟" else "记下一件事，例：背单词 30 分钟",
                                    fontSize = 16.sp,
                                    color = p.text.copy(alpha = 0.82f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            inner()
                        }
                    }
                )
                Spacer(Modifier.height(7.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    GlassPillButton(
                        text = (if (modelLabel.length <= 24) modelLabel else modelLabel.take(24) + "…") + " ▾",
                        onClick = onModelClick,
                        enabled = !aiBusy
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when { aiBusy -> "AI 正在拆解…"; aiEnabled -> "回车 · AI 拆成待办"; else -> "回车记下" },
                        fontSize = 10.5.sp,
                        color = p.muted,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )
                    TodoComposerSendButton(enabled = input.isNotBlank() && !aiBusy, onClick = onSubmit)
                }
            }
        }
    }
}


/** 与 AI 对话输入舱同款的圆形发送按钮 */
@Composable
private fun TodoComposerSendButton(enabled: Boolean, onClick: () -> Unit) {
    val p = rememberGlassPalette()
    val shape = CircleShape
    Box(
        modifier = Modifier
            .size(40.dp)
            .alpha(if (enabled) 1f else 0.68f)
            .clip(shape)
            .background(
                if (enabled) Brush.verticalGradient(listOf(p.accentTop, p.accentBottom))
                else Brush.verticalGradient(listOf(p.chipFill, p.chipFill)),
                shape
            )
            .border(1.dp, if (enabled) Color.White.copy(alpha = 0.22f) else p.chipBorder, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Filled.ArrowUpward,
            contentDescription = "记下待办",
            tint = if (enabled) p.onAccent else p.muted,
            modifier = Modifier.size(19.dp)
        )
    }
}

/* ------------------------------ 循环堆叠卡 ------------------------------ */

/**
 * 0.4.22：同一循环组的轮次堆叠成一张卡。
 *  - 收起：正面只显示当前轮（优先未完成轮），底部露出两层叠卡边，减少列表占用；
 *  - 展开：列出该组全部轮次，可分别勾选/开始专注/删除，随时可收起。
 */
@Composable
private fun CycleGroupStack(
    entry: TodoDisplayEntry.CycleGroup,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    row: @Composable (TodoUiItem) -> Unit
) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(20.dp)
    val total = maxOf(entry.current.cycleTotal, entry.members.size)
    val current = entry.current
    Column(Modifier.fillMaxWidth()) {
        if (!expanded) {
            Box(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                // 最底层：左右缩进最多，从卡片底部露出 10dp
                GlassSurface(
                    modifier = Modifier.matchParentSize().padding(start = 14.dp, end = 14.dp).alpha(0.72f),
                    shape = shape
                ) {}
                // 中间层：从卡片底部露出 5dp
                GlassSurface(
                    modifier = Modifier.matchParentSize().padding(start = 7.dp, end = 7.dp, bottom = 5.dp).alpha(0.88f),
                    shape = shape
                ) {}
                // 最上层：当前轮卡片
                Box(Modifier.padding(bottom = 10.dp)) { row(current) }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "循环共 $total 轮 · 当前第 ${current.cycleIndex}/${current.cycleTotal} 轮",
                    fontSize = 11.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "展开全部 ▾",
                    fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = p.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onToggleExpand)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 1.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "循环共 $total 轮 · 已展开",
                    fontSize = 11.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "收起循环 ▴",
                    fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = p.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onToggleExpand)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                entry.members.forEach { member -> row(member) }
            }
        }
    }
}

/* ------------------------------ 待办玻璃卡 ------------------------------ */

@Composable
private fun TodoRow(
    item: TodoUiItem,
    cycleProgress: CycleGroupProgress? = null,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onDeleteCycle: (() -> Unit)? = null,
    onSplitCycle: (() -> Unit)? = null,
    onMakeCard: ((TodoUiItem) -> Unit)? = null,
    onOpenChat: ((Long) -> Unit)? = null,
    /** 点卡片主体（不含勾选/图标按钮）→ 为这条待办开启计时 */
    onStartFocus: (() -> Unit)? = null
) {
    val p = rememberGlassPalette()
    val done = item.status == 2
    val priLabel = when (item.priority) { 1 -> "高"; 3 -> "低"; else -> "中" }
    val priColor = when (item.priority) { 1 -> p.accent; 3 -> p.muted; else -> InkTone.Warning }
    val timeLabel = if (!item.startReminder && item.deadlineAt != null) {
        SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(item.deadlineAt)) + " 截止"
    } else item.startTimeMillis?.let { SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(it)) }
    var menuOpen by remember { mutableStateOf(false) }

    // 0.4.4 密度优化：标题收成一行、状态/优先级合并到元信息行、操作收进 30dp 图标与更多菜单。
    // 原先右列 3 个 36dp 按钮 + 独立徽标行导致每张卡约 110–120dp，现在一屏能多看 2–3 条。
    GlassSurface(
        modifier = Modifier.fillMaxWidth().then(
            if (onStartFocus != null) {
                Modifier.clickable(onClickLabel = "开始计时", role = Role.Button, onClick = onStartFocus)
            } else Modifier
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TodoGlassCheck(done = done, onToggle = onToggle)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.title,
                        modifier = Modifier.weight(1f),
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                        lineHeight = 20.sp,
                        color = if (done) p.muted else p.text,
                        textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.cycleTotal > 1) {
                        Spacer(Modifier.width(5.dp))
                        GlassBadge("循环 ${item.cycleIndex}/${item.cycleTotal}", InkToneKind.Accent)
                    }
                    if (!done && onStartFocus != null) {
                        Spacer(Modifier.width(5.dp))
                        Text("▶", fontSize = 10.sp, color = p.accent)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = item.estimatedMinutes.toString() + " 分",
                        fontSize = 11.5.sp, color = p.muted, fontFamily = FontFamily.Serif
                    )
                    if (item.subject.isNotBlank()) {
                        TodoSep()
                        Text(item.subject.take(8), fontSize = 11.5.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (timeLabel != null) { TodoSep(); Text(timeLabel, fontSize = 11.5.sp, color = p.muted, fontFamily = FontFamily.Serif) }
                    if (item.status == 1) { TodoSep(); Text("进行中", fontSize = 11.5.sp, color = p.accent, fontWeight = FontWeight.SemiBold) }
                    if (item.aiGenerated) { Spacer(Modifier.width(1.dp)); GlassBadge("AI", InkToneKind.Info) }
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.size(5.dp).background(priColor, CircleShape))
                    Text(priLabel, fontSize = 10.5.sp, color = priColor, fontWeight = FontWeight.SemiBold)
                }
                if (item.cycleTotal > 1 && cycleProgress != null) {
                    val cycleLabel = if (cycleProgress.remaining == 0 && cycleProgress.completed > 0) {
                        "循环已全部完成 · 共 ${cycleProgress.total} 轮"
                    } else {
                        "已完成 ${cycleProgress.completed} 轮 · 还剩 ${cycleProgress.remaining} 轮" +
                            (if (item.cycleBreakMinutes > 0) " · 轮间休息 ${item.cycleBreakMinutes} 分钟" else "")
                    }
                    Text(
                        text = cycleLabel,
                        fontSize = 11.5.sp, lineHeight = 16.sp,
                        color = if (done || cycleProgress.remaining == 0) p.muted else p.accent,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    // 循环专属进度条：按真实完成轮数/总轮数填充
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 1.dp).height(4.dp)
                            .clip(RoundedCornerShape(2.dp)).background(p.codeFill)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(cycleProgress.ratio)
                                .height(4.dp)
                                .background(
                                    Brush.horizontalGradient(listOf(p.accentTop, p.accentBottom)),
                                    RoundedCornerShape(2.dp)
                                )
                        )
                    }
                }
                if (item.detail.startsWith("知识点：")) {
                    Text(
                        text = item.detail,
                        fontSize = 11.sp, lineHeight = 16.sp, color = p.muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                if (onOpenChat != null) {
                    TodoGlassIconAction(Icons.Filled.Chat, "对话", onClick = { onOpenChat(item.id) })
                }
                Box {
                    TodoGlassIconAction(Icons.Filled.MoreVert, "更多操作", onClick = { menuOpen = true })
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (done && onMakeCard != null) {
                            DropdownMenuItem(text = { Text("建复习卡") }, onClick = {
                                menuOpen = false
                                onMakeCard(item)
                            })
                        }
                        // 0.4.21：循环专属操作
                        if (item.cycleTotal > 1) {
                            if (onDeleteCycle != null) {
                                DropdownMenuItem(text = { Text("删除整个循环（共 ${item.cycleTotal} 轮）") }, onClick = {
                                    menuOpen = false
                                    onDeleteCycle()
                                })
                            }
                        } else if (!done && item.status == 0 && onSplitCycle != null) {
                            DropdownMenuItem(text = { Text("拆成番茄循环") }, onClick = {
                                menuOpen = false
                                onSplitCycle()
                            })
                        }
                        DropdownMenuItem(text = { Text(if (item.cycleTotal > 1) "仅删除本轮" else "删除待办") }, onClick = {
                            menuOpen = false
                            onDelete()
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoGlassCheck(done: Boolean, onToggle: (Boolean) -> Unit) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(shape)
            .then(
                if (done) Modifier.background(Brush.verticalGradient(listOf(p.accentTop, p.accentBottom)), shape)
                else Modifier.background(p.codeFill, shape)
            )
            .border(1.dp, if (done) Color.Transparent else p.chipBorder, shape)
            .clickable(role = Role.Checkbox, onClick = { onToggle(!done) }),
        contentAlignment = Alignment.Center
    ) {
        if (done) {
            Icon(Icons.Filled.Check, contentDescription = "完成", tint = p.onAccent, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun TodoGlassIconAction(icon: ImageVector, description: String, onClick: () -> Unit) {
    val p = rememberGlassPalette()
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(p.codeFill)
            .border(1.dp, p.chipBorder, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = p.muted, modifier = Modifier.size(15.dp))
    }
}

@Composable
private fun TodoSep() {
    val p = rememberGlassPalette()
    Text("·", fontSize = 12.sp, color = p.muted.copy(alpha = 0.7f))
}

/** TodoUiItem → 017 冲突检测投影（§3.4 落盘硬性要求：ui 层禁 import data.db，字段内联映射） */
private fun TodoUiItem.toConflictInput() = TodoConflictInput(
    id = id,
    title = title,
    priority = priority,
    estimatedMinutes = estimatedMinutes,
    startTimeMillis = startTimeMillis,
    status = status
)

/** 2026-12-27：即时验证目标（完成待办时关联的知识点） */
private data class QuickVerifyTarget(
    val todoId: Long,
    val title: String,
    val goalId: Long?,
    val points: List<com.tomato.clock.data.db.KnowledgePointEntity>
)

/**
 * 2026-12-27 即时验证：任务完成时立刻做一次「口头自测」，
 * 按熟练/一般/薄弱回写知识点掌握度与目标能力分（而非只等每日总结）。
 */
@Composable
private fun QuickVerifyDialog(target: QuickVerifyTarget, onDismiss: () -> Unit) {
    val container = LocalContext.current.applicationContext.appContainer
    val p = rememberGlassPalette()
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    fun rate(self: com.tomato.clock.domain.goal.MasteryFeedback.SelfReport) {
        scope.launch {
            val now = System.currentTimeMillis()
            // 2026-12-27 v9 客观校准：自评已降权，再叠加「实际专注 / 预估」的偏离
            val todo = runCatching { container.pomodoroContainer.todoRepository.get(target.todoId) }.getOrNull()
            val sessions = runCatching {
                container.pomodoroContainer.pomodoroRepository.sessionsForTodo(target.todoId)
            }.getOrDefault(emptyList())
            val actual = com.tomato.clock.domain.goal.MasteryFeedback.focusMinutes(
                sessions.map { Triple(it.startedAt, it.endedAt, it.plannedMinutes) }, now
            )
            val estimated = todo?.estimatedMinutes ?: 0
            val masteryDelta = com.tomato.clock.domain.goal.MasteryFeedback
                .fromFocus(self, actual, estimated)
            val abilityDelta = com.tomato.clock.domain.goal.MasteryFeedback
                .abilityFromFocus(self, actual, estimated)
            var lastScore = 0
            target.points.forEach { point ->
                lastScore = container.pomodoroContainer.knowledgeRepository
                    .addMastery(point.id, masteryDelta, now)
            }
            val goalId = target.goalId
            if (goalId != null && goalId > 0) {
                val plan = container.pomodoroContainer.goalPlanRepository.get(goalId)
                if (plan != null) {
                    container.pomodoroContainer.goalPlanRepository.updateAbility(
                        goalId,
                        (plan.currentScore + abilityDelta).coerceIn(0, 100),
                        "即时自测「${target.points.joinToString("、") { it.name }}」${self.label}" +
                            "（专注 ${actual}m / 预估 ${estimated}m）→ 掌握度 $lastScore",
                        now
                    )
                }
            }
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("即时自测", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "刚完成「${target.title}」。先别翻书，用自己的话复述要点并举一个例子，再如实选择掌握程度：",
                    fontSize = 13.sp, lineHeight = 20.sp
                )
                target.points.forEach { point ->
                    Text("· ${point.name}", fontSize = 12.sp, color = p.muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassPillButton(
                        text = "熟练",
                        onClick = { rate(com.tomato.clock.domain.goal.MasteryFeedback.SelfReport.PROFICIENT) },
                        active = false,
                        modifier = Modifier.weight(1f)
                    )
                    GlassPillButton(
                        text = "一般",
                        onClick = { rate(com.tomato.clock.domain.goal.MasteryFeedback.SelfReport.AVERAGE) },
                        active = false,
                        modifier = Modifier.weight(1f)
                    )
                    GlassPillButton(
                        text = "薄弱",
                        onClick = { rate(com.tomato.clock.domain.goal.MasteryFeedback.SelfReport.WEAK) },
                        active = false,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    "自评只占一部分权重：系统还会结合本次实际专注时长与预估的偏离来校准，避免「自评膨胀」。",
                    fontSize = 11.sp, color = p.muted
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("跳过") }
        }
    )
}
