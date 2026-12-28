package com.tomato.clock.ui.screens.backup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tomato.clock.ai.AiProvider
import com.tomato.clock.ai.AiProviderApi
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ModelCapabilities
import com.tomato.clock.ai.ModelCapabilityCatalog
import com.tomato.clock.ai.InputModality
import com.tomato.clock.ai.ImageProbeStatus
import com.tomato.clock.ai.ModelImageProbe
import com.tomato.clock.ai.ProviderPool
import com.tomato.clock.ai.describe
import com.tomato.clock.ui.components.GlassButton
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassOutlineButton
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 第三方提供商预设：点一下自动填 ID / 名称 / API 地址 */
data class ProviderPreset(val id: String, val name: String, val baseUrl: String)

val PROVIDER_PRESETS = listOf(
    ProviderPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1"),
    ProviderPreset("openai", "OpenAI", "https://api.openai.com/v1"),
    ProviderPreset("moonshot", "Moonshot 月之暗面", "https://api.moonshot.cn/v1"),
    ProviderPreset("zhipu", "智谱 BigModel", "https://open.bigmodel.cn/api/paas/v4"),
    ProviderPreset("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1"),
    ProviderPreset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1")
)

/**
 * 2026-12-27 0.2.5「添加模型提供商」：第三方 / 自定义两个入口，
 * 填 ID、显示名称、协议、API 地址、API 密钥，模型区可「获取可用模型」或手动添加。
 * [existing] 非空 = 编辑模式（Key 不回显，留空保持原 Key）。
 */
@Composable
fun AddProviderDialog(
    existing: AiProvider?,
    existingKey: String?,
    occupiedIds: Set<String>,
    onDismiss: () -> Unit,
    onSave: (AiProvider, String) -> Unit
) {
    val p = rememberGlassPalette()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val editing = existing != null
    val presetIds = remember { PROVIDER_PRESETS.map { it.id }.toSet() }
    // 自定义 tab：编辑非预设的 provider 时默认落在自定义
    var customTab by remember { mutableStateOf(existing != null && existing.id !in presetIds) }

    var providerId by remember { mutableStateOf(existing?.id.orEmpty()) }
    var displayName by remember { mutableStateOf(existing?.name.orEmpty()) }
    var protocol by remember { mutableStateOf(existing?.protocol ?: "openai") }
    var baseUrl by remember { mutableStateOf(existing?.baseUrl.orEmpty()) }
    var keyInput by remember { mutableStateOf("") }
    var enabled by remember { mutableStateOf(existing?.enabled ?: true) }
    var nativeSearch by remember { mutableStateOf(existing?.nativeSearch ?: false) }
    var models by remember { mutableStateOf(existing?.models.orEmpty()) }
    var manualModel by remember { mutableStateOf("") }
    // 0.4.8：每个模型输入/输出模态。已有配置会先用随包 models.dev 目录检测；获取模型时优先 provider 自报
    var modelCaps by remember { mutableStateOf(existing?.modelCapabilities.orEmpty()) }
    var probing by remember { mutableStateOf(false) }

    var fetching by remember { mutableStateOf(false) }
    var fetched by remember { mutableStateOf<List<String>>(emptyList()) }
    var pickerOpen by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val idValid = ProviderPool.isValidId(providerId.trim())
    val idDuplicated = providerId.trim() != existing?.id && occupiedIds.contains(providerId.trim())
    val keyReady = keyInput.isNotBlank() || !existingKey.isNullOrBlank()
    val canSave = idValid && !idDuplicated && baseUrl.isNotBlank() && keyReady && !fetching

    /** 0.4.8：图片探针——每个模型最多等 30s；超时直接按“不支持图片”处理并跳过，可随时重测。 */
    suspend fun probeImages(targets: List<String>) {
        val toProbe = targets.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (toProbe.isEmpty() || probing) return
        val key = keyInput.ifBlank { existingKey.orEmpty() }.trim()
        if (key.isBlank()) { notice = "请先填写 API 密钥"; return }
        if (baseUrl.isBlank()) { notice = "请先填写 API 地址"; return }
        probing = true
        try {
            var supported = 0
            var failed = 0
            for ((idx, m) in toProbe.withIndex()) {
                notice = "图片探针 ${idx + 1}/${toProbe.size}：$m（最多等 30 秒）…"
                val result = ModelImageProbe.probeImage(baseUrl, key, m, ModelImageProbe.DEFAULT_TIMEOUT_MS)
                val old = modelCaps[m] ?: ModelCapabilities.UNKNOWN
                val now = System.currentTimeMillis()
                val next = when (result.status) {
                    ImageProbeStatus.SUPPORTED -> { supported++; old.copy(inputs = old.inputs + InputModality.IMAGE, source = "probe", checkedAt = now) }
                    ImageProbeStatus.UNSUPPORTED -> old.copy(inputs = old.inputs - InputModality.IMAGE, source = "probe", checkedAt = now)
                    ImageProbeStatus.TIMEOUT -> old.copy(inputs = old.inputs - InputModality.IMAGE, source = "probe:timeout", checkedAt = now)
                    ImageProbeStatus.ERROR -> { failed++; old }
                }
                modelCaps = modelCaps + (m to next)
            }
            notice = "图片探针完成：$supported/${toProbe.size} 个支持图片输入" +
                if (failed > 0) "；$failed 个暂时失败（保留原判断，可重测）" else "" +
                "。超时按不支持跳过；可点「重测图片输入」再测。"
        } finally { probing = false }
    }
    LaunchedEffect(models.joinToString("\n"), providerId, baseUrl) {
        val missing = models.filter { it !in modelCaps }
        if (missing.isNotEmpty()) {
            val found = withContext(Dispatchers.IO) {
                runCatching { ModelCapabilityCatalog.forApp(context).lookup(providerId, baseUrl, missing) }.getOrElse { emptyMap() }
            }
            if (found.isNotEmpty()) modelCaps = modelCaps + found
        }
    }

    fun fetchModels() {
        if (fetching) return
        val key = keyInput.ifBlank { existingKey.orEmpty() }
        if (baseUrl.isBlank()) {
            notice = "请先填写 API 地址"
            return
        }
        if (key.isBlank()) {
            notice = "请先填写 API 密钥"
            return
        }
        fetching = true
        notice = null
        scope.launch {
            when (val r = AiProviderApi.fetchModelCatalog(baseUrl, key)) {
                is AiResult.Success -> {
                    fetched = r.data.ids
                    pickerOpen = true
                    val apiCaps = r.data.capabilities
                    val missing = r.data.ids.filter { it !in apiCaps }
                    val dataset = withContext(Dispatchers.IO) {
                        runCatching { ModelCapabilityCatalog.forApp(context).lookup(providerId, baseUrl, missing) }.getOrElse { emptyMap() }
                    }
                    modelCaps = modelCaps + dataset + apiCaps
                    notice = "检测到 ${r.data.ids.size} 个模型；" +
                        if (modelCaps.keys.any { it in r.data.ids }) "已读取模态能力，勾选需要的加入列表" else "勾选需要的加入列表"
                    if (models.isNotEmpty()) probeImages(models)
                }
                is AiResult.Failure -> notice = "获取失败：${r.describe()}"
            }
            fetching = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f)
                .imePadding(),
            shape = RoundedCornerShape(28.dp),
            strong = true,
            elevated = true
        ) {
            Column(Modifier.padding(18.dp)) {
                Text(
                    if (editing) "编辑模型提供商" else "添加模型提供商",
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.text
                )
                Text(
                    "每个提供商有自己的 API 地址与密钥，对话里可切换模型，失败时自动换下一个",
                    fontSize = 11.5.sp, color = p.muted, modifier = Modifier.padding(top = 3.dp)
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassPillButton(
                        text = "第三方模型提供商",
                        onClick = { customTab = false },
                        active = !customTab,
                        modifier = Modifier.weight(1f)
                    )
                    GlassPillButton(
                        text = "自定义模型 API",
                        onClick = { customTab = true },
                        active = customTab,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!customTab) {
                        Text("快速选择", fontSize = 12.sp, color = p.muted)
                        // 预设两列排布
                        PROVIDER_PRESETS.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { preset ->
                                    GlassPillButton(
                                        text = preset.name,
                                        active = baseUrl == preset.baseUrl,
                                        onClick = {
                                            if (providerId.isBlank()) providerId = preset.id
                                            if (displayName.isBlank()) displayName = preset.name
                                            if (baseUrl.isBlank()) baseUrl = preset.baseUrl
                                            protocol = "openai"
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        Text(
                            "兼容 OpenAI Chat Completions 的任意网关：填写完整的 /v1 地址即可",
                            fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
                        )
                    }

                    OutlinedTextField(
                        value = providerId,
                        onValueChange = { providerId = it.trim().lowercase() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("Provider ID") },
                        singleLine = true,
                        isError = providerId.isNotBlank() && (!idValid || idDuplicated),
                        supportingText = {
                            Text(
                                when {
                                    idDuplicated -> "该 ID 已被使用"
                                    providerId.isNotBlank() && !idValid -> "小写字母开头，只能含小写字母/数字/_/-（2-32 位）"
                                    else -> "唯一标识，用于区分不同提供商"
                                },
                                fontSize = 10.5.sp
                            )
                        }
                    )
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("显示名称") },
                        singleLine = true
                    )
                    Text("API 协议", fontSize = 12.sp, color = p.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassPillButton(
                            text = "OpenAI Chat Completions",
                            active = protocol == "openai",
                            onClick = { protocol = "openai" },
                            modifier = Modifier.weight(1f)
                        )
                        GlassPillButton(
                            text = "其他（暂不支持）",
                            active = protocol != "openai",
                            enabled = false,
                            onClick = {},
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it.trim() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("API 地址") },
                        placeholder = { Text("https://gateway.example/v1", fontSize = 13.sp) },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it.trim() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        label = { Text(if (existingKey != null) "API 密钥（留空保持原密钥）" else "API 密钥") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )

                    GlassHairline()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("模型", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text,
                            modifier = Modifier.weight(1f))
                        GlassOutlineButton(
                            text = if (fetching) "检测中…" else "获取模型 · 检测模态",
                            onClick = { fetchModels() },
                            enabled = !fetching
                        )
                    }
                    if (models.isEmpty()) {
                        Text("还没有模型，可「获取可用模型」自动检测，或手动添加", fontSize = 11.5.sp, color = p.muted)
                    } else {
                        models.forEachIndexed { index, model ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(model, fontSize = 12.5.sp, color = p.text)
                                    val cap = modelCaps[model]
                                    Text(
                                        if (cap == null) "模态未检测 · 默认按纯文本" else "模态：${cap.summary()} · ${capSourceLabel(cap.source)}",
                                        fontSize = 10.5.sp, color = p.muted
                                    )
                                }
                                Text(
                                    "移除", fontSize = 12.sp, color = p.accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { models = models.filterIndexed { i, _ -> i != index } }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    if (models.isNotEmpty()) {
                        GlassOutlineButton(
                            text = if (probing) "图片探针中…（30s/模型）" else "重测图片输入（探针）",
                            onClick = { if (!probing) scope.launch { probeImages(models) } },
                            enabled = !probing && !fetching && keyReady,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "探针会向模型发一张 64×64 的「OK」小图：30 秒内无返回即按不支持图片处理并跳过；可随时在此重测。",
                            fontSize = 10.5.sp, lineHeight = 16.sp, color = p.muted
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = manualModel,
                            onValueChange = { manualModel = it },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            label = { Text("+ 添加模型") },
                            singleLine = true
                        )
                        GlassPillButton(
                            text = "添加",
                            enabled = manualModel.isNotBlank(),
                            onClick = {
                                models = ProviderPool.sanitizeModels(models + manualModel)
                                manualModel = ""
                            }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("启用该提供商", fontSize = 14.sp, color = p.text)
                            Text("关闭后不会参与对话与自动切换", fontSize = 11.sp, color = p.muted)
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { enabled = it },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent
                            )
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("官方原生联网搜索", fontSize = 14.sp, color = p.text)
                            Text("请求体带 tools:[{type:\"web_search\"}]；网关不支持时会自动退回纯文本协议", fontSize = 11.sp, lineHeight = 16.sp, color = p.muted)
                        }
                        Switch(
                            checked = nativeSearch,
                            onCheckedChange = { nativeSearch = it },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = p.accentTop, checkedThumbColor = p.onAccent
                            )
                        )
                    }
                    notice?.let { text ->
                        Text(text, fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
                    }
                }
                Spacer(Modifier.height(10.dp))
                // 操作按钮固定在底部：配合 imePadding，键盘弹出时仍位于键盘上方可点
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassOutlineButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                    GlassButton(
                        text = if (editing) "保存提供商" else "创建提供商",
                        enabled = canSave,
                        onClick = {
                            val provider = AiProvider(
                                id = providerId.trim(),
                                name = displayName.trim().ifBlank { providerId.trim() },
                                protocol = protocol,
                                baseUrl = baseUrl.trim(),
                                models = ProviderPool.sanitizeModels(models),
                                enabled = enabled,
                                nativeSearch = nativeSearch,
                                modelCapabilities = modelCaps.filterKeys { it in ProviderPool.sanitizeModels(models) }
                            )
                            onSave(provider, keyInput.trim())
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (pickerOpen) {
        ModelFetchDialog(
            models = fetched,
            selected = models,
            onToggle = { model ->
                val adding = model !in models
                models = if (!adding) models - model else ProviderPool.sanitizeModels(models + model)
                if (adding) scope.launch { probeImages(listOf(model)) }
            },
            onDismiss = { pickerOpen = false }
        )
    }
}

/** 「获取可用模型」结果：点一行即加入/移出模型列表 */
@Composable
private fun ModelFetchDialog(
    models: List<String>,
    selected: List<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = rememberGlassPalette()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        GlassSurface(
            modifier = Modifier.fillMaxWidth(0.9f).fillMaxHeight(0.7f),
            shape = RoundedCornerShape(26.dp),
            strong = true,
            elevated = true
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("可用模型（${models.size}）", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Text("点一下加入或移出，已选 ${selected.size} 个", fontSize = 11.5.sp, color = p.muted)
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(models) { model ->
                        val checked = model in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (checked) p.chipFill else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable { onToggle(model) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                model,
                                fontSize = 12.5.sp,
                                color = if (checked) p.text else p.muted,
                                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            if (checked) GlassTag("✓", InkToneKind.Accent)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                GlassButton(text = "完成", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private fun capSourceLabel(source: String): String = when (source) {
    ModelCapabilities.SOURCE_MODELS_DEV -> "models.dev 目录"
    ModelCapabilities.SOURCE_API -> "接口元数据"
    ModelCapabilities.SOURCE_MANUAL -> "手动"
    "probe" -> "图片探针"
    "probe:timeout" -> "图片探针超时"
    else -> "未检测"
}
