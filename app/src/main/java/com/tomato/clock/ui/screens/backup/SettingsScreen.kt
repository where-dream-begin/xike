package com.tomato.clock.ui.screens.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.backup.BackupViewModel
import com.tomato.clock.service.health.HealthConnectGateway
import com.tomato.clock.service.health.WakeCheckScheduler
import com.tomato.clock.ui.components.GlassButton
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassOutlineButton
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSectionHead
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.StrictModeCard
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.EyeCareCard
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.launch

/** 设置页（液态玻璃统一版）：数据备份 + AI 配置 + Health Connect 健康同步 + 保活自检 */
@Composable
fun SettingsScreen(
    onClose: () -> Unit,
    onOpenHealth: (() -> Unit)? = null,
    /** 0.4.27：使用指引 / 权限中心入口（全部系统授权集中一页） */
    onOpenGuide: (() -> Unit)? = null,
    onOpenPermissions: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val container = context.appContainer
    val vm: BackupViewModel = viewModel { BackupViewModel(context.applicationContext) }
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val apiKey by container.settingsRepository.aiApiKey.collectAsState(initial = null)
    // 旧版单提供商是否仍可用（仅用于状态提示，0.2.5 起以提供商列表为准）
    val aiKeyReady = apiKey != null && settings.aiBaseUrl.isNotBlank()
    val searchKey by container.settingsRepository.webSearchApiKey.collectAsState(initial = null)
    val ocrKey by container.settingsRepository.ocrApiKey.collectAsState(initial = null)
    val message by vm.message.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val p = rememberGlassPalette()
    val appVersion = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    val healthGateway = remember { HealthConnectGateway(context) }
    val healthAvailability = remember { healthGateway.availability() }
    val healthContract = remember { healthGateway.permissionContract() }
    var healthGranted by remember { mutableStateOf(false) }
    var healthNotice by remember { mutableStateOf<String?>(null) }
    // 2026-12-27：清空所有数据（保留 AI 配置 / API Key）
    var showResetDialog by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var resetNotice by remember { mutableStateOf<String?>(null) }
    // 2026-12-27 v9：手动导出
    var exporting by remember { mutableStateOf(false) }
    var exportNotice by remember { mutableStateOf<String?>(null) }

    var aiEnabled by remember { mutableStateOf(settings.aiEnabled) }
    // 2026-12-27 v10.4：auto 开关
    var aiAutoModel by remember { mutableStateOf(settings.aiAutoModel) }
    // 2026-12-27 0.2.5：模型提供商（各自 API 地址 + Key + 模型），编辑/新增共用同一个弹窗
    var editingProvider by remember { mutableStateOf<com.tomato.clock.ai.AiProvider?>(null) }
    var providerDialogOpen by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf<String?>(null) }
    var providerKeys by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // 2026-12-27：目标分解联网检索（Tavily / 博查）
    var searchProvider by remember { mutableStateOf(settings.webSearchProvider) }
    var searchKeyInput by remember { mutableStateOf("") }
    LaunchedEffect(settings.webSearchProvider) {
        searchProvider = settings.webSearchProvider
    }
    // 2026-12-27：AI 讲题 OCR 模型（用户自配，仅用于读题图片）
    var ocrBaseUrl by remember { mutableStateOf(settings.ocrBaseUrl) }
    var ocrModel by remember { mutableStateOf(settings.ocrModel) }
    var ocrKeyInput by remember { mutableStateOf("") }
    var ocrNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(settings.ocrBaseUrl) { ocrBaseUrl = settings.ocrBaseUrl }
    LaunchedEffect(settings.ocrModel) { ocrModel = settings.ocrModel }
    // DataStore 异步加载后同步真实初值
    LaunchedEffect(settings.aiEnabled, settings.aiAutoModel) {
        aiEnabled = settings.aiEnabled
        aiAutoModel = settings.aiAutoModel
    }
    // 提供商 Key 是否已存（只取「有没有」，不回显明文）
    LaunchedEffect(settings.aiProviders) {
        providerKeys = container.settingsRepository.providerApiKeys()
    }
    LaunchedEffect(settings.healthConnectEnabled) {
        healthGranted = if (settings.healthConnectEnabled) healthGateway.hasSleepPermission() else false
    }
    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            vm.dismissMessage()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(healthContract) { granted ->
        val ok = granted.containsAll(healthGateway.requiredPermissions)
        healthGranted = ok
        scope.launch {
            container.settingsRepository.setHealthConnectEnabled(ok)
            // 0.4.23：健康开关变化统一走排程中枢
            com.tomato.clock.service.schedule.SystemScheduleHub.resyncAll(context, "health_connect_toggle")
            healthNotice = if (ok) "已授权健康读取，睡眠/步数/心率/卡路里会自动同步" else "未获得读取权限，健康同步保持关闭"
        }
    }

    Column(Modifier.fillMaxSize()) {
        GlassTopbar(
            title = "设置",
            subtitle = if (appVersion.isNotBlank()) "数据 · AI · 健康同步 · v$appVersion" else "数据 · AI · 健康同步",
            onBack = onClose,
            trailing = { GlassPillButton(text = "关闭", onClick = onClose) }
        )
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 0.4.27：使用指引与权限中心入口（放在最上方，新用户一眼可见）
            if (onOpenGuide != null || onOpenPermissions != null) {
                GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("新手与权限", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.text)
                        GlassHairline()
                        Text(
                            "第一次用建议先看使用指引；提醒不响、自动记账失效、悬浮窗不可用等问题，去「权限中心」一页排查全部授权。",
                            fontSize = 12.sp, lineHeight = 18.sp, color = p.muted
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (onOpenGuide != null) GlassPillButton(text = "使用指引", onClick = onOpenGuide)
                            if (onOpenPermissions != null) GlassPillButton(text = "权限中心", onClick = onOpenPermissions)
                        }
                    }
                }
            }
            BackupSection(vm)
            // 0.4.23：版本更新检查（自动检查 + 大陆镜像优先）
            UpdateSection(appVersion = appVersion)
            // 0.4.26：讲题读题模型独立指定
            LectureReadModelSection()

            // —— 0.4.2 严格模式（与首页共用同一张开关卡片） ——
            GlassSectionHead("严格模式")
            StrictModeCard()

            // —— 0.4.47 护眼灰度（本应用灰度 + 其他应用悬浮遮罩） ——
            GlassSectionHead("护眼灰度")
            EyeCareCard()

            // —— AI 配置 ——
            GlassSectionHead("AI 配置")
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val providerCount = settings.aiProviders.size
                    val readyCount = settings.aiProviders.count {
                        it.enabled && it.baseUrl.isNotBlank() && it.models.isNotEmpty() && providerKeys.containsKey(it.id)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("状态", fontSize = 13.sp, color = p.muted, modifier = Modifier.weight(1f))
                        GlassTag(
                            when {
                                readyCount > 0 -> "已配置 $readyCount/$providerCount 个提供商"
                                providerCount > 0 -> "缺少密钥或模型"
                                aiKeyReady -> "旧版单提供商"
                                else -> "未配置"
                            },
                            if (readyCount > 0) InkToneKind.Success else InkToneKind.Neutral
                        )
                    }
                    GlassHairline()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("启用 AI", fontSize = 14.sp, color = p.text, modifier = Modifier.weight(1f))
                        Switch(
                            checked = aiEnabled,
                            onCheckedChange = {
                                aiEnabled = it
                                scope.launch { container.settingsRepository.setAiEnabled(it) }
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                        )
                    }
                    // 2026-12-27 v10.4：auto 开关——失败自动换下一个模型（含跨提供商）
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("自动选择模型（auto）", fontSize = 14.sp, color = p.text)
                            Text(
                                if (aiAutoModel) "开启：当前模型额度用尽或不可用时，自动换下一个模型/提供商"
                                else "关闭：只用列表第一个模型，失败不切换",
                                fontSize = 11.sp, color = p.muted
                            )
                        }
                        Switch(
                            checked = aiAutoModel,
                            onCheckedChange = {
                                aiAutoModel = it
                                scope.launch { container.settingsRepository.setAiAutoModel(it) }
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                        )
                    }
                    Text(
                        "模型提供商：每家自带 API 地址、密钥与模型列表。按添加顺序作为自动切换顺序：" +
                            "某个模型返回额度不足、限流或网关错误时自动换下一个；Key 无效或返回格式异常则不会切换。",
                        fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                    )
                    if (settings.aiProviders.isEmpty()) {
                        Text(
                            if (aiKeyReady) "当前仍在使用旧版单提供商配置（${settings.aiBaseUrl}），添加提供商后将以新列表为准。"
                            else "还没有提供商，点击下方按钮添加。",
                            fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                        )
                    }
                    // 旧版单提供商配置（Base URL / 模型 / 密钥）一键删除
                    if (aiKeyReady) {
                        TextButton(onClick = {
                            scope.launch {
                                container.settingsRepository.clearAiConfig()
                                aiEnabled = false
                            }
                        }) { Text("删除旧版 AI 配置（地址 / 模型 / 密钥）", fontSize = 12.sp) }
                    }
                    settings.aiProviders.forEach { provider ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    provider.name,
                                    fontSize = 13.5.sp, color = p.text,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                                )
                                Text(
                                    "${provider.id} · ${provider.baseUrl}",
                                    fontSize = 10.5.sp, color = p.muted
                                )
                            }
                            GlassTag(
                                if (providerKeys.containsKey(provider.id)) "${provider.models.size} 个模型" else "缺少密钥",
                                if (providerKeys.containsKey(provider.id)) InkToneKind.Neutral else InkToneKind.Warning
                            )
                            TextButton(onClick = {
                                scope.launch {
                                    editingKey = container.settingsRepository.providerApiKey(provider.id)
                                    editingProvider = provider
                                    providerDialogOpen = true
                                }
                            }) { Text("编辑", fontSize = 12.sp) }
                            TextButton(onClick = {
                                scope.launch {
                                    container.settingsRepository.setProviders(
                                        settings.aiProviders.filterNot { it.id == provider.id }
                                    )
                                    container.settingsRepository.saveProviderKey(provider.id, "")
                                }
                            }) { Text("删除", fontSize = 12.sp) }
                        }
                    }
                    GlassOutlineButton(
                        text = "＋ 添加模型提供商",
                        onClick = {
                            editingProvider = null
                            editingKey = null
                            providerDialogOpen = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            if (providerDialogOpen) {
                val editing = editingProvider
                AddProviderDialog(
                    existing = editing,
                    existingKey = editingKey,
                    occupiedIds = settings.aiProviders.map { it.id }.toSet(),
                    onDismiss = { providerDialogOpen = false },
                    onSave = { provider, key ->
                        scope.launch {
                            val merged = com.tomato.clock.ai.ProviderPool.sanitizeAll(
                                settings.aiProviders.filterNot { it.id == provider.id } + provider
                            )
                            container.settingsRepository.setProviders(merged)
                            if (key.isNotBlank()) {
                                container.settingsRepository.saveProviderKey(provider.id, key)
                            }
                            providerKeys = container.settingsRepository.providerApiKeys()
                            providerDialogOpen = false
                        }
                    }
                )
            }

            // —— 联网搜索（目标分解用）——
            GlassSectionHead("联网搜索 · 目标知识点检索")
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val searchReady = searchProvider == "auto" || searchProvider == "jina" ||
                        (searchKey != null && searchProvider != "off")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("状态", fontSize = 13.sp, color = p.muted, modifier = Modifier.weight(1f))
                        GlassTag(
                            if (searchReady) "已配置" else "未配置",
                            if (searchReady) InkToneKind.Success else InkToneKind.Neutral
                        )
                    }
                    Text(
                        "AI 分解目标时会先联网检索权威大纲，为每个知识点估算建议学习时间，再结合你的能力分配到每天。" +
                            "默认「自动」会并行请求 9 个免 Key 源（Bing 国内/国际 / Jina / DuckDuckGo /" +
                            " 维基中英文 / Mojeek / Stack Exchange / 360），任一源成功即采用，避免单点网络波动导致检索失败；" +
                            "也可指定 Tavily / 博查（需 Key）。" +
                            "全部失败时自动使用 AI 自身知识，并在计划里标注「未联网」。",
                        fontSize = 12.sp, lineHeight = 20.sp, color = p.muted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassPillButton(
                            text = "自动（免 Key）", onClick = { searchProvider = "auto" },
                            active = searchProvider == "auto", modifier = Modifier.weight(1f)
                        )
                        GlassPillButton(
                            text = "关闭", onClick = { searchProvider = "off" },
                            active = searchProvider == "off", modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassPillButton(
                            text = "Jina", onClick = { searchProvider = "jina" },
                            active = searchProvider == "jina", modifier = Modifier.weight(1f)
                        )
                        GlassPillButton(
                            text = "Tavily", onClick = { searchProvider = "tavily" },
                            active = searchProvider == "tavily", modifier = Modifier.weight(1f)
                        )
                        GlassPillButton(
                            text = "博查", onClick = { searchProvider = "bocha" },
                            active = searchProvider == "bocha", modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = searchKeyInput,
                        onValueChange = { searchKeyInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("搜索 API Key（自动/Jina 免填；留空保持原 Key）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    GlassButton(text = "保存联网搜索配置", onClick = {
                        scope.launch {
                            container.settingsRepository.saveWebSearchConfig(
                                searchProvider,
                                searchKeyInput.ifBlank { searchKey ?: "" }
                            )
                            searchKeyInput = ""
                        }
                    }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "自动/Jina 无需 Key；Tavily 在 tavily.com、博查在 bochaai.com 获取 Key。",
                        fontSize = 11.sp, lineHeight = 17.sp, color = p.muted
                    )
                }
            }

            // —— AI 讲题 · OCR 模型（2026-12-27：用户自配，OpenAI 兼容视觉模型）——
            GlassSectionHead("AI 讲题 · OCR 模型")
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val ocrReady = settings.ocrBaseUrl.isNotBlank() &&
                        settings.ocrModel.isNotBlank() && !ocrKey.isNullOrBlank()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("状态", fontSize = 13.sp, color = p.muted, modifier = Modifier.weight(1f))
                        GlassTag(
                            if (ocrReady) "已配置" else "未配置",
                            if (ocrReady) InkToneKind.Success else InkToneKind.Neutral
                        )
                    }
                    Text(
                        "仅用于 AI 讲题时读取题目图片；不配 OCR 也可直接输入文字题。" +
                            "需兼容 OpenAI /chat/completions 的视觉模型，如 gpt-4o-mini、qwen-vl-max、glm-4v。" +
                            "Key 仅加密保存在本机，不会回显。",
                        fontSize = 12.sp, lineHeight = 20.sp, color = p.muted
                    )
                    OutlinedTextField(
                        value = ocrBaseUrl,
                        onValueChange = { ocrBaseUrl = it; ocrNotice = null },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("OCR Base URL") },
                        placeholder = { Text("如 https://api.openai.com/v1") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = ocrModel,
                        onValueChange = { ocrModel = it; ocrNotice = null },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("OCR 模型") },
                        placeholder = { Text("如 gpt-4o-mini / qwen-vl-max / glm-4v") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = ocrKeyInput,
                        onValueChange = { ocrKeyInput = it; ocrNotice = null },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("OCR API Key（留空保持原 Key）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    GlassButton(text = "保存 OCR 配置", onClick = {
                        val base = ocrBaseUrl.trim()
                        val model = ocrModel.trim()
                        when {
                            base.isEmpty() ||
                                !(base.startsWith("http://", ignoreCase = true) || base.startsWith("https://", ignoreCase = true)) ->
                                ocrNotice = "OCR Base URL 需以 http:// 或 https:// 开头，未保存"
                            model.isEmpty() -> ocrNotice = "请填写 OCR 模型名，未保存"
                            else -> scope.launch {
                                container.settingsRepository.saveOcrConfig(
                                    base,
                                    model,
                                    ocrKeyInput.trim().ifBlank { ocrKey ?: "" }
                                )
                                ocrKeyInput = ""
                                ocrNotice = "OCR 配置已保存"
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth())
                    if (ocrReady) {
                        GlassOutlineButton(text = "清除 OCR 配置", onClick = {
                            scope.launch {
                                container.settingsRepository.clearOcrConfig()
                                ocrBaseUrl = ""
                                ocrModel = ""
                                ocrKeyInput = ""
                                ocrNotice = "OCR 配置已清除"
                            }
                        }, modifier = Modifier.fillMaxWidth())
                    }
                    ocrNotice?.let { Text(it, fontSize = 12.sp, color = p.accent) }
                }
            }

            // —— 健康同步 ——
            GlassSectionHead("健康同步 · Health Connect")
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("睡眠数据", fontSize = 14.sp, color = p.text, modifier = Modifier.weight(1f))
                        GlassTag(
                            when {
                                healthAvailability != HealthConnectGateway.Availability.Available -> "设备不支持/需更新"
                                healthGranted -> "已连接"
                                else -> "未授权"
                            },
                            when {
                                healthAvailability != HealthConnectGateway.Availability.Available -> InkToneKind.Warning
                                healthGranted -> InkToneKind.Success
                                else -> InkToneKind.Neutral
                            }
                        )
                    }
                    Text(
                        "授权后自动读取 Health Connect 的睡眠时段：识别到你起床时，生成睡眠分析并发通知，同时写入作息与「我的文件」。",
                        fontSize = 12.sp, lineHeight = 20.sp, color = p.muted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlassButton(
                            text = if (healthGranted) "重新授权" else "授权连接",
                            onClick = {
                                if (healthAvailability != HealthConnectGateway.Availability.Available) {
                                    healthNotice = "当前设备未安装或需更新 Health Connect"
                                } else {
                                    permissionLauncher.launch(healthGateway.requiredPermissions)
                                }
                            },
                            enabled = healthAvailability == HealthConnectGateway.Availability.Available
                        )
                        if (settings.healthConnectEnabled) {
                            GlassOutlineButton(text = "断开", onClick = {
                                scope.launch {
                                    container.settingsRepository.setHealthConnectEnabled(false)
                                    // 0.4.23：断开时由排程中枢统一取消起床检查与后台健康同步闹钟
                                    com.tomato.clock.service.schedule.SystemScheduleHub.resyncAll(context, "health_connect_off")
                                    healthGranted = false
                                    healthNotice = "已关闭健康自动同步"
                                }
                            })
                        }
                    }
                    GlassHairline()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("起床后自动分析并通知", fontSize = 14.sp, color = p.text)
                            Text("关闭后仍会同步作息，只是不再主动推送", fontSize = 11.sp, color = p.muted)
                        }
                        Switch(
                            checked = settings.healthAutoAnalyze,
                            onCheckedChange = { scope.launch { container.settingsRepository.setHealthAutoAnalyze(it) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                        )
                    }
                    GlassHairline()
                    Text(
                        "Gadgetbridge 用户：在 Gadgetbridge 里打开「设置 → 同步到 Health Connect」，习刻即可读到手环睡眠。",
                        fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                    )
                    healthNotice?.let { Text(it, fontSize = 12.sp, color = p.accent) }
                }
            }

            // —— 计划节奏（2026-12-27 v9：重排日界线可配置）——
            GlassSectionHead("计划节奏 · 重排日界线")
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "把「一天结束时间」设为 ${settings.dayEndHour}:00：晚于这个点学习不会被零点重排打断，" +
                            "跨日重排改为你当天首次打开 App 时执行（闹钟仅作兜底）。",
                        fontSize = 12.sp, lineHeight = 20.sp, color = p.muted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 2, 4, 6).forEach { hour ->
                            GlassPillButton(
                                text = "$hour:00",
                                onClick = {
                                    scope.launch {
                                        container.settingsRepository.setDayEndHour(hour)
                                        // 0.4.23：日界线变化后统一由排程中枢重排总结/重排兜底等全部系统闹钟
                                        com.tomato.clock.service.schedule.SystemScheduleHub.resyncAll(context, "day_end_hour")
                                    }
                                },
                                active = settings.dayEndHour == hour,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // —— 自动导出（2026-12-27 v9：换机不丢学习轨迹）——
            GlassSectionHead("自动导出 · 学习数据兜底")
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("自动导出 JSON", fontSize = 14.sp, color = p.text)
                            Text(
                                "每 ${settings.autoExportIntervalDays} 天一次，保留最近 5 份",
                                fontSize = 11.sp, color = p.muted
                            )
                        }
                        Switch(
                            checked = settings.autoExportEnabled,
                            onCheckedChange = {
                                scope.launch {
                                    container.settingsRepository.setAutoExport(it, settings.autoExportIntervalDays)
                                }
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent)
                        )
                    }
                    Text(
                        "导出目标、子待办、知识点掌握度、重排日志与番茄记录，存到 " +
                            "Android/data/com.tomato.clock/files/exports（文件管理器可见）。",
                        fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                    )
                    GlassOutlineButton(
                        text = if (exporting) "导出中…" else "立即导出",
                        onClick = {
                            if (exporting) return@GlassOutlineButton
                            exporting = true
                            scope.launch {
                                val now = System.currentTimeMillis()
                                val file = runCatching { container.dataExporter.exportNow(now) }.getOrNull()
                                if (file != null) {
                                    container.settingsRepository.markAutoExported(now)
                                    exportNotice = "已导出：${file.name}"
                                } else {
                                    exportNotice = "导出失败，请检查存储权限"
                                }
                                exporting = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    exportNotice?.let { Text(it, fontSize = 12.sp, color = p.accent) }
                }
            }

            // —— AI 用量（2026-12-27 v9：避免对 AI 依赖度无感知）——
            GlassSectionHead("AI 用量")
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val todayStart = remember {
                        java.util.Calendar.getInstance().apply {
                            set(java.util.Calendar.HOUR_OF_DAY, 0)
                            set(java.util.Calendar.MINUTE, 0)
                            set(java.util.Calendar.SECOND, 0)
                            set(java.util.Calendar.MILLISECOND, 0)
                        }.timeInMillis
                    }
                    val weekAgo = remember { todayStart - 6 * 86_400_000L }
                    val usage by container.aiUsageRepository.observeSince(weekAgo)
                        .collectAsState(initial = emptyList())
                    val today = usage.filter { it.at >= todayStart }
                    val todayTokens = today.sumOf { it.promptTokens + it.completionTokens }
                    val weekTokens = usage.sumOf { it.promptTokens + it.completionTokens }
                    Text(
                        "今日 ${today.size} 次调用 · $todayTokens tokens",
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text
                    )
                    Text(
                        "近 7 天 ${usage.size} 次 · $weekTokens tokens" +
                            "（输入 ${usage.sumOf { it.promptTokens }} / 输出 ${usage.sumOf { it.completionTokens }}）",
                        fontSize = 12.sp, color = p.muted
                    )
                    Text(
                        "包含目标规划、能力测评、知识点调研、即时自测、重排解释等全部 AI 调用。",
                        fontSize = 11.sp, lineHeight = 17.sp, color = p.muted
                    )
                }
            }

            // —— 数据管理（2026-12-27：清空所有数据，保留 API Key）——
            GlassSectionHead("数据管理")
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "清空目标、待办、番茄记录、作息与健康数据、学习报告、复习卡、笔记与对话、知识库文件。",
                        fontSize = 12.sp, lineHeight = 20.sp, color = p.muted
                    )
                    Text(
                        "AI 配置与 API Key 会保留，清空后仍是已配置状态。",
                        fontSize = 12.sp, lineHeight = 20.sp, color = p.muted
                    )
                    OutlinedButton(
                        onClick = { showResetDialog = true },
                        enabled = !resetting,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (resetting) "清空中…" else "清空所有数据") }
                    resetNotice?.let { Text(it, fontSize = 12.sp, color = p.accent) }
                }
            }

            GlassButton(text = "保活自检", onClick = { onOpenHealth?.invoke() }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
        }
        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.padding(12.dp))
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("清空所有数据？", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "目标与全部子待办、番茄与睡眠记录、学习报告、复习卡、笔记与对话、知识库文件都会被删除，无法恢复。\n\nAI 配置与 API Key 会保留。",
                    fontSize = 13.sp, lineHeight = 20.sp
                )
            },
            confirmButton = {
                Button(onClick = {
                    showResetDialog = false
                    resetting = true
                    scope.launch {
                        runCatching { container.dataResetRunner.resetAllKeepAiKey() }
                        resetting = false
                        resetNotice = "已清空所有业务数据（API Key 未改动）"
                    }
                }) { Text("确认清空") }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("取消") }
            }
        )
    }
}
