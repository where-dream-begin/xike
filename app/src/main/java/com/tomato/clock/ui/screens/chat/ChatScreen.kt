package com.tomato.clock.ui.screens.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.ai.AiResult
import com.tomato.clock.data.db.ChatMessageEntity
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.db.WorkspaceDocEntity
import com.tomato.clock.data.db.WORKSPACE_DOC_DIALOG_CHARS
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.chat.ChatRoles
import com.tomato.clock.domain.chat.ChatReplayCodec
import com.tomato.clock.domain.chat.ChatReplayKind
import com.tomato.clock.domain.chat.ChatUiState
import com.tomato.clock.domain.chat.ChatViewModel
import com.tomato.clock.domain.chat.ChatSkills
import com.tomato.clock.domain.chat.ChatTimelineEntry
import com.tomato.clock.domain.chat.ChatToolTraceEntry
import com.tomato.clock.domain.chat.ChatToolTraces
import com.tomato.clock.domain.chat.ChatTools
import com.tomato.clock.domain.chat.ChatTriggerKind
import com.tomato.clock.domain.chat.buildChatTimeline
import com.tomato.clock.domain.chat.reasoningPreview
import com.tomato.clock.domain.chat.detectChatTrigger
import com.tomato.clock.domain.chat.findChatTokenSpans
import com.tomato.clock.domain.chat.replaceChatTrigger
import com.tomato.clock.domain.chat.StreamingDraft
import com.tomato.clock.domain.workspace.WorkspaceFileParser
import com.tomato.clock.domain.workspace.WorkspaceParseProgress
import com.tomato.clock.domain.workspace.ParseStage
import com.tomato.clock.domain.strict.StrictExternalFlow
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassNotice
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.InkMarkdownText
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.LiquidGlassBackdrop
import com.tomato.clock.ui.screens.workspace.WorkspaceDocDialog
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * 021 T4/T5：待办级对话 + 总管家对话共用屏（scopeType/scopeId 参数化）。
 * 液态玻璃版：对话浮在暖色微光上，气泡 / 输入舱 / 建议卡 / 命令台都收成圆润玻璃片；
 * 功能、路由参数、状态与回调保持 021–025 的口径不变。
 */
@Composable
fun ChatScreen(
    scopeType: Int,
    scopeId: Long,
    onClose: () -> Unit,
    onOpenSplit: (Long) -> Unit = {},
    subjectName: String = "",
    onOpenFiles: (() -> Unit)? = null,
    /** 待办对话里进入「学习笔记」（拍照笔记仍可关联当前 todo）；入口不占旧 dock */
    onOpenNotes: (() -> Unit)? = null,
    /** 0.3.0：AI 讲题页入口（/AI 讲题 技能或 AI 调用 teach_problem 后触发；question 为空表示进讲题页输入/拍题） */
    onOpenLecture: ((question: String, subject: String, scopeType: Int, scopeId: Long, subjectName: String) -> Unit)? = null,
    /** 0.4.6：学习播客入口（generate_podcast 工具 / 「生成播客」自然语言触发；沿用当前对话与 space） */
    onOpenPodcast: ((topic: String, scopeType: Int, scopeId: Long, subjectName: String) -> Unit)? = null,
    /** 0.4.7：结果消息里的「再听一次讲题」——用消息快照原路回到同一课，不重新出题 */
    onReplayLecture: ((lesson: com.tomato.clock.domain.lecture.LectureLesson, scopeType: Int, scopeId: Long, subjectName: String) -> Unit)? = null,
    /** 0.4.7：结果消息里的「再听一次播客」——直接重开同脚本，回到同一播客视图 */
    onReplayPodcast: ((script: com.tomato.clock.domain.podcast.PodcastScript, scopeType: Int, scopeId: Long, subjectName: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val container = context.appContainer
    val vm: ChatViewModel = viewModel(key = "chat-$scopeType-$scopeId") {
        ChatViewModel(
            scopeType = scopeType,
            scopeId = scopeId,
            chatRepository = container.pomodoroContainer.chatRepository,
            contextAssembler = container.contextAssembler,
            aiClient = container.aiClient,
            todoRepository = container.pomodoroContainer.todoRepository,
            pomodoroRepository = container.pomodoroContainer.pomodoroRepository,
            now = { System.currentTimeMillis() }
            , stateUpdater = container.stateUpdater
            , subjectName = subjectName
            , termuxAiAdvisor = container.termuxAiAdvisor
            , commandPipeline = container.commandPipeline
            , goalPlanRepository = container.pomodoroContainer.goalPlanRepository
            , webSearchClient = container.webSearchClient
            , deviceStatusProvider = container.chatDeviceStatusProvider
            , healthFactsProvider = container.chatHealthFactsProvider
            , calendarGateway = container.chatCalendarGateway
            , alarmGateway = container.chatAlarmGateway
            , noteStore = container.chatNoteStore
            , memoryRepository = container.aiMemoryRepository
            , focusStarter = container.chatFocusStarter
            , pomodoroController = container.chatPomodoroController
            , widgetRefresher = container.chatWidgetRefresher
            , workspaceRepository = container.workspaceRepository
        )
    }
    val toolPlan by vm.toolPlan.collectAsState()
    val askState by vm.ask.collectAsState()
    val taskProgress by vm.taskProgress.collectAsState()
    val confirmAction by vm.confirmAction.collectAsState()
    val messages by vm.messages.collectAsState()
    val draft by vm.streaming.collectAsState()
    val uiState by vm.uiState.collectAsState()
    val agentActivity by vm.agentActivity.collectAsState()
    val suggestion by vm.suggestion.collectAsState()
    val progress by vm.progressEval.collectAsState()
    val notice by vm.notice.collectAsState()
    val lectureRequest by vm.lectureRequest.collectAsState()
    // 0.3.0：先 consume 再跳转，避免从讲题页返回时同一请求再次打开讲题页
    LaunchedEffect(lectureRequest?.id) {
        val req = lectureRequest ?: return@LaunchedEffect
        vm.consumeLectureRequest()
        onOpenLecture?.invoke(req.question, req.subject, scopeType, scopeId, subjectName)
    }
    val podcastRequest by vm.podcastRequest.collectAsState()
    LaunchedEffect(podcastRequest?.id) {
        val req = podcastRequest ?: return@LaunchedEffect
        vm.consumePodcastRequest()
        onOpenPodcast?.invoke(req.topic, scopeType, scopeId, subjectName)
    }
    var inputField by remember { mutableStateOf(TextFieldValue("")) }
    val input = inputField.text
    // 2026-12-27 v10.4：输入舱模型选择（auto / 指定模型）
    // 2026-12-27 0.2.5：改为按「模型提供商」分组 + 搜索，选择结果带 provider 归属
    val appSettings by remember { container.settingsRepository.settings }
        .collectAsState(initial = com.tomato.clock.data.datastore.AppSettings())
    var chatModel by remember { mutableStateOf<String?>(null) }
    var chatProvider by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(chatModel, chatProvider) {
        container.aiClient.setModelSelection(chatProvider, chatModel)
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
    val trigger = detectChatTrigger(input)
    // @ / 选择器的候选源（跟随 Room）：只在当前对话层级可见范围内展示
    val allTodos by remember { container.pomodoroContainer.todoRepository.observeTodos() }.collectAsState(initial = emptyList())
    // 2026-12-27：目标对话可关联其他目标，临时注入其待办/资料上下文
    val allGoals by remember { container.pomodoroContainer.goalRepository.observeAll() }.collectAsState(initial = emptyList())
    val linkedGoalIds by vm.linkedGoalIds.collectAsState()
    var linkedPickerOpen by remember { mutableStateOf(false) }
    val workspaceDocs by remember { container.workspaceRepository.observeAll() }.collectAsState(initial = emptyList())
    val listState = rememberLazyListState()
    // 输入舱折射：把聊天内容录进 GraphicsLayer，输入舱玻璃后用模糊副本做背景（18dp 高斯）
    val chatLayer = rememberGraphicsLayer()
    var chatContentOrigin by remember { mutableStateOf(Offset.Zero) }
    var bottomOverlayPx by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    // 列表底部留白 = 悬浮区高度 + 8dp：停底时末条完整停在输入舱上方；
    // 滚动途中 / 键盘弹出时内容会穿过玻璃底，被 18dp 模糊副本折射出来。
    val bottomInset = with(density) {
        (bottomOverlayPx + 8.dp.roundToPx()).toDp()
    }
    val pendingEdit by vm.pendingEditText.collectAsState()
    // 2026-12-27 v10.1：自动追问——信息不全时先弹卡，答完再发送
    var clarifySend by remember { mutableStateOf<String?>(null) }
    var rollbackTarget by remember { mutableStateOf<ChatMessageEntity?>(null) }
    val inputFocus = remember { FocusRequester() }
    val attachScope = rememberCoroutineScope()
    var attachBusy by remember { mutableStateOf(false) }
    var attachNotice by remember { mutableStateOf<String?>(null) }
    // 0.4.7：本地不支持的文件格式 → 询问是否同意使用免费在线平台（第三方）转换
    var onlineUploadUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var onlineUploadName by remember { mutableStateOf("") }
    var importProgress by remember { mutableStateOf<WorkspaceParseProgress?>(null) }
    var importFileName by remember { mutableStateOf("") }
    // 2026-12-26：待办 AI / 学科 AI 右滑抽屉 —— todospace / subjectspace（本待办或本学科上传与生成的文件）
    var spaceOpen by remember { mutableStateOf(false) }
    var spaceDoc by remember { mutableStateOf<WorkspaceDocEntity?>(null) }
    val spaceSupported = scopeType == ChatScope.TODO || scopeType == ChatScope.SUBJECT
    val spaceDocs = remember(scopeType, scopeId, subjectName, workspaceDocs) {
        when (scopeType) {
            ChatScope.TODO -> workspaceDocs.filter { it.todoId == scopeId }
            ChatScope.SUBJECT -> workspaceDocs.filter { it.subject == subjectName }
            else -> emptyList()
        }
    }
    val spaceTitle = when (scopeType) {
        ChatScope.TODO -> "待办空间 · todospace"
        ChatScope.SUBJECT -> "学科空间 · subjectspace"
        else -> ""
    }

    // 输入 @ 的文件/学科/待办候选，或 / 的技能候选；都是随输入实时过滤的纯函数结果
    val atGroups = remember(trigger, scopeType, scopeId, subjectName, workspaceDocs, allTodos) {
        if (trigger?.kind == ChatTriggerKind.AT) {
            buildAtPickerGroups(scopeType, scopeId, subjectName, workspaceDocs, allTodos, trigger.query)
        } else emptyList()
    }
    val skillOptions = remember(trigger, scopeType) {
        if (trigger?.kind == ChatTriggerKind.SLASH) ChatSkills.filtered(scopeType, trigger.query) else emptyList()
    }

    // 0.4.7：上传解析（本地转换 / 图片与 PDF 视觉 OCR）；本地不支持的格式询问后可用免费在线平台转换。
    suspend fun performUpload(uri: android.net.Uri, allowOnline: Boolean) {
        try {
            val todo = container.pomodoroContainer.todoRepository.get(scopeId)
            val subject = todo?.subject.orEmpty()
            val parsed = WorkspaceFileParser(context, container.aiClient, container.lectureOcrClient).parse(
                uri, subject,
                onProgress = { p -> attachScope.launch { importProgress = p } },
                allowOnline = allowOnline
            )
            if (parsed.ok) {
                importFileName = parsed.title
                container.workspaceRepository.addSource(
                    todoId = scopeId, goalId = todo?.goalId, subject = subject,
                    kind = parsed.kind, title = parsed.title, content = parsed.content,
                    tags = "学科:${subject.ifBlank { "未分科" }},格式:${parsed.formatLabel.ifBlank { "资料" }},转换:Markdown", sourceName = parsed.title,
                    now = System.currentTimeMillis()
                )
                attachNotice = "已加入 todospace：${parsed.title}（${parsed.formatLabel.ifBlank { "资料" }} → Markdown，${parsed.content.length} 字）"
                onlineUploadUri = null
            } else if (parsed.unsupportedFormat && !allowOnline) {
                // 等用户明确同意后，才会把原文件上传到第三方 inktomd.com
                onlineUploadUri = uri
                onlineUploadName = parsed.title
                importProgress = null
                attachNotice = null
            } else {
                attachNotice = parsed.message
                importProgress = WorkspaceParseProgress(ParseStage.FAILED, parsed.message)
            }
        } catch (e: Exception) {
            attachNotice = "上传失败：${e.message ?: "未知错误"}"
            importProgress = WorkspaceParseProgress(ParseStage.FAILED, attachNotice.orEmpty())
        } finally {
            attachBusy = false
        }
    }

    // 融合升级：待办 AI 上传文档 / 照片 → 解析后放入该待办的 todospace（供本待办 AI 召回）
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        StrictExternalFlow.end()
        if (uri == null || attachBusy) { importProgress = null; return@rememberLauncherForActivityResult }
        importFileName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "上传资料"
        attachNotice = null
        attachBusy = true
        // 0.4.5 需求 8：上传一开始就把 todospace 抽屉拉开，让进度直接可见。
        spaceOpen = true
        attachScope.launch { performUpload(uri, false) }
    }

    // 0.4.37：待办 AI 添加资料支持「拍照」或「选择文件」二选一
    var showAttachChooser by remember { mutableStateOf(false) }
    var pendingChatCameraUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val chatCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        StrictExternalFlow.end()
        val uri = pendingChatCameraUri
        pendingChatCameraUri = null
        if (ok && uri != null && !attachBusy) {
            importFileName = "拍照资料.jpg"
            attachNotice = null
            attachBusy = true
            spaceOpen = true
            attachScope.launch { performUpload(uri, false) }
        } else if (ok) {
            importProgress = null
        }
    }
    val launchChatCamera: () -> Unit = {
        val uri = runCatching {
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            val file = File.createTempFile("chat-", ".jpg", dir)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
        if (uri == null) {
            attachNotice = "无法创建拍照文件，请改用「选择文件」上传"
        } else {
            pendingChatCameraUri = uri
            attachNotice = null
            importProgress = null
            StrictExternalFlow.begin()
            runCatching { chatCameraLauncher.launch(uri) }.onFailure {
                StrictExternalFlow.end()
                pendingChatCameraUri = null
                attachNotice = "相机不可用：${it.message ?: "启动失败"}，请改用「选择文件」上传"
            }
        }
    }
    val chatCameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchChatCamera()
        else attachNotice = "未授予相机权限，可在系统设置里允许后重试，或改用「选择文件」上传"
    }

    // 0.4.67：手动引用其他待办 todospace 的文件——拷贝一份到当前待办空间（kind=reference，来源标注在 sourceName）
    var showReferencePicker by remember { mutableStateOf(false) }
    var referenceBusy by remember { mutableStateOf(false) }
    suspend fun importReferenceSource(doc: WorkspaceDocEntity) {
        if (referenceBusy) return
        referenceBusy = true
        try {
            val repo = container.workspaceRepository
            val fromTodo = allTodos.firstOrNull { it.id == doc.todoId }
            val fromLabel = "引用自 #${doc.todoId}《${fromTodo?.title ?: "其他待办"}》"
            val target = container.pomodoroContainer.todoRepository.get(scopeId)
            // 0.4.70：整篇拷贝、按源文档 id 判重、记录来源链接全部收口到仓储，UI 不再各拼一套
            val result = repo.copyReferenceToTodo(
                sourceDocId = doc.id, targetTodoId = scopeId,
                targetGoalId = target?.goalId, targetSubject = target?.subject.orEmpty(),
                sourceLabel = fromLabel, now = System.currentTimeMillis()
            )
            showReferencePicker = false
            when (result) {
                is com.tomato.clock.data.repository.ReferenceCopyResult.Ok -> {
                    attachNotice = "已引用《${doc.title}》（来自待办：${fromTodo?.title ?: "#${doc.todoId}"}，共 ${result.chars} 字）"
                    spaceOpen = true
                }
                is com.tomato.clock.data.repository.ReferenceCopyResult.Duplicate ->
                    attachNotice = "《${doc.title}》已在当前待办空间，无需重复引用"
                com.tomato.clock.data.repository.ReferenceCopyResult.SourceMissing ->
                    attachNotice = "源文件不存在或已被删除，无法引用"
            }
        } catch (e: Exception) {
            attachNotice = "引用失败：${e.message ?: "未知错误"}"
        } finally {
            referenceBusy = false
        }
    }

    // 回退用户消息：VM 把原文交回 pendingEditText → 填回输入框并聚焦，供修改后重新发送
    LaunchedEffect(pendingEdit) {
        val pending = pendingEdit ?: return@LaunchedEffect
        inputField = TextFieldValue(pending, TextRange(pending.length))
        delay(80)
        runCatching { inputFocus.requestFocus() }
        delay(180)
        keyboard?.show()
        // 务必最后再清 pending：提前清会让 LaunchedEffect 的 key 变化而取消本协程，导致聚焦/键盘不执行
        vm.consumeEditText()
    }

    // 024 E-065：Termux RUN_COMMAND 权限（dangerous，Termux 定义）；/终端命令 发送前先申请运行时权限。
    // 权限通过后调用 vm.send(原文) → ChatViewModel 在对话内显示终端工具卡；不再有独立命令台。
    var pendingTerminalSend by remember { mutableStateOf<String?>(null) }
    var terminalPermissionNotice by remember { mutableStateOf<String?>(null) }
    val termuxPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingTerminalSend
        pendingTerminalSend = null
        if (granted && pending != null) {
            inputField = TextFieldValue("")
            keyboard?.hide()
            vm.send(pending)
        } else if (!granted) {
            terminalPermissionNotice = "未授予 Termux 命令权限：请在系统设置 → 应用 → 习刻 → 权限 → 其他权限 中允许后重试"
        }
    }

    // 025 T4 / A6 被动触发横幅：仅总管家页面组合时检测与 collect（非弹窗，FOCUS 无弹窗）
    var splitBanner by remember { mutableStateOf<Triple<Long, String, String>?>(null) }
    LaunchedEffect(scopeType) {
        if (scopeType == ChatScope.USER) {
            launch {
                container.stateUpdater.suggestEvents.collect { e ->
                    val t = container.pomodoroContainer.todoRepository.get(e.todoId)?.title ?: "待办 #${e.todoId}"
                    splitBanner = Triple(e.todoId, t, e.reason)
                }
            }
            val hits = container.stateUpdater.detectPassiveTriggers(System.currentTimeMillis())
            hits.lastOrNull()?.let { e ->
                val t = container.pomodoroContainer.todoRepository.get(e.todoId)?.title ?: "待办 #${e.todoId}"
                splitBanner = Triple(e.todoId, t, e.reason)
            }
        }
    }

    val sending = uiState is ChatUiState.Sending
    // 0.2.17 DSH 式「一个对话回合一个气泡」：连续 assistant 消息合成一个条目；流式/活动状态挂到同一气泡尾部。
    val timeline = remember(messages) { buildChatTimeline(messages) }
    val liveInAssistant = sending && timeline.lastOrNull() is ChatTimelineEntry.Assistant
    val liveSeparate = sending && messages.isNotEmpty() && !liveInAssistant
    val lastTimelineIndex = timeline.size - 1 + if (liveSeparate) 1 else 0
    // 工具轨迹写回后 messages.size 不变，必须把 toolTrace 长度纳入滚动 key
    val lastTraceLen = messages.lastOrNull()?.toolTrace?.length ?: 0
    // 工具卡状态（规划中→执行中→完成/超时）只改 content 不增消息数，必须把 content 纳入 key，
    // 否则卡片会被底部输入舱盖住；同样适用于确认/取消后。
    val lastMsg = messages.lastOrNull()
    LaunchedEffect(messages.size, lastMsg?.id, lastMsg?.content, lastTraceLen, sending) {
        if (messages.isNotEmpty() && lastTimelineIndex >= 0) {
            withFrameNanos { }   // 等新消息/首屏列表完成布局，否则 scrollToItem 会空转
            // 滚动到内容底部，末条完整停在输入舱上方
            listState.scrollToEnd(lastTimelineIndex)
        }
    }
    // 流式增量到达时跟随到底部；用 scrollToItem 避免高频 token 叠加动画队列
    LaunchedEffect(draft?.content?.length, draft?.reasoning?.length) {
        if (sending && draft != null) {
            withFrameNanos { }
            if (lastTimelineIndex >= 0) listState.scrollToEnd(lastTimelineIndex)
        }
    }
    // 底部悬浮区（suggestion / command / composer）高度变化后重新贴底
    LaunchedEffect(bottomOverlayPx) {
        if (messages.isNotEmpty() && bottomOverlayPx > 0 && lastTimelineIndex >= 0) {
            withFrameNanos { }   // 等底部 contentPadding 生效后再贴底
            listState.scrollToEnd(lastTimelineIndex)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LiquidGlassBackdrop(Modifier.matchParentSize())
        Column(modifier = Modifier.fillMaxSize()) {
            ChatGlassHeader(
                scopeType = scopeType, onBack = onClose, subjectName = subjectName,
                onOpenNotes = onOpenNotes, onOpenFiles = onOpenFiles, showHint = messages.isNotEmpty(),
                onOpenSpace = if (spaceSupported) ({ spaceOpen = true }) else null
            )
            // 提示已上移为 ChatGlassHeader 副标题（原独立行省出 ~20dp 对话空间）
            splitBanner?.let { (id, title, reason) ->
                GlassNotice(
                    title = "AI 建议拆分",
                    text = "$title——$reason",
                    kind = InkToneKind.Info,
                    actionText = "查看拆解",
                    onAction = { onOpenSplit(id) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
            notice?.let { n ->
                GlassNotice(
                    title = "提示",
                    text = n,
                    kind = InkToneKind.Warning,
                    actionText = "知道了",
                    onAction = { vm.clearNotice() },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
            attachNotice?.let { msg ->
                GlassNotice(
                    title = "待办空间",
                    text = msg,
                    kind = InkToneKind.Info,
                    actionText = "知道了",
                    onAction = { attachNotice = null },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
            terminalPermissionNotice?.let { msg ->
                GlassNotice(
                    title = "终端命令",
                    text = msg,
                    kind = InkToneKind.Warning,
                    actionText = "知道了",
                    onAction = { terminalPermissionNotice = null },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // 对话层：正常绘制同时录进 GraphicsLayer，供输入舱取作折射背景
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { chatContentOrigin = it.positionInRoot() }
                        .pointerInput(spaceSupported) {
                            if (!spaceSupported) return@pointerInput
                            var total = 0f
                            detectHorizontalDragGestures(
                                onHorizontalDrag = { change, dragAmount ->
                                    total += dragAmount
                                    if (total > 0f) change.consume()
                                },
                                onDragEnd = {
                                    if (total > 44.dp.toPx()) spaceOpen = true
                                    total = 0f
                                },
                                onDragCancel = { total = 0f }
                            )
                        }
                        .drawWithContent {
                            chatLayer.record { this@drawWithContent.drawContent() }
                            drawLayer(chatLayer)
                        }
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        // 底部留白=悬浮区高度-36dp：末条可透过玻璃折射，其余仍在舱上可读
                        contentPadding = PaddingValues(top = 10.dp, bottom = bottomInset)
                    ) {
                        if (messages.isEmpty()) {
                            item(key = "chat-empty") {
                                ChatEmpty(
                                    scopeType = scopeType,
                                    subjectName = subjectName,
                                    sending = sending,
                                    onPrompt = { prompt -> vm.send(prompt) },
                                    modifier = Modifier.fillParentMaxHeight()
                                )
                            }
                        }
                        itemsIndexed(timeline, key = { _, entry -> entry.key }) { index, entry ->
                            val isLastTimeline = index == timeline.lastIndex
                            when (entry) {
                                is ChatTimelineEntry.User -> ChatBubble(
                                    role = ChatRoles.USER, text = entry.message.content,
                                    onLongPress = { if (!sending) rollbackTarget = entry.message }
                                )
                                is ChatTimelineEntry.Terminal -> TerminalToolCard(
                                    message = entry.message,
                                    onConfirm = { vm.confirmTerminal(entry.message) },
                                    onCancel = { vm.cancelTerminal(entry.message) }
                                )
                                is ChatTimelineEntry.Assistant -> AssistantTurnBubble(
                                    messages = entry.messages,
                                    live = if (isLastTimeline && sending) draft else null,
                                    liveActive = isLastTimeline && sending,
                                    activity = if (isLastTimeline && sending) agentActivity else null,
                                    onLongPress = { m -> if (!sending) rollbackTarget = m },
                                    onReplay = { msg ->
                                        when (msg.replayKind) {
                                            ChatReplayKind.LECTURE -> {
                                                val lesson = ChatReplayCodec.decodeLecture(msg.replayPayload)
                                                if (lesson != null) onReplayLecture?.invoke(lesson, scopeType, scopeId, subjectName)
                                            }
                                            ChatReplayKind.PODCAST -> {
                                                val script = ChatReplayCodec.decodePodcast(msg.replayPayload)
                                                if (script != null) onReplayPodcast?.invoke(script, scopeType, scopeId, subjectName)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                        if (liveSeparate) {
                            item(key = "chat-live") { StreamingBubble(draft, agentActivity) }
                        }
                    }
                }
                // 底部悬浮区：卡片 / 输入舱浮在对话上（高度实时计入列表底部留白）
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged { bottomOverlayPx = it.height }
                ) {
                    askState?.let { ask ->
                        AskQuestionCard(
                            questions = ask.questions,
                            onSubmit = { vm.answerAsk(it) },
                            onDismiss = { vm.dismissAsk() }
                        )
                    }
                    toolPlan?.let { plan ->
                        ToolPlanCard(
                            plan = plan,
                            onConfirm = { vm.confirmToolPlan() },
                            onDismiss = { vm.dismissToolPlan() }
                        )
                    }
                    taskProgress?.let { progress ->
                        TaskProgressCard(progress = progress, onDismiss = { vm.dismissTaskProgress() })
                    }
                    confirmAction?.let { state ->
                        ConfirmActionCard(
                            request = state.request,
                            onConfirm = { vm.answerConfirm(true) },
                            onCancel = { vm.answerConfirm(false) }
                        )
                    }
                    suggestion?.let { s ->
                        TodoSuggestCard(
                            suggestion = s,
                            onConfirm = { vm.confirmSuggestedTodo(s) },
                            onDismiss = { vm.dismissSuggestion() }
                        )
                    }
                    progress?.let { p ->
                        ProgressEvalCard(
                            eval = p.second,
                            onConfirm = { vm.confirmProgress(p.first, p.second.progress) },
                            onLocalEstimate = { vm.confirmProgress(p.first, null) },
                            onDismiss = { vm.dismissProgress() }
                        )
                    }
                    (uiState as? ChatUiState.Error)?.let { err ->
                        GlassNotice(
                            title = "AI 对话",
                            text = err.message,
                            kind = InkToneKind.Warning,
                            actionText = if (err.retryable) "重试" else null,
                            onAction = if (err.retryable) ({ vm.retry() }) else null,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }

                    // 输入触发选择器：@ 引用文件/学科/待办；/ 选技能。
                    if (trigger != null && !sending) {
                        when (trigger.kind) {
                            ChatTriggerKind.AT -> ChatAtPicker(
                                groups = atGroups,
                                query = trigger.query,
                                onPick = { row ->
                                    val newText = replaceChatTrigger(input, trigger, row.token) + " "
                                    // 用 TextFieldValue 把光标放到插入 token 之后，用户可继续接着打字
                                    inputField = TextFieldValue(newText, TextRange(newText.length))
                                    inputFocus.requestFocus()
                                }
                            )
                            ChatTriggerKind.SLASH -> ChatSkillPicker(
                                skills = skillOptions,
                                query = trigger.query,
                                onPick = { skill ->
                                    // 只插入紧凑的 /技能名 token（输入框会底纹高亮），发送时再展开为 prompt；
                                    // /终端命令 由 onSend 拦截，交给 Termux AI 规划、确认、执行。
                                    val newText = replaceChatTrigger(input, trigger, ChatSkills.tokenFor(skill)) + " "
                                    inputField = TextFieldValue(newText, TextRange(newText.length))
                                    inputFocus.requestFocus()
                                }
                            )
                        }
                    }

                    // 2026-12-27：目标对话——可引入其他目标上下文（最多 2 个）
                    if (scopeType == ChatScope.GOAL) {
                        val candidates = allGoals.filter { it.id != scopeId && (it.status == 0 || it.status == 3) }
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                linkedGoalIds.mapNotNull { id -> allGoals.find { it.id == id } }.forEach { g ->
                                    GlassPillButton(
                                        text = g.title.take(8),
                                        onClick = { vm.toggleLinkedGoal(g.id) },
                                        active = true
                                    )
                                }
                                GlassPillButton(
                                    text = if (linkedPickerOpen) "收起关联" else "关联其他目标",
                                    onClick = { linkedPickerOpen = !linkedPickerOpen }
                                )
                                if (linkedGoalIds.isNotEmpty()) {
                                    Text(
                                        "已临时引入 ${linkedGoalIds.size} 个目标的待办与资料",
                                        fontSize = 10.sp,
                                        color = rememberGlassPalette().muted
                                    )
                                }
                            }
                            if (linkedPickerOpen) {
                                if (candidates.isEmpty()) {
                                    Text(
                                        "没有可关联的其他目标",
                                        fontSize = 11.sp,
                                        color = rememberGlassPalette().muted,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                } else {
                                    candidates.take(8).forEach { g ->
                                        val selected = g.id in linkedGoalIds
                                        GlassPillButton(
                                            text = (if (selected) "✓ " else "") + g.title.take(14),
                                            onClick = { vm.toggleLinkedGoal(g.id) },
                                            active = selected,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                    Text(
                                        "最多同时关联 2 个，仅对本轮对话生效",
                                        fontSize = 10.sp,
                                        color = rememberGlassPalette().muted,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    ChatComposer(
                        input = inputField,
                        focusRequester = inputFocus,
                        onInputChange = { inputField = it },
                        placeholder = when (scopeType) {
                            ChatScope.TODO -> "聊聊这条待办…"
                            ChatScope.GOAL -> "聊聊这个目标…"
                            ChatScope.BUDGET -> "聊聊你的预算和花销…"
                            else -> "说点什么…"
                        },
                        showAttach = scopeType == ChatScope.TODO,
                        attachBusy = attachBusy,
                        attachLabel = attachLabel(importProgress),
                        onAttach = {
                            // 0.4.37：先让用户选择「拍照」还是「选择文件」
                            importProgress = null
                            attachNotice = null
                            showAttachChooser = true
                        },
                        canSend = input.isNotBlank() && !sending,
                        sending = sending,
                        modelLabel = chatModel ?: "auto",
                        modelGroups = modelGroups,
                        showModelPicker = appSettings.aiEnabled &&
                            (modelGroups.isNotEmpty() || appSettings.aiProviders.isNotEmpty()),
                        onSelectModel = { providerId, model ->
                            chatProvider = providerId
                            chatModel = model
                        },
                        onStop = { vm.stop() },
                        onSend = {
                            val t = input
                            val wantsTerminal = scopeType == ChatScope.USER && ChatSkills.commandIntent(t) != null
                            // 0.3.0：/AI 讲题 由 ChatViewModel 识别并打开讲题页；不要先被「信息补全」追问拦住
                            val routedIntent = com.tomato.clock.domain.chat.ChatIntentRouter.detect(t)
                            val wantsLecture = routedIntent != null
                            if (wantsTerminal && !hasTermuxPermission(context)) {
                                // 先申请运行时权限；授予后回调里 vm.send(原文) → 对话内工具卡
                                pendingTerminalSend = t
                                terminalPermissionNotice = null
                                termuxPermissionLauncher.launch(TERMUX_PERMISSION)
                            } else {
                                inputField = TextFieldValue("")
                                if (wantsTerminal) keyboard?.hide()
                                val scene = com.tomato.clock.domain.clarify.ClarifyTrigger.sceneFor(scopeType)
                                if (!wantsTerminal && !wantsLecture && com.tomato.clock.domain.clarify.ClarifyTrigger.shouldAsk(scene, t)) {
                                    // 信息不全：先追问（任何 AI 场景都可能触发）
                                    clarifySend = t
                                } else {
                                    vm.send(t)
                                }
                            }
                        },
                        backdropLayer = chatLayer,
                        backdropSource = chatContentOrigin
                    )
                }
            }
        }
        clarifySend?.let { original ->
            com.tomato.clock.ui.components.AutoClarifyDialog(
                scene = com.tomato.clock.domain.clarify.ClarifyTrigger.sceneFor(scopeType),
                topic = original.take(40),
                context = "用户在${scopeType}对话里的原始请求：$original",
                originalInput = original,
                onProceed = { enriched ->
                    clarifySend = null
                    vm.send(enriched)
                },
                onDismiss = {
                    clarifySend = null
                    // 取消时把原文放回输入框，便于修改
                    inputField = TextFieldValue(original)
                }
            )
        }
        // 2026-12-26：右滑抽屉 —— 待办/学科空间文件
        if (spaceSupported) {
            SpaceDrawer(
                visible = spaceOpen,
                title = spaceTitle,
                docs = spaceDocs,
                importProgress = importProgress,
                importFileName = importFileName,
                onImportReference = if (scopeType == ChatScope.TODO) ({ showReferencePicker = true }) else null,
                onClose = { spaceOpen = false },
                onOpenDoc = { spaceOpen = false; spaceDoc = it }
            )
        }
    }

    spaceDoc?.let { doc ->
        SpaceDocDialog(doc = doc, onDismiss = { spaceDoc = null })
    }

    // 0.4.37：添加资料方式选择（拍照 / 选择文件）
    if (showAttachChooser) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showAttachChooser = false },
            title = { Text("添加资料") },
            text = {
                Column {
                    Text("拍照生成照片资料，或从文件中选择文档 / 图片，解析后加入当前待办空间。")
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.material3.TextButton(onClick = {
                        showAttachChooser = false
                        showReferencePicker = true
                    }) { Text("引用其他待办的文件") }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showAttachChooser = false
                    val granted = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) launchChatCamera()
                    else chatCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }) { Text("拍照") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showAttachChooser = false
                    // 0.4.4 严格模式：上传选择器临时放行；回调里立刻关闭放行窗口
                    StrictExternalFlow.begin()
                    documentPicker.launch(arrayOf("*/*"))
                }) { Text("选择文件") }
            }
        )
    }

    // 0.4.67：两级选择——先选来源待办，再选该待办 todospace 里的文件，拷贝引用到当前待办空间
    if (showReferencePicker) {
        ReferencePickerDialog(
            todos = allTodos,
            docs = workspaceDocs,
            currentTodoId = scopeId,
            busy = referenceBusy,
            onDismiss = { showReferencePicker = false },
            onPick = { doc -> attachScope.launch { importReferenceSource(doc) } }
        )
    }

    // 0.4.7：本地不支持的格式 → 明确告知会上传第三方，用户同意后才调用免费在线转换 inktomd.com
    onlineUploadUri?.let { uri ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { onlineUploadUri = null },
            title = { Text("用免费在线转换这个文件？") },
            text = {
                Text(
                    "本地暂不支持「${onlineUploadName.ifBlank { "这个文件" }}」这种格式。\n\n" +
                        "可以把原文件上传到免费的 inktomd.com（无需注册，约 50 次/小时/IP）转换并提取为 Markdown。" +
                        "\n\n文件会离开本机并被第三方处理，敏感资料请选择取消。"
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    onlineUploadUri = null
                    attachBusy = true
                    spaceOpen = true
                    attachScope.launch { performUpload(uri, true) }
                }) { Text("上传并转换") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { onlineUploadUri = null }) { Text("取消") }
            }
        )
    }

    rollbackTarget?.let { target ->
        RollbackConfirmDialog(
            target = target,
            trailingCount = messages.count { it.id > target.id },
            onDismiss = { rollbackTarget = null },
            onConfirm = {
                rollbackTarget = null
                vm.rollback(target)
            }
        )
    }
}

/**
 * scrollToItem 只会把目标项顶到上方；再向前滚到列表真正的末尾（包含底部 contentPadding），
 * 然后退回 [revealPx]（玻璃重叠余量）让末条完整停在输入舱上方。用户继续上滑即可看到折射预览。
 */
private suspend fun LazyListState.scrollToEnd(target: Int, revealPx: Int = 0) {
    scrollToItem(target, 100_000)
    scrollBy(1_000_000f)
    if (revealPx > 0) scrollBy(-revealPx.toFloat())
}

/** 024 E-065：Termux RUN_COMMAND 权限（Termux 定义的 dangerous 权限） */
private const val TERMUX_PERMISSION = "com.termux.permission.RUN_COMMAND"

private fun hasTermuxPermission(context: Context): Boolean =
    context.checkSelfPermission(TERMUX_PERMISSION) == PackageManager.PERMISSION_GRANTED

/* ------------------------------ 头部 ------------------------------ */

@Composable
private fun ChatGlassHeader(
    scopeType: Int,
    onBack: () -> Unit,
    subjectName: String = "",
    onOpenNotes: (() -> Unit)? = null,
    onOpenFiles: (() -> Unit)? = null,
    showHint: Boolean = false,
    onOpenSpace: (() -> Unit)? = null
) {
    val p = rememberGlassPalette()
    val headerAction: Pair<String, () -> Unit>? = when {
        scopeType == ChatScope.USER && onOpenFiles != null -> "我的文件" to onOpenFiles
        scopeType == ChatScope.TODO && onOpenNotes != null -> "学习笔记" to onOpenNotes
        scopeType == ChatScope.SUBJECT && onOpenSpace != null -> "学科空间" to onOpenSpace
        scopeType == ChatScope.TODO && onOpenSpace != null -> "待办空间" to onOpenSpace
        else -> null
    }
    val title = when (scopeType) {
        ChatScope.TODO -> "待办对话"
        ChatScope.GOAL -> "目标对话"
        ChatScope.SUBJECT -> if (subjectName.isNotBlank()) "学科对话 · $subjectName" else "学科对话"
        ChatScope.HEALTH -> "健康 AI"
        ChatScope.BUDGET -> "预算 AI"
        else -> "智能管家"
    }
    // 有消息后副标题让位给长按提示：提示上移进顶栏，省掉原来的一条独立小字行
    val subtitle = if (showHint) {
        "长按消息可回退或重新生成"
    } else when (scopeType) {
        ChatScope.TODO -> "围绕这一件事，循序推进"
        ChatScope.GOAL -> "把大目标，拆成下一步"
        ChatScope.SUBJECT -> "本学科全部待办索引与 subjectspace"
        ChatScope.HEALTH -> "睡眠 · 步数 · 心率 · 消耗，实时同步"
        ChatScope.BUDGET -> "本月收支 · 分类 · 限额 · 消费建议"
        else -> "随时聊聊，让今天更从容"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(p.chipFill)
                .border(1.dp, p.chipBorder, CircleShape)
                .clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = p.text, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = p.text)
            Spacer(Modifier.height(1.dp))
            Text(subtitle, fontSize = 11.sp, color = p.muted, letterSpacing = 0.5.sp)
        }
        // 统一顶栏入口：智能管家「我的文件」/ 待办对话「学习笔记」，都在标题右侧、AI 印章左侧
        if (headerAction != null) {
            GlassPillButton(
                text = headerAction.first,
                onClick = headerAction.second,
                leadingGlyph = "▤",
                modifier = Modifier.padding(end = 8.dp)
            )
        }
        AssistantSeal(size = 38, font = 12.sp)
    }
}

@Composable
private fun AssistantSeal(size: Int = 26, font: androidx.compose.ui.unit.TextUnit = 9.sp) {
    val p = rememberGlassPalette()
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(p.accentTop, p.accentBottom)))
            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text("AI", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black, fontSize = font, color = p.onAccent)
    }
}

/* ------------------------------ 空态 ------------------------------ */

private data class ChatWelcomeCopy(
    val badge: String,
    val title: String,
    val body: String,
    val prompts: List<String>,
    val hint: String
)

private fun welcomeCopy(scopeType: Int, subjectName: String = ""): ChatWelcomeCopy = when (scopeType) {
    ChatScope.TODO -> ChatWelcomeCopy(
        badge = "待办对话",
        title = "这一件事，\n从哪一步开始？",
        body = "把难点、卡点或现在的进度说出来，一起把它拆小。",
        prompts = listOf("帮我拆解这条待办", "这个待办该从哪开始？", "帮我评估一下现在的进度"),
        hint = "向右滑动可查看 todospace 文件；AI 的建议确认后才生效"
    )
    ChatScope.GOAL -> ChatWelcomeCopy(
        badge = "目标对话",
        title = "离目标，\n还差哪一步？",
        body = "一起看看节奏，或把目标拆成今天就能做的事。",
        prompts = listOf("这个目标该怎么推进？", "帮我排接下来的节奏", "这个目标还差哪些关键动作？"),
        hint = "AI 的拆解建议需确认后才会创建待办"
    )
    ChatScope.SUBJECT -> ChatWelcomeCopy(
        badge = "学科 AI · ${subjectName.ifBlank { "本学科" }}",
        title = "这门学科，\n从哪里串起来？",
        body = "我会带着本学科的待办索引与学科空间来回答。",
        prompts = listOf("帮我梳理这门学科的待办和资料", "现在最该先补哪一块？", "回顾已完成待办的关键结论"),
        hint = "向右滑动可查看 subjectspace 文件；学科 AI 可索引本学科全部待办"
    )
    ChatScope.HEALTH -> ChatWelcomeCopy(
        badge = "健康 AI",
        title = "今天身体\n状态怎么样？",
        body = "我会带着睡眠、步数、心率与近 7 天记录来回答。",
        prompts = listOf("帮我看看昨晚睡得怎么样", "今天活动量够吗？", "给我一条今晚的作息建议"),
        hint = "健康数据来自 Health Connect；只保存在本机"
    )
    ChatScope.BUDGET -> ChatWelcomeCopy(
        badge = "预算 AI",
        title = "这个月的钱，\n都花在哪了？",
        body = "我会带着本月收支、分类、限额与最近流水，帮你把预算讲清楚。",
        prompts = listOf("本月花得怎么样？", "哪些类目花超了？", "帮我看看还能怎么省"),
        hint = "预算数据仅来自本机账本；想深入分析就直接问"
    )
    else -> ChatWelcomeCopy(
        badge = "智能管家",
        title = "今天，\n想聊点什么？",
        body = "说说你的计划、困惑，或者让我看看现在的学习节奏。",
        prompts = listOf("今天该先做什么？", "帮我安排今天的节奏", "最近的学习状态怎么样？"),
        hint = "也可以直接输入「加待办:标题」记一条待办"
    )
}

@Composable
private fun ChatEmpty(scopeType: Int, subjectName: String = "", sending: Boolean, onPrompt: (String) -> Unit, modifier: Modifier = Modifier) {
    val p = rememberGlassPalette()
    val copy = welcomeCopy(scopeType, subjectName)
    // 0.4.2 修复：空态内容高于可视区时，原先被 Column 逐条压缩（提示行被挤成细条、hint 直接消失）。
    // 这里让空态自身可滚动：空间足够仍居中，内容超长则整体上滑而不裁切。
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        GlassBadge(text = copy.badge, kind = InkToneKind.Accent)
        Spacer(Modifier.height(14.dp))
        Text(
            text = copy.title,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 28.sp,
            lineHeight = 35.sp,
            color = p.text,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = copy.body,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = p.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 14.dp)
        )
        Spacer(Modifier.height(18.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            copy.prompts.forEach { prompt ->
                GlassPromptRow(text = prompt, enabled = !sending) { onPrompt(prompt) }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(copy.hint, fontSize = 11.sp, lineHeight = 17.sp, color = p.muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun GlassPromptRow(text: String, enabled: Boolean, onClick: () -> Unit) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f)
            .clip(shape)
            .background(p.chipFill)
            .border(1.dp, p.chipBorder, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("✦", fontSize = 12.sp, color = p.accent)
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 14.sp, color = p.text, modifier = Modifier.weight(1f))
        Text("→", fontSize = 14.sp, color = p.muted)
    }
}

/* ------------------------------ 气泡 ------------------------------ */

/** 一条对话消息；assistant 支持 Markdown/公式、可折叠思维链、token 用量，长按可回退重编。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatBubble(
    role: Int,
    text: String,
    reasoning: String = "",
    completionTokens: Int = 0,
    reasoningTokens: Int = 0,
    onLongPress: () -> Unit = {}
) {
    val p = rememberGlassPalette()
    if (role == ChatRoles.USER) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 6.dp, bottomStart = 22.dp)
            Box(
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .clip(shape)
                    .combinedClickable(onClick = {}, onLongClick = onLongPress)
                    .background(Brush.verticalGradient(listOf(p.userTop, p.userBottom)), shape)
                    .border(1.dp, Color.White.copy(alpha = if (p.isDark) 0.18f else 0.12f), shape)
                    .padding(horizontal = 15.dp, vertical = 10.dp)
            ) {
                Text(text = text, fontSize = 15.sp, lineHeight = 23.sp, color = p.userInk)
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.Top
        ) {
            AssistantSeal(size = 26)
            Spacer(Modifier.width(8.dp))
            val shape = RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp)
            GlassSurface(
                modifier = Modifier.widthIn(max = 306.dp).clip(shape).combinedClickable(onClick = {}, onLongClick = onLongPress),
                shape = shape
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                    if (reasoning.isNotBlank()) {
                        ReasoningChain(
                            text = reasoning,
                            streaming = false,
                            tokenCount = if (reasoningTokens > 0) reasoningTokens else completionTokens
                        )
                        if (text.isNotBlank()) Spacer(Modifier.height(10.dp))
                    }
                    if (text.isNotBlank()) {
                        InkMarkdownText(text = text, p = p, baseSize = 15.sp, lineHeight = 24.sp)
                    }
                    val consumed = if (completionTokens > 0) completionTokens else reasoningTokens
                    if (consumed > 0) {
                        Spacer(Modifier.height(7.dp))
                        Text(
                            text = "本次消耗 $consumed tokens" +
                                if (reasoningTokens > 0) " · 思维链 $reasoningTokens tokens" else "",
                            fontSize = 11.sp,
                            color = p.muted
                        )
                    }
                }
            }
        }
    }
}

/**
 * 0.2.17：一个 Agent 回合 = 一个对话气泡（DSH/Trae 式）。
 * 同一用户发言后的多轮 assistant 文本、思维链、工具轨迹/回执全部收在同一个玻璃气泡里；
 * 流式草稿与「正在调用 xxx 工具…」状态追加在同气泡尾部，不再每条中间回复单开气泡。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AssistantTurnBubble(
    messages: List<ChatMessageEntity>,
    live: StreamingDraft?,
    liveActive: Boolean,
    activity: String?,
    onLongPress: (ChatMessageEntity) -> Unit,
    onReplay: (ChatMessageEntity) -> Unit = {}
) {
    val p = rememberGlassPalette()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        AssistantSeal(size = 26)
        Spacer(Modifier.width(8.dp))
        val shape = RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp)
        GlassSurface(modifier = Modifier.weight(1f), shape = shape) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                messages.forEachIndexed { index, message ->
                    if (index > 0) TurnBlockDivider()
                    AssistantTurnBlock(message = message, onLongPress = onLongPress, onReplay = onReplay)
                }
                if (liveActive) {
                    if (messages.isNotEmpty()) TurnBlockDivider()
                    LiveAssistantTail(draft = live, activity = activity)
                }
                val completion = messages.sumOf { it.completionTokens }
                val reasoning = messages.sumOf { it.reasoningTokens }
                val consumed = if (completion > 0) completion else reasoning
                if (!liveActive && consumed > 0) {
                    Spacer(Modifier.height(7.dp))
                    Text(
                        text = "本次消耗 $consumed tokens" +
                            if (reasoning > 0) " · 思维链 $reasoning tokens" else "",
                        fontSize = 11.sp,
                        color = p.muted
                    )
                }
            }
        }
    }
}

@Composable
private fun TurnBlockDivider() {
    val p = rememberGlassPalette()
    Spacer(Modifier.height(10.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.chipBorder.copy(alpha = 0.65f)))
    Spacer(Modifier.height(10.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AssistantTurnBlock(message: ChatMessageEntity, onLongPress: (ChatMessageEntity) -> Unit, onReplay: (ChatMessageEntity) -> Unit = {}) {
    val p = rememberGlassPalette()
    val traces = remember(message.toolTrace) { ChatToolTraces.decode(message.toolTrace) }
    // 0.4.14：旧版本漏解析的回复可能把 [TOOL] JSON 落进正文；展示时只保留自然语言，协议不露给用户。
    val displayContent = remember(message.content) { ChatTools.visibleText(message.content) }
    val chainTokens = if (message.reasoningTokens > 0) message.reasoningTokens else message.completionTokens
    Column(
        modifier = Modifier.fillMaxWidth().combinedClickable(
            onClick = {},
            onLongClick = { onLongPress(message) }
        )
    ) {
        if (message.reasoning.isNotBlank()) {
            ReasoningChain(text = message.reasoning, streaming = false, tokenCount = chainTokens)
            if (displayContent.isNotBlank() || traces.isNotEmpty()) Spacer(Modifier.height(10.dp))
        }
        if (displayContent.isNotBlank()) {
            InkMarkdownText(text = displayContent, p = p, baseSize = 15.sp, lineHeight = 24.sp)
        }
        if (traces.isNotEmpty()) {
            if (displayContent.isNotBlank() || message.reasoning.isNotBlank()) Spacer(Modifier.height(8.dp))
            ToolTraceBlock(entries = traces, onLongPress = { onLongPress(message) })
        }
        if (message.replayKind.isNotBlank() && message.replayPayload.isNotBlank()) {
            val label = ChatReplayCodec.buttonLabel(message.replayKind)
            if (label.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                GlassPillButton(text = label, onClick = { onReplay(message) })
            }
        }
    }
}

/**
 * 0.2.19：DSH 式工具调用披露列表。
 * 折叠态是一行「>_ 工具名 · 参数摘要」；点开在同一位置显示「输入 / 输出」卡片。
 * 工具结果不再作为大段正文气泡露出来；旧版只有 name/ok 的轨迹退回分组摘要（无明细可展开）。
 */
@Composable
private fun ToolTraceBlock(entries: List<ChatToolTraceEntry>, onLongPress: () -> Unit) {
    val detailed = entries.any { it.hasDetail }
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        if (detailed) {
            entries.forEach { entry -> ToolCallRow(entry = entry, onLongPress = onLongPress) }
        } else {
            ChatToolTraces.grouped(entries).forEach { (entry, count) -> LegacyToolTraceRow(entry = entry, count = count) }
        }
    }
}

/** 一条可展开的工具调用：标题/摘要行是披露按钮，输入输出卡片不参与点击，避免展开后误收起 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ToolCallRow(entry: ChatToolTraceEntry, onLongPress: () -> Unit) {
    val p = rememberGlassPalette()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val expandable = entry.input.isNotBlank() || entry.output.isNotBlank()
    val firstOutputLine = remember(entry.output) {
        entry.output.lineSequence().firstOrNull()?.trim().orEmpty()
    }
    val summary = when {
        entry.ok == false && firstOutputLine.isNotBlank() -> firstOutputLine
        entry.summary.isNotBlank() -> entry.summary
        firstOutputLine.isNotBlank() -> firstOutputLine
        entry.ok == null -> "待确认"
        else -> "已调用"
    }
    val failure = entry.ok == false
    val rowModifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(8.dp))
        .then(
            if (expandable) Modifier.combinedClickable(
                onClick = { expanded = !expanded },
                onLongClick = { onLongPress() }
            ) else Modifier
        )
        .padding(vertical = 5.dp)
    Column(Modifier.fillMaxWidth()) {
        Row(modifier = rowModifier, verticalAlignment = Alignment.CenterVertically) {
            ToolGlyph(p)
            Spacer(Modifier.width(5.dp))
            Text(
                text = entry.name,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(7.dp))
            Text("·", fontSize = 12.sp, color = p.muted.copy(alpha = 0.55f))
            Spacer(Modifier.width(7.dp))
            Text(
                text = summary,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = if (failure) MaterialTheme.colorScheme.error else p.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (expandable) {
                Spacer(Modifier.width(4.dp))
                Text(if (expanded) "▴" else "▾", fontSize = 11.sp, color = p.muted)
            }
        }
        if (expanded && expandable) {
            ToolIoCard(entry = entry)
        }
    }
}

/** 旧版（只有 name/ok）轨迹的紧凑回退：无明细可展开，仍按 DSH 的图标·标题·摘要行排布 */
@Composable
private fun LegacyToolTraceRow(entry: ChatToolTraceEntry, count: Int) {
    val p = rememberGlassPalette()
    val failure = entry.ok == false
    val summary = when (entry.ok) {
        true -> if (count > 1) "已调用 $count 次" else "已调用"
        false -> if (count > 1) "调用失败 ×$count" else "调用失败"
        null -> if (count > 1) "待确认 ×$count" else "待确认"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolGlyph(p)
        Spacer(Modifier.width(5.dp))
        Text(
            text = entry.name,
            fontSize = 12.sp,
            fontWeight = FontWeight.Normal,
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(7.dp))
        Text("·", fontSize = 12.sp, color = p.muted.copy(alpha = 0.55f))
        Spacer(Modifier.width(7.dp))
        Text(
            text = summary,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = if (failure) MaterialTheme.colorScheme.error else p.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/** DSH 风格 leading：只留一个低存在感的终端字形，不再套描边 chip；颜色只负责指路 */
@Composable
private fun ToolGlyph(p: GlassPalette) {
    Box(Modifier.width(18.dp), contentAlignment = Alignment.CenterStart) {
        Text(">_", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = p.accent)
    }
}

/** 展开态 IN/OUT 卡：左侧 gutter 标签，右侧可滚动内容，细边 + codeFill 底，与 DSH 的 ioCard 同构 */
@Composable
private fun ToolIoCard(entry: ChatToolTraceEntry) {
    val p = rememberGlassPalette()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 2.dp, bottom = 5.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(p.codeFill)
            .border(1.dp, p.chipBorder.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (entry.input.isNotBlank()) {
            ToolIoSection(label = "输入", text = entry.input, mono = true, error = false)
        }
        if (entry.input.isNotBlank() && entry.output.isNotBlank()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.chipBorder.copy(alpha = 0.55f)))
        }
        if (entry.output.isNotBlank()) {
            ToolIoSection(label = "输出", text = entry.output, mono = false, error = entry.ok == false)
        }
    }
}

@Composable
private fun ToolIoSection(label: String, text: String, mono: Boolean, error: Boolean) {
    val p = rememberGlassPalette()
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            fontSize = 10.sp,
            letterSpacing = 0.8.sp,
            color = p.muted.copy(alpha = 0.86f),
            modifier = Modifier.width(26.dp).padding(top = 1.dp)
        )
        Text(
            text = text,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            color = if (error) MaterialTheme.colorScheme.error else p.text,
            modifier = Modifier
                .weight(1f)
                .heightIn(max = 132.dp)
                .verticalScroll(rememberScrollState())
        )
    }
}

/** 气泡尾部的流式内容：思考折叠行（默认折叠、一行实时预览）+ 工具活动行 + 正文增量光标 */
@Composable
private fun LiveAssistantTail(draft: StreamingDraft?, activity: String?) {
    val p = rememberGlassPalette()
    val visibleDraft = remember(draft?.content) { ChatTools.streamingText(draft?.content.orEmpty()) }
    val hasDraft = draft != null && (visibleDraft.isNotBlank() || draft.reasoning.isNotBlank())
    if (!hasDraft) {
        ActivityDotsRow(activity = activity ?: "正在思考…")
        return
    }
    val activityText = activity?.takeIf { it.isNotBlank() }
    if (activityText != null && !activityText.startsWith("正在思考")) {
        ActivityDotsRow(activity = activityText, color = p.accent)
        Spacer(Modifier.height(7.dp))
    }
    if (draft!!.reasoning.isNotBlank()) {
        ReasoningChain(text = draft.reasoning, streaming = true)
        if (visibleDraft.isNotBlank()) Spacer(Modifier.height(10.dp))
    }
    if (visibleDraft.isNotBlank()) {
        Row(verticalAlignment = Alignment.Bottom) {
            InkMarkdownText(
                text = visibleDraft,
                p = p,
                modifier = Modifier.weight(1f, fill = false),
                baseSize = 15.sp,
                lineHeight = 24.sp
            )
            Spacer(Modifier.width(2.dp))
            Text("▍", fontSize = 15.sp, color = p.accent)
        }
    }
}

/** 活动状态 + 三点脉动；用作气泡尾部的实时状态行 */
@Composable
private fun ActivityDotsRow(activity: String?, color: Color = rememberGlassPalette().muted, modifier: Modifier = Modifier) {
    val p = rememberGlassPalette()
    val transition = rememberInfiniteTransition(label = "thinking")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "thinking-phase"
    )
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = activity?.takeIf { it.isNotBlank() } ?: "正在思考",
            fontSize = 13.sp,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Spacer(Modifier.width(8.dp))
        repeat(3) { i ->
            val phase = (t + i * 0.22f) % 1f
            val dotAlpha = 0.28f + 0.72f * sin(phase * PI).toFloat().coerceIn(0f, 1f)
            Box(Modifier.padding(start = if (i == 0) 0.dp else 4.dp).size(4.dp).alpha(dotAlpha).background(p.accent, CircleShape))
        }
    }
}

/**
 * 可折叠思维链：默认折叠（含流式思考）；流式中折叠态显示一行实时思考预览，点击标题行展开/收起。
 * 仅展示，不把 reasoning 发回模型上下文；用 token 数展示（tokenCount=0 时只写「思维链」）。
 * 正文/思维链均走 InkMarkdownText（支持 Markdown 与 $…$ / $$…$$ 公式，流式半截安全）。
 */
@Composable
private fun ReasoningChain(text: String, streaming: Boolean, tokenCount: Int = 0, modifier: Modifier = Modifier) {
    val p = rememberGlassPalette()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val label = when {
        streaming -> "思维链 · 思考中"
        tokenCount > 0 -> "思维链 · $tokenCount tokens"
        else -> "思维链"
    }
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("✦", fontSize = 11.sp, color = p.accent)
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 11.sp, color = p.muted, letterSpacing = 0.4.sp)
            Spacer(Modifier.weight(1f))
            Text(if (expanded) "收起" else "展开", fontSize = 11.sp, color = p.accent)
            Spacer(Modifier.width(3.dp))
            Text(if (expanded) "▴" else "▾", fontSize = 11.sp, color = p.accent)
        }
        if (!expanded && streaming) {
            val preview = reasoningPreview(text)
            if (preview.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = preview,
                    fontSize = 11.5.sp,
                    lineHeight = 18.sp,
                    color = p.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.chipBorder))
            Spacer(Modifier.height(7.dp))
            InkMarkdownText(text = text, p = p, color = p.muted, baseSize = 12.5.sp, lineHeight = 20.sp)
        }
    }
}

/** 首轮还没有已落库 assistant 消息时的流式气泡（后续轮次直接追加进 AssistantTurnBubble 尾部） */
@Composable
private fun StreamingBubble(draft: StreamingDraft?, activity: String? = null) {
    val visible = ChatTools.streamingText(draft?.content.orEmpty())
    if (draft == null || (visible.isBlank() && draft.reasoning.isBlank())) {
        ThinkingBubble(activity)
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        AssistantSeal(size = 26)
        Spacer(Modifier.width(8.dp))
        val shape = RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp)
        GlassSurface(modifier = Modifier.weight(1f), shape = shape) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                LiveAssistantTail(draft = draft, activity = activity)
            }
        }
    }
}

@Composable
private fun ThinkingBubble(activity: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        AssistantSeal(size = 26)
        Spacer(Modifier.width(8.dp))
        val shape = RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp)
        GlassSurface(modifier = Modifier.weight(1f), shape = shape) {
            ActivityDotsRow(
                activity = activity,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
            )
        }
    }
}

/* ------------------------------ 输入舱 ------------------------------ */

@Composable
private fun ChatComposer(
    input: TextFieldValue,
    focusRequester: FocusRequester,
    onInputChange: (TextFieldValue) -> Unit,
    placeholder: String,
    showAttach: Boolean,
    attachBusy: Boolean,
    attachLabel: String = "解析中…",
    onAttach: () -> Unit,
    canSend: Boolean,
    sending: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit = {},
    // 2026-12-27 0.2.5：输入舱模型选择（auto / 按提供商分组的模型）
    modelLabel: String = "auto",
    modelGroups: List<com.tomato.clock.ai.AiModelGroup> = emptyList(),
    showModelPicker: Boolean = false,
    onSelectModel: (String?, String?) -> Unit = { _, _ -> },
    backdropLayer: GraphicsLayer? = null,
    backdropSource: Offset = Offset.Zero
) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(28.dp)
    // 输入框里的 @ 引用、/技能 用低饱和朱砂底纹块标出；只变外观、不改文本长度 → 光标/选区映射为 Identity
    val tokenHighlight = remember(input.text, p) {
        val highlightBg = p.accent.copy(alpha = if (p.isDark) 0.24f else 0.16f)
        object : VisualTransformation {
            override fun filter(text: AnnotatedString): TransformedText {
                val spans = findChatTokenSpans(text.text)
                if (spans.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
                val styled = buildAnnotatedString {
                    append(text)
                    spans.forEach { span ->
                        addStyle(
                            SpanStyle(background = highlightBg, color = p.text, fontWeight = FontWeight.SemiBold),
                            span.start, span.endExclusive
                        )
                    }
                }
                return TransformedText(styled, OffsetMapping.Identity)
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp)
    ) {
        // 液态折射：对话内容的 18dp 高斯模糊副本只从输入舱轮廓内透出，压在折射玻璃下面
        if (backdropLayer != null) {
            RefractedBackdrop(
                layer = backdropLayer,
                sourceOrigin = backdropSource,
                shape = shape,
                modifier = Modifier.matchParentSize()
            )
        }
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            strong = true,
            elevated = true,
            refractive = true
        ) {
            Column(Modifier.padding(start = 18.dp, end = 10.dp, top = 13.dp, bottom = 10.dp)) {
                BasicTextField(
                    value = input,
                    onValueChange = onInputChange,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 31.dp, max = 110.dp).focusRequester(focusRequester),
                    textStyle = TextStyle(color = p.text, fontSize = 16.sp, lineHeight = 24.sp),
                    cursorBrush = SolidColor(p.accent),
                    visualTransformation = tokenHighlight,
                    maxLines = 4,
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (input.text.isEmpty()) {
                                // 折射玻璃更透，placeholder 比普通玻璃的 muted 提亮，最亮气泡背景上仍可读
                                Text(placeholder, fontSize = 16.sp, color = p.text.copy(alpha = 0.88f))
                            }
                            inner()
                        }
                    }
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (showAttach) {
                        GlassPillButton(
                            text = if (attachBusy) attachLabel else "添加资料",
                            onClick = onAttach,
                            enabled = !attachBusy,
                            leadingGlyph = "＋"
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    // 2026-12-27 0.2.5：模型选择（auto / 按提供商分组），点击展开搜索列表
                    if (showModelPicker) {
                        var modelPickerOpen by remember { mutableStateOf(false) }
                        val shortLabel = if (modelLabel == "auto") "auto"
                        else if (modelLabel.length <= 28) modelLabel else modelLabel.take(28) + "…"
                        GlassPillButton(
                            text = "$shortLabel ▾",
                            onClick = { modelPickerOpen = true }
                        )
                        if (modelPickerOpen) {
                            ModelPickerDialog(
                                groups = modelGroups,
                                currentModel = modelLabel,
                                onSelect = { providerId, model ->
                                    onSelectModel(providerId, model)
                                    modelPickerOpen = false
                                },
                                onDismiss = { modelPickerOpen = false }
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    // 不再用按钮：在输入框里直接键入 @ 或 / 触发引用 / 技能选择器
                    Text("@ 引用 · / 技能", fontSize = 11.sp, color = p.muted, letterSpacing = 0.4.sp)
                    Spacer(Modifier.weight(1f))
                    GlassSendButton(enabled = canSend, sending = sending, onClick = if (sending) onStop else onSend)
                }
            }
        }
    }
}

/**
 * 2026-12-27 0.2.5 模型选择弹窗：顶部搜索，列表按模型提供商分组，
 * 当前选中项右侧打勾，点击即选（auto 表示跟随设置自动切换）。
 */
@Composable
internal fun ModelPickerDialog(
    groups: List<com.tomato.clock.ai.AiModelGroup>,
    currentModel: String,
    onSelect: (String?, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val p = rememberGlassPalette()
    var query by remember { mutableStateOf("") }
    val filtered = remember(groups, query) {
        val q = query.trim()
        if (q.isEmpty()) groups
        else groups.mapNotNull { group ->
            val nameHit = group.providerName.contains(q, ignoreCase = true)
            val models = group.models.filter { it.contains(q, ignoreCase = true) }
            when {
                models.isNotEmpty() -> group.copy(models = models)
                nameHit -> group
                else -> null
            }
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        GlassSurface(
            modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.7f),
            shape = RoundedCornerShape(26.dp),
            strong = true,
            elevated = true
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("选择模型", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(10.dp))
                androidx.compose.material3.OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    placeholder = { Text("搜索模型…", fontSize = 13.sp) },
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.weight(1f)) {
                    item {
                        ModelRow(
                            title = "auto · 自动选择",
                            subtitle = "跟随设置，失败自动切换模型/提供商",
                            checked = currentModel == "auto",
                            onClick = { onSelect(null, null) }
                        )
                    }
                    filtered.forEach { group ->
                        item {
                            Text(
                                group.providerName,
                                fontSize = 11.sp,
                                color = p.muted,
                                letterSpacing = 0.6.sp,
                                modifier = Modifier.padding(start = 10.dp, top = 12.dp, bottom = 4.dp)
                            )
                        }
                        items(group.models) { model ->
                            ModelRow(
                                title = model,
                                subtitle = null,
                                checked = model == currentModel,
                                onClick = { onSelect(group.providerId, model) }
                            )
                        }
                    }
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                "没有匹配的模型",
                                fontSize = 12.5.sp, color = p.muted,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onClick: () -> Unit
) {
    val p = rememberGlassPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 13.sp,
                color = if (checked) p.text else p.text.copy(alpha = 0.86f),
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal
            )
            subtitle?.let { Text(it, fontSize = 10.5.sp, color = p.muted) }
        }
        if (checked) GlassTag("✓")
    }
}

/**
 * 输入舱的折射底层：把已录制的对话内容 GraphicsLayer 平移对齐后，用 18dp 高斯模糊 +
 * 1.04 倍中心微放大（模拟玻璃边缘的轻微位移折射）绘制在输入舱轮廓内。
 * 最后叠加 GlassSurface(refractive=true) 的深烟色半透明层压住，保证文字对比。
 */
@Composable
internal fun RefractedBackdrop(
    layer: GraphicsLayer,
    sourceOrigin: Offset,
    shape: Shape,
    modifier: Modifier = Modifier
) {
    var targetOrigin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = modifier
            .onGloballyPositioned { targetOrigin = it.positionInRoot() }
            .clip(shape)
    ) {
        Canvas(
            modifier = Modifier
                .matchParentSize()
                .blur(CHAT_BACKDROP_BLUR, BlurredEdgeTreatment.Unbounded)
        ) {
            val dx = sourceOrigin.x - targetOrigin.x
            val dy = sourceOrigin.y - targetOrigin.y
            scale(scaleX = 1.04f, scaleY = 1.04f, pivot = Offset(size.width / 2f, size.height / 2f)) {
                translate(left = dx, top = dy) { drawLayer(layer) }
            }
        }
    }
}

/** 对话输入舱背景模糊半径：18dp（≈3x 屏 54px），足以打散字形、保留气泡色块与文本走向作为折射光影。 */
private val CHAT_BACKDROP_BLUR = 18.dp

@Composable
private fun GlassSendButton(enabled: Boolean, sending: Boolean, onClick: () -> Unit) {
    val p = rememberGlassPalette()
    val shape = CircleShape
    val active = enabled || sending
    Box(
        modifier = Modifier
            .size(44.dp)
            .alpha(if (active) 1f else 0.72f)
            .clip(shape)
            .background(
                if (active) Brush.verticalGradient(listOf(p.accentTop, p.accentBottom)) else Brush.verticalGradient(listOf(p.chipFill, p.chipFill)),
                shape
            )
            .border(1.dp, if (active) Color.White.copy(alpha = 0.22f) else p.chipBorder, shape)
            .clickable(enabled = active, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (sending) {
            Icon(
                Icons.Filled.Stop,
                contentDescription = "停止生成",
                tint = p.onAccent,
                modifier = Modifier.size(18.dp)
            )
        } else {
            Icon(
                Icons.Filled.ArrowUpward,
                contentDescription = "发送",
                tint = if (enabled) p.onAccent else p.muted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/* ------------------------------ 回退 / 重新生成确认 ------------------------------ */

@Composable
private fun RollbackConfirmDialog(
    target: ChatMessageEntity,
    trailingCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val p = rememberGlassPalette()
    val isUser = target.role == ChatRoles.USER
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().background(p.scrim).imePadding().clickable(onClick = onDismiss).padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center
        ) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).clickable(onClick = {}),
                shape = RoundedCornerShape(28.dp),
                strong = true,
                elevated = true
            ) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("对话回退", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.accent, letterSpacing = 1.sp)
                    Text(
                        text = if (isUser) "回退并重新编辑？" else "重新生成这条回复？",
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        color = p.text
                    )
                    val tailPhrase = if (trailingCount > 0) "及其后的 $trailingCount 条消息" else ""
                    Text(
                        text = if (isUser) {
                            "这条提问${tailPhrase}会被删除；原文会放回输入框，供你修改后再发送。"
                        } else {
                            "这条回复${tailPhrase}会被删除，并重新生成这条提问的回复。"
                        },
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = p.muted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassPillButton(text = "取消", onClick = onDismiss)
                        Spacer(Modifier.width(8.dp))
                        GlassPrimaryButton(
                            text = if (isUser) "回退并编辑" else "重新生成",
                            onClick = onConfirm
                        )
                    }
                }
            }
        }
    }
}

/* ------------------------------ 待办/学科空间抽屉 ------------------------------ */

/** 右滑抽屉：展示当前待办（todospace）或当前学科（subjectspace）上传与生成的文件。 */
@Composable
private fun SpaceDrawer(
    visible: Boolean,
    title: String,
    docs: List<WorkspaceDocEntity>,
    importProgress: WorkspaceParseProgress? = null,
    importFileName: String = "",
    /** 0.4.67：待办空间提供「引用其他待办文件」入口（仅 TODO scope 传入） */
    onImportReference: (() -> Unit)? = null,
    onClose: () -> Unit,
    onOpenDoc: (WorkspaceDocEntity) -> Unit
) {
    val p = rememberGlassPalette()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInHorizontally { -it },
        exit = fadeOut() + slideOutHorizontally { -it }
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(p.scrim)
                    .clickable(role = Role.Button, onClick = onClose)
            )
            GlassSurface(
                modifier = Modifier.fillMaxHeight().width(318.dp),
                shape = RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp),
                strong = true,
                elevated = true
            ) {
                Column(Modifier.fillMaxSize().padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.text)
                            Text("共 ${docs.size} 份 · 上传资料与生成文件", fontSize = 11.sp, color = p.muted)
                        }
                        if (onImportReference != null) {
                            GlassPillButton(text = "引用", onClick = onImportReference)
                            Spacer(Modifier.width(6.dp))
                        }
                        GlassPillButton(text = "收起", onClick = onClose)
                    }
                    Spacer(Modifier.height(10.dp))
                    if (importProgress != null) {
                        SpaceImportProgressCard(importProgress, importFileName)
                        Spacer(Modifier.height(8.dp))
                    }
                    if (docs.isEmpty()) {
                        Text(
                            "这里还没有文件。在对话输入舱点附件上传资料，或等这条待办完成后自动生成总结 MD。",
                            fontSize = 12.5.sp, lineHeight = 20.sp, color = p.muted
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(docs, key = { it.id }) { doc ->
                                GlassSurface(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                        .clickable { onOpenDoc(doc) },
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            GlassTag(
                                                text = when (doc.kind) {
                                                    "summary" -> "完成总结"
                                                    "photo" -> "照片笔记"
                                                    "sleep" -> "睡眠分析"
                                                    "reference" -> "引用"
                                                    else -> "资料"
                                                },
                                                kind = if (doc.kind == "summary") InkToneKind.Success else InkToneKind.Info
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                doc.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                                color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        if (doc.kind == "reference" && doc.sourceName.isNotBlank()) {
                                            Text(
                                                doc.sourceName, fontSize = 10.5.sp, lineHeight = 16.sp,
                                                color = p.accent, maxLines = 1, overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.height(2.dp))
                                        }
                                        Text(
                                            doc.content.replace("\n", " ").take(90),
                                            fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 0.4.4 todospace 里的上传/转换/识别进度卡：无论抽屉有没有文件都显示，避免看起来卡死。 */
@Composable
private fun SpaceImportProgressCard(progress: WorkspaceParseProgress, fileName: String) {
    val p = rememberGlassPalette()
    val stageLabel = when (progress.stage) {
        ParseStage.READING -> "上传中"
        ParseStage.CONVERTING -> "解析中"
        ParseStage.ANALYZING -> "识别中"
        ParseStage.SAVING -> "写入中"
        ParseStage.DONE -> "已加入 todospace"
        ParseStage.FAILED -> "解析失败"
    }
    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), strong = true) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stageLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                Spacer(Modifier.weight(1f))
                progress.percent?.let { Text("$it%", fontSize = 11.sp, color = p.muted) }
            }
            Text(
                fileName.ifBlank { "正在上传的资料" },
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            val fraction = progress.fraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                    color = if (progress.stage == ParseStage.FAILED) p.muted else p.accent,
                    trackColor = p.chipFill
                )
            } else if (progress.stage != ParseStage.DONE && progress.stage != ParseStage.FAILED) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                    color = p.accent,
                    trackColor = p.chipFill
                )
            }
            Text(progress.message, fontSize = 11.sp, lineHeight = 17.sp, color = p.muted)
        }
    }
}

/** 0.4.15：待办空间 / 学科空间与「我的文件」共用同一个可编辑 Markdown 对话框（保留原长文按需加载）。 */
@Composable
private fun SpaceDocDialog(doc: WorkspaceDocEntity, onDismiss: () -> Unit) {
    WorkspaceDocDialog(doc = doc, onDismiss = onDismiss, onSaved = {})
}

/**
 * 0.4.67 引用其他待办的文件：两级选择（先选来源待办 → 再选该待办 todospace 里的文件）。
 * 只列 kind != "summary" 的资料/笔记；确认后由调用方拷贝为 kind=reference 的新文档。
 */
@Composable
private fun ReferencePickerDialog(
    todos: List<TodoEntity>,
    docs: List<WorkspaceDocEntity>,
    currentTodoId: Long,
    busy: Boolean,
    onDismiss: () -> Unit,
    onPick: (WorkspaceDocEntity) -> Unit
) {
    var pickedTodoId by remember { mutableStateOf<Long?>(null) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (pickedTodoId == null) "引用其他待办的文件" else "选择要引用的文件") },
        text = {
            if (busy) {
                Text("正在复制到当前待办空间…")
            } else if (pickedTodoId == null) {
                val candidates = todos.filter { t ->
                    t.id != currentTodoId && docs.any { it.todoId == t.id && it.kind != "summary" }
                }
                if (candidates.isEmpty()) {
                    Text("其他待办还没有可引用的文件。先在对应待办的对话里上传资料，再来引用。")
                } else {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        candidates.forEach { t ->
                            val n = docs.count { it.todoId == t.id && it.kind != "summary" }
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .clickable { pickedTodoId = t.id }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${t.title}",
                                    fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(" $n 份文件", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            } else {
                val files = docs.filter { it.todoId == pickedTodoId && it.kind != "summary" }
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        "← 返回待办列表", fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp))
                            .clickable { pickedTodoId = null }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    files.forEach { d ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable { onPick(d) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassTag(
                                text = if (d.kind == "photo") "照片" else "资料",
                                kind = InkToneKind.Info
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                d.title, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
/** 输入舱「上传资料」按钮的进度文案：只显示阶段，不把整段报错挤进按钮。 */
private fun attachLabel(p: WorkspaceParseProgress?): String = when (p?.stage) {
    ParseStage.READING -> "上传 " + (p.percent?.let { "$it%" } ?: "中…")
    ParseStage.CONVERTING -> "转 Markdown…"
    ParseStage.ANALYZING -> "识别 " + (p.percent?.let { "$it%" } ?: "中…")
    ParseStage.SAVING -> "写入中…"
    ParseStage.DONE -> "已加入"
    ParseStage.FAILED -> "重试上传"
    null -> "上传中…"
}
