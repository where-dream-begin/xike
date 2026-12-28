package com.tomato.clock.ui.screens.todo

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tomato.clock.domain.todo.TodoAiState
import com.tomato.clock.domain.todo.TodoCycleSplitter
import com.tomato.clock.domain.todo.TodoUiItem
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 待办页的液态玻璃弹窗：烟色玻璃 + 顶缘受光细线，浮在柔光 / 原页面之上。
 * 原 InkDialog 的插槽与表单字段不变，仍由 GenerateDialog / ManualAddDialog 使用。
 */
@Composable
private fun InkDialog(
    kicker: String,
    title: String,
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    val p = rememberGlassPalette()
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            // 弹窗背后的薄雾：压住底层文字，让玻璃仍是玻璃而不是重影；同时点空白可收起。
            Box(
                modifier = Modifier.matchParentSize()
                    .background(p.scrim.copy(alpha = if (p.isDark) 0.68f else 0.46f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissRequest
                    )
            )
            GlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                shape = RoundedCornerShape(28.dp),
                strong = true,
                elevated = true
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = kicker,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp,
                            color = p.accent
                        )
                        Text(
                            text = title,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp,
                            lineHeight = 30.sp,
                            color = p.text
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    content()
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        dismissButton()
                        Spacer(Modifier.width(8.dp))
                        confirmButton()
                    }
                }
            }
        }
    }
}

/** 输入框统一配色：烟色玻璃底 + 顶缘细线，聚焦时朱砂 */
@Composable
private fun glassFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = rememberGlassPalette().text,
    unfocusedTextColor = rememberGlassPalette().text,
    disabledTextColor = rememberGlassPalette().muted,
    focusedContainerColor = rememberGlassPalette().codeFill,
    unfocusedContainerColor = rememberGlassPalette().codeFill,
    disabledContainerColor = rememberGlassPalette().codeFill,
    cursorColor = rememberGlassPalette().accent,
    focusedBorderColor = rememberGlassPalette().accent.copy(alpha = 0.82f),
    unfocusedBorderColor = rememberGlassPalette().chipBorder,
    disabledBorderColor = rememberGlassPalette().chipBorder,
    focusedLabelColor = rememberGlassPalette().accent,
    unfocusedLabelColor = rememberGlassPalette().muted,
    disabledLabelColor = rememberGlassPalette().muted,
    focusedLeadingIconColor = rememberGlassPalette().muted,
    unfocusedLeadingIconColor = rememberGlassPalette().muted,
    focusedTrailingIconColor = rememberGlassPalette().muted,
    unfocusedTrailingIconColor = rememberGlassPalette().muted,
    focusedPlaceholderColor = rememberGlassPalette().muted,
    unfocusedPlaceholderColor = rememberGlassPalette().muted,
    disabledPlaceholderColor = rememberGlassPalette().muted
)

/** AI 生成对话框：多行输入 + 提交（Running 禁用）+ 对话框内错误文本 */
@Composable
fun GenerateDialog(
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
    aiState: TodoAiState
) {
    var input by remember { mutableStateOf("") }
    val running = aiState is TodoAiState.Running

    InkDialog(
        kicker = "AI 拆解 · DRAFT",
        title = "把要做的事说出来",
        onDismissRequest = { if (!running) onDismiss() },
        confirmButton = {
            GlassPrimaryButton(
                text = if (running) "生成中…" else "拆解成待办",
                onClick = { onSubmit(input) },
                enabled = !running && input.isNotBlank()
            )
        },
        dismissButton = {
            GlassPillButton(text = "取消", onClick = onDismiss, enabled = !running)
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("例如：明天上午背 50 个单词，复习高数第二章") },
                minLines = 3,
                enabled = !running,
                shape = RoundedCornerShape(14.dp),
                colors = glassFieldColors()
            )
            if (aiState is TodoAiState.Failed) {
                Text(
                    text = aiState.message,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

/**
 * 0.4.21 循环拆解对话框：把一条长待办按「每轮专注 + 轮间休息」拆成多轮番茄循环。
 * 实时预览轮次与每轮分钟数，校验不通过时禁用确认按钮并展示原因。
 */
@Composable
fun SplitCycleDialog(
    item: TodoUiItem,
    onDismiss: () -> Unit,
    onSubmit: (focusMinutes: Int, breakMinutes: Int) -> Unit
) {
    val p = rememberGlassPalette()
    val defaultFocus = remember(item.id) {
        minOf(50, maxOf(TodoCycleSplitter.MIN_FOCUS_MINUTES, item.estimatedMinutes / 2))
    }
    var focusText by remember(item.id) { mutableStateOf(defaultFocus.toString()) }
    var breakText by remember(item.id) { mutableStateOf("5") }
    val focus = focusText.toIntOrNull()
    val rest = breakText.toIntOrNull()
    val plan = if (focus != null && rest != null) {
        TodoCycleSplitter.plan(item.estimatedMinutes, focus, rest)
    } else null
    val planError = when {
        focus == null || rest == null -> "请输入整数分钟"
        else -> plan?.exceptionOrNull()?.message
    }

    InkDialog(
        kicker = "CYCLE SPLIT",
        title = "拆成番茄循环",
        onDismissRequest = onDismiss,
        confirmButton = {
            GlassPrimaryButton(
                text = plan?.getOrNull()?.let { "拆成 ${it.rounds} 轮" } ?: "无法拆解",
                onClick = {
                    if (plan?.isSuccess == true && focus != null && rest != null) {
                        onSubmit(focus, rest)
                    }
                },
                enabled = plan?.isSuccess == true
            )
        },
        dismissButton = { GlassPillButton(text = "取消", onClick = onDismiss) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "「${item.title}」预估 ${item.estimatedMinutes} 分钟，将按轮次拆成独立短待办并接入番茄循环。",
                fontSize = 12.sp, lineHeight = 18.sp, color = p.muted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = focusText,
                    onValueChange = { focusText = it.filter { c -> c.isDigit() }.take(3) },
                    modifier = Modifier.weight(1f),
                    label = { Text("每轮专注（分）") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = glassFieldColors()
                )
                OutlinedTextField(
                    value = breakText,
                    onValueChange = { breakText = it.filter { c -> c.isDigit() }.take(3) },
                    modifier = Modifier.weight(1f),
                    label = { Text("轮间休息（分）") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = glassFieldColors()
                )
            }
            val ok = plan?.getOrNull()
            if (ok != null) {
                Text(
                    text = TodoCycleSplitter.describe(ok),
                    fontSize = 12.sp, lineHeight = 18.sp, color = p.accent
                )
            } else if (!planError.isNullOrBlank()) {
                Text(
                    text = planError,
                    fontSize = 12.sp, lineHeight = 18.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/** 手动添加对话框：标题（必填）/ 学科 / 优先级下拉（默认中）/ 预估分钟（默认 30） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualAddDialog(
    onDismiss: () -> Unit,
    onSubmit: (title: String, subject: String, detail: String, priority: Int, estimatedMinutes: Int, startTimeMillis: Long?) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf(2) }
    var minutes by remember { mutableStateOf("30") }
    var expanded by remember { mutableStateOf(false) }

    InkDialog(
        kicker = "NEW ENTRY",
        title = "记下一件要做的事",
        onDismissRequest = { if (!expanded) onDismiss() },
        confirmButton = {
            GlassPrimaryButton(
                text = "添加",
                onClick = {
                    onSubmit(
                        title,
                        subject,
                        detail,
                        priority,
                        minutes.toIntOrNull() ?: 30,
                        null
                    )
                },
                enabled = title.isNotBlank()
            )
        },
        dismissButton = {
            GlassPillButton(text = "取消", onClick = onDismiss)
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("标题（必填）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = glassFieldColors()
            )
            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("学科") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = glassFieldColors()
            )
            OutlinedTextField(
                value = detail,
                onValueChange = { detail = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("补充说明") },
                minLines = 2,
                shape = RoundedCornerShape(14.dp),
                colors = glassFieldColors()
            )
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it }
            ) {
                OutlinedTextField(
                    value = when (priority) {
                        1 -> "高"
                        3 -> "低"
                        else -> "中"
                    },
                    onValueChange = {},
                    readOnly = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(),
                    label = { Text("优先级") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    shape = RoundedCornerShape(14.dp),
                    colors = glassFieldColors()
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("高") },
                        onClick = { priority = 1; expanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("中") },
                        onClick = { priority = 2; expanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("低") },
                        onClick = { priority = 3; expanded = false }
                    )
                }
            }
            OutlinedTextField(
                value = minutes,
                onValueChange = { minutes = it.filter { c -> c.isDigit() } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("预估分钟（默认 30）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = glassFieldColors()
            )
        }
    }
}
