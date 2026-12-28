package com.tomato.clock.ui.screens.budget

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.data.db.BudgetEntryEntity
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.strict.StrictExternalFlow
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.domain.budget.BillCsvImporter
import com.tomato.clock.domain.budget.BillImportResult
import com.tomato.clock.domain.budget.BudgetAiAdvisor
import com.tomato.clock.domain.budget.BudgetCalc
import com.tomato.clock.domain.budget.BudgetViewModel
import com.tomato.clock.service.reminder.BudgetAlertReceiver
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.InkKicker
import com.tomato.clock.ui.components.InkMarkdownText
import com.tomato.clock.ui.components.InkNotice
import com.tomato.clock.ui.components.InkSectionHead
import com.tomato.clock.ui.components.InkTag
import com.tomato.clock.ui.components.InkTone
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.InkTopbar
import com.tomato.clock.ui.theme.InkButtonShape
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 016 预算页：墨刻对齐（design/inkwell/budget.html）——粗线限额区 + 分段 meter + 账本表格 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BudgetScreen(onClose: () -> Unit, onOpenBudgetAi: (() -> Unit)? = null) {
    val context = LocalContext.current
    val container = context.appContainer
    val scope = rememberCoroutineScope()
    val budgetRepository = container.budgetContainer.budgetRepository
    val vm: BudgetViewModel = viewModel {
        BudgetViewModel(
            budgetRepository = budgetRepository,
            settingsRepository = container.settingsRepository,
            advisor = BudgetAiAdvisor(container.aiClient),
            nlParser = container.budgetNlParser,
            onAlert = {
                // §3.6：显式广播触发 BudgetAlertReceiver；onAlert 在记账提交后调用，此刻重查即为最新「已用/限额」
                scope.launch {
                    val nowMillis = System.currentTimeMillis()
                    val (monthStart, monthEnd) = BudgetCalc.monthRange(nowMillis)
                    val m = SimpleDateFormat("yyyy-MM", Locale.CHINA).format(Date(monthStart))
                    val expense = budgetRepository.sumByType(true, monthStart, monthEnd)
                    val limit = budgetRepository.getMonthlyPlan(m)?.monthlyLimitCents
                    val message = "本月已用 ¥${BudgetCalc.centsToYuanDisplay(expense)}，限额 ¥${BudgetCalc.centsToYuanDisplay(limit ?: 0L)}"
                    context.sendBroadcast(
                        Intent(context, BudgetAlertReceiver::class.java)
                            .setAction(BudgetAlertReceiver.ACTION_BUDGET_ALERT)
                            .putExtra(BudgetAlertReceiver.EXTRA_MESSAGE, message)
                    )
                }
            },
            now = { System.currentTimeMillis() }
        )
    }
    val entries by vm.entries.collectAsState()
    val plans by vm.observePlan("").collectAsState(initial = emptyList())
    val advice by vm.adviceText.collectAsState()
    val adviceLoading by vm.isAdviceLoading.collectAsState()
    val p = rememberGlassPalette()

    val nowMillis = System.currentTimeMillis()
    val (monthStart, monthEnd) = BudgetCalc.monthRange(nowMillis)
    val month = SimpleDateFormat("yyyy-MM", Locale.CHINA).format(Date(monthStart))
    val monthLabel = SimpleDateFormat("M 月", Locale.CHINA).format(Date(monthStart))
    val plan = plans.firstOrNull { it.month == month }
    val limitCents = plan?.monthlyLimitCents
    val monthEntries = entries.filter { it.spentAt in monthStart until monthEnd }
        .sortedByDescending { it.spentAt }
    val expenseCents = monthEntries.filter { it.isExpense }.sumOf { it.amountCents }

    var amountInput by remember { mutableStateOf("") }
    var isExpense by remember { mutableStateOf(true) }
    var category by remember { mutableStateOf(BudgetCalc.DEFAULT_CATEGORIES.first()) }
    var customCategory by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var showLimitDialog by remember { mutableStateOf(false) }
    var limitInput by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<BudgetEntryEntity?>(null) }
    var showAdvice by remember { mutableStateOf(false) }
    var categoryMenu by remember { mutableStateOf(false) }

    // —— 0.4.2 自然语言记账 / 账单导入 / 自动记账 ——
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val draft by vm.draft.collectAsState()
    val draftLoading by vm.isDraftLoading.collectAsState()
    val draftError by vm.draftError.collectAsState()
    var showNlDialog by remember { mutableStateOf(false) }
    var nlText by remember { mutableStateOf("") }
    var importResult by remember { mutableStateOf<BillImportResult?>(null) }
    var showAutoRecord by remember { mutableStateOf(false) }

    val billPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        StrictExternalFlow.end()
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            Toast.makeText(context, "读不到这个文件", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        importResult = BillCsvImporter.parseBytes(bytes)
    }

    fun openSystemSettings(action: String) {
        runCatching { context.startActivity(Intent(action)) }
            .onFailure { Toast.makeText(context, "打不开系统设置页，请手动前往", Toast.LENGTH_SHORT).show() }
    }

    val byCategory = monthEntries.filter { it.isExpense }
        .groupBy { it.category }
        .map { BudgetAiAdvisor.BudgetCalcCategory(it.key, it.value.sumOf { e -> e.amountCents }) }
        .sortedByDescending { it.amountCents }

    Column(Modifier.fillMaxSize()) {
        InkTopbar(
            title = "预算",
            onBack = onClose,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (onOpenBudgetAi != null) {
                        GlassPillButton(text = "预算 AI", onClick = onOpenBudgetAi, leadingGlyph = "✦")
                    }
                    InkTag(monthLabel)
                }
            }
        )
        // 0.4.2：新增「说一句记账 / 导入账单 / 自动记账」后内容变长，整页改为可滚动，避免流水列表被挤出屏幕
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // —— 限额区（粗线开栏 + 宋体大数字 + 分段 meter + 图例）——
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InkKicker("月度限额 · $month")
                if (limitCents == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("未设置限额", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(shape = InkButtonShape, onClick = { limitInput = ""; showLimitDialog = true }) {
                            Text("设置限额", fontSize = 13.sp)
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "¥ ${BudgetCalc.centsToYuanDisplay(expenseCents)}",
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Black,
                            fontSize = 38.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = " / ¥ ${BudgetCalc.centsToYuanDisplay(limitCents)}",
                            fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(shape = InkButtonShape, onClick = {
                            limitInput = BudgetCalc.centsToYuanDisplay(limitCents)
                            showLimitDialog = true
                        }) { Text("修改限额", fontSize = 12.sp) }
                    }
                    // 分段 meter：前三类目按占限额比例着色，余量为槽色
                    val topCats = byCategory.take(3)
                    val meterColors = listOf(InkTone.Accent, InkTone.MeterMid, InkTone.MeterPale)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(12.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(2.dp))
                    ) {
                        topCats.forEachIndexed { i, c ->
                            val frac = (c.amountCents.toFloat() / limitCents).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .weight(frac.coerceAtLeast(0.001f))
                                    .height(12.dp)
                                    .background(meterColors[i])
                            )
                        }
                    }
                    // 图例：前三类目占比 + 余 / 日均可用
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        topCats.forEachIndexed { i, c ->
                            val pct = c.amountCents * 100 / limitCents
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(10.dp).height(10.dp).background(meterColors[i], RoundedCornerShape(1.dp)))
                                Spacer(Modifier.width(4.dp))
                                Text("${c.category} $pct%", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    val remainingCents = (limitCents - expenseCents).coerceAtLeast(0L)
                    val daysLeft = ((monthEnd - nowMillis) / 86_400_000L + 1).coerceAtLeast(1)
                    val dailyCents = remainingCents / daysLeft
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("余 ", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "¥ ${BudgetCalc.centsToYuanDisplay(remainingCents)}",
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            " · 日均可用 ¥ ${BudgetCalc.centsToYuanDisplay(dailyCents)}",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 超限告知条（设计稿 notice-warning；阈值 80%）
            if (limitCents != null && limitCents > 0 && expenseCents * 100 >= limitCents * 80) {
                val usedPct = expenseCents * 100 / limitCents
                InkNotice(
                    title = "本月已用掉 $usedPct% 的限额",
                    text = "按当前节奏可能超支，要不要调整额度？",
                    kind = InkToneKind.Warning,
                    actionText = "调整",
                    onAction = { limitInput = BudgetCalc.centsToYuanDisplay(limitCents); showLimitDialog = true }
                )
            }

            // —— 记一笔 ——
            InkSectionHead("记一笔")
            // 一句话记账 / 账单导入 / 支付后自动记账（0.4.2）
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    shape = InkButtonShape,
                    onClick = { nlText = ""; vm.clearDraft(); showNlDialog = true },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f)
                ) { Text("说一句记账", fontSize = 12.sp, maxLines = 1) }
                OutlinedButton(
                    shape = InkButtonShape,
                    onClick = {
                        StrictExternalFlow.begin()
                        billPicker.launch(arrayOf("text/*", "application/vnd.ms-excel", "application/octet-stream", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f)
                ) { Text("导入账单", fontSize = 12.sp, maxLines = 1) }
                OutlinedButton(
                    shape = InkButtonShape,
                    onClick = { showAutoRecord = true },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f)
                ) { Text(if (settings.autoRecordEnabled) "自动记账·开" else "自动记账", fontSize = 12.sp, maxLines = 1) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text("金额（元）", fontSize = 13.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .height(56.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(2.dp))
                        .padding(horizontal = 12.dp)
                        .clickable { categoryMenu = true },
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            customCategory.ifBlank { category },
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("▾", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                    BudgetCalc.DEFAULT_CATEGORIES.forEach { c ->
                        DropdownMenuItem(
                            text = { Text(c, fontSize = 14.sp) },
                            onClick = { category = c; customCategory = ""; categoryMenu = false }
                        )
                    }
                }
            }
            Text(
                "支出记正数；收入选「收入」类型会以松绿入账。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // 支出 / 收入
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = isExpense,
                    onClick = { isExpense = true },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("支出", fontSize = 13.sp) }
                SegmentedButton(
                    selected = !isExpense,
                    onClick = { isExpense = false },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("收入", fontSize = 13.sp) }
            }
            // 类目标签
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                BudgetCalc.DEFAULT_CATEGORIES.forEach { c ->
                    FilterChip(
                        selected = category == c && customCategory.isBlank(),
                        onClick = { category = c; customCategory = "" },
                        label = { Text(c, fontSize = 12.sp) },
                        shape = RoundedCornerShape(2.dp)
                    )
                }
            }
            OutlinedTextField(
                value = customCategory,
                onValueChange = { customCategory = it.take(10) },
                label = { Text("自定义类目（可选，≤10 字）", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(100) },
                label = { Text("备注（可选）", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            // 日期块 + 记下这笔（设计稿 2 列 grid）
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(3.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "今天 · " + SimpleDateFormat("MM-dd", Locale.CHINA).format(Date(nowMillis)),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    shape = InkButtonShape,
                    onClick = {
                        vm.addEntry(
                            yuanInput = amountInput, isExpense = isExpense,
                            category = customCategory.ifBlank { category }, note = note
                        )
                        amountInput = ""; note = ""; customCategory = ""
                    },
                    enabled = BudgetCalc.parseYuanToCents(amountInput) != null,
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = p.accentTop,
                        contentColor = p.onAccent,
                        disabledContainerColor = p.chipFill,
                        disabledContentColor = p.muted
                    )
                ) { Text("记下这笔", fontSize = 15.sp) }
            }
            OutlinedButton(
                shape = InkButtonShape,
                onClick = { showAdvice = true; vm.requestAdvice(byCategory, expenseCents, limitCents) },
                modifier = Modifier.fillMaxWidth().height(44.dp)
            ) { Text("AI 月度分析", fontSize = 14.sp) }

            // —— 最近流水（账本表格）——
            InkSectionHead("最近流水")
            if (monthEntries.isEmpty()) {
                Text("本月暂无流水记录", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                // 外层已可滚动，这里用普通 Column 逐条渲染（LazyColumn 不能嵌在 verticalScroll 里）
                Row(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    Text("日期", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 1.sp, modifier = Modifier.width(56.dp))
                    Text("说明", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                    Text("金额", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 1.sp)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.chipBorder))
                monthEntries.forEach { e ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(onClick = {}, onLongClick = { pendingDelete = e })
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            SimpleDateFormat("MM-dd", Locale.CHINA).format(Date(e.spentAt)),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(56.dp)
                        )
                        Text(
                            text = e.note.ifBlank { e.category },
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                            maxLines = 1
                        )
                        Text(
                            text = (if (e.isExpense) "- ¥ " else "+ ¥ ") + BudgetCalc.centsToYuanDisplay(e.amountCents),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (e.isExpense) InkTone.Danger else InkTone.Success
                        )
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                }
                Text(
                    "长按删除一笔 · 金额一律两位小数入账",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }

    // 设置/修改限额
    if (showLimitDialog) {
        AlertDialog(
            onDismissRequest = { showLimitDialog = false },
            title = { Text("设置月度限额", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = limitInput,
                    onValueChange = { limitInput = it },
                    label = { Text("限额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
            },
            confirmButton = {
                Button(shape = InkButtonShape, onClick = {
                    vm.setMonthlyLimit(limitInput)
                    showLimitDialog = false
                }, enabled = BudgetCalc.parseYuanToCents(limitInput) != null) { Text("保存") }
            },
            dismissButton = {
                OutlinedButton(shape = InkButtonShape, onClick = { showLimitDialog = false }) { Text("取消") }
            }
        )
    }

    // 长按删除确认
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这笔记录？", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    (if (target.isExpense) "-¥" else "+¥") +
                        BudgetCalc.centsToYuanDisplay(target.amountCents) + " · " + target.category
                )
            },
            confirmButton = {
                Button(shape = InkButtonShape, onClick = {
                    vm.removeEntry(target.id)
                    pendingDelete = null
                }, colors = ButtonDefaults.buttonColors(
                    containerColor = InkTone.Danger,
                    contentColor = MaterialTheme.colorScheme.onError
                )) { Text("删除") }
            },
            dismissButton = {
                OutlinedButton(shape = InkButtonShape, onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }

    // AI 月度分析（不落库，Dialog 展示即弃）
    if (showAdvice) {
        AlertDialog(
            onDismissRequest = { showAdvice = false },
            title = { Text("AI 月度分析", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                if (adviceLoading) {
                    CircularProgressIndicator(modifier = Modifier.padding(8.dp))
                } else {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(max = 460.dp)) {
                        InkMarkdownText(text = advice.ifBlank { "暂无分析结果" }, p = p, baseSize = 14.sp, lineHeight = 23.sp)
                    }
                }
            },
            confirmButton = {
                Button(shape = InkButtonShape, onClick = { showAdvice = false }) { Text("关闭") }
            }
        )
    }

    // 说一句就记账：输入 → 解析草稿 → 确认入账
    if (showNlDialog) {
        AlertDialog(
            onDismissRequest = { showNlDialog = false; vm.clearDraft() },
            title = { Text("说一句记账", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = nlText,
                        onValueChange = { nlText = it.take(120) },
                        label = { Text("例如：午饭 32 元 · 昨天打车 18.5", fontSize = 13.sp) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            shape = InkButtonShape,
                            onClick = { vm.parseDraft(nlText) },
                            enabled = nlText.isNotBlank() && !draftLoading,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (draftLoading) CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                            else Text(if (settings.aiEnabled) "AI 解析" else "解析", fontSize = 13.sp)
                        }
                    }
                    if (draftError.isNotBlank()) {
                        Text(draftError, fontSize = 12.sp, color = InkTone.Danger)
                    }
                    draft?.let { d ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                (if (d.isExpense) "- ¥ " else "+ ¥ ") + BudgetCalc.centsToYuanDisplay(d.amountCents),
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                fontSize = 26.sp,
                                color = if (d.isExpense) MaterialTheme.colorScheme.onBackground else InkTone.Success
                            )
                            Text(
                                "${d.category} · ${d.note} · ${SimpleDateFormat("MM-dd", Locale.CHINA).format(Date(d.spentAt))}（${d.source}）",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                shape = InkButtonShape,
                                onClick = {
                                    vm.confirmDraft(d)
                                    showNlDialog = false
                                    nlText = ""
                                },
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = p.accentTop, contentColor = p.onAccent)
                            ) { Text("记上", fontSize = 15.sp) }
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(shape = InkButtonShape, onClick = { showNlDialog = false; vm.clearDraft() }) { Text("关闭") }
            }
        )
    }

    // 账单导入预览：先看清多少笔、跳过多少，再决定写不写
    importResult?.let { result ->
        AlertDialog(
            onDismissRequest = { importResult = null },
            title = { Text("导入${result.source}", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (result.error != null) {
                        Text(result.error, fontSize = 13.sp, color = InkTone.Danger)
                    } else {
                        Text("识别到 ${result.entries.size} 笔，跳过 ${result.skipped} 笔（退款/不计收支等）", fontSize = 13.sp)
                        result.entries.take(8).forEach { b ->
                            Text(
                                SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(b.spentAt)) +
                                    "  " + (if (b.isExpense) "-" else "+") + "¥" + BudgetCalc.centsToYuanDisplay(b.amountCents) +
                                    "  " + b.category + (if (b.note.isBlank()) "" else " · " + b.note),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (result.entries.size > 8) {
                            Text("…… 其余 ${result.entries.size - 8} 笔同样入账", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("与账本里金额、分钟、备注都相同的记录会自动跳过，不会重复。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                if (result.error == null) {
                    Button(
                        shape = InkButtonShape,
                        onClick = {
                            vm.importBills(result.entries) { imported, duplicated ->
                                Toast.makeText(context, "已导入 $imported 笔，跳过重复 $duplicated 笔", Toast.LENGTH_SHORT).show()
                            }
                            importResult = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = p.accentTop, contentColor = p.onAccent)
                    ) { Text("导入 ${result.entries.size} 笔") }
                } else {
                    Button(shape = InkButtonShape, onClick = { importResult = null }) { Text("好") }
                }
            },
            dismissButton = {
                OutlinedButton(shape = InkButtonShape, onClick = { importResult = null }) { Text("取消") }
            }
        )
    }

    // 支付后自动记账：两条通道各自授权
    if (showAutoRecord) {
        AlertDialog(
            onDismissRequest = { showAutoRecord = false },
            title = { Text("支付后自动记账", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("开启自动记账", fontSize = 14.sp)
                            Text(
                                "抓取支付宝 / 微信的付款成功文案，自动记一笔，备注带「自动记账」前缀可长按删除。",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.autoRecordEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch { container.settingsRepository.setAutoRecordEnabled(enabled) }
                            }
                        )
                    }
                    Text("还需要在系统里授权（两选一即可，都开更稳）：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedButton(
                        shape = InkButtonShape,
                        onClick = { openSystemSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("① 授予「通知使用权」", fontSize = 13.sp) }
                    OutlinedButton(
                        shape = InkButtonShape,
                        onClick = { openSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("② 开启「习刻 · 自动记账」无障碍", fontSize = 13.sp) }
                    Text(
                        "无障碍只监听支付宝与微信两个应用，读到的文字只在本地解析，不上传、不保存原文。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 0.4.23：通道健康度看板——避免自动记账静默失效
                    val notifOn = isNotificationListenerEnabled(context)
                    val accOn = isAutoRecordAccessibilityEnabled(context)
                    Text(
                        "通道健康度：通知使用权${if (notifOn) "已授权" else "未授权"} · 无障碍${if (accOn) "已开启" else "未开启"}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (settings.autoRecordEnabled && !notifOn && !accOn) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface
                    )
                    if (settings.paymentLastCaptureAt > 0) {
                        Text(
                            "最近捕获：" + SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                                .format(Date(settings.paymentLastCaptureAt)) +
                                " · ${settings.paymentLastCaptureChannel} · ${settings.paymentLastCaptureNote}" +
                                " · 累计 ${settings.paymentAutoRecordCount} 笔",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            if (settings.autoRecordEnabled && !notifOn && !accOn)
                                "自动记账已开启但两个通道都未授权，当前无法捕获支付记录。"
                            else
                                "尚未捕获到支付记录；若已授权仍长时间无记录，可能是系统清理了后台服务，请检查电池白名单。",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(shape = InkButtonShape, onClick = { showAutoRecord = false }) { Text("关闭") }
            }
        )
    }
}

/** 0.4.23：通知监听通道是否已授权 */
private fun isNotificationListenerEnabled(context: android.content.Context): Boolean {
    val flat = runCatching {
        Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
    }.getOrNull().orEmpty()
    return flat.split(':').any { it.startsWith(context.packageName + "/") }
}

/** 0.4.23：自动记账无障碍服务是否已开启 */
private fun isAutoRecordAccessibilityEnabled(context: android.content.Context): Boolean {
    val flat = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    }.getOrNull().orEmpty()
    return flat.split(':').any { it.contains("PaymentAccessibilityService") }
}
