package com.tomato.clock.ui.screens.chat

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.data.db.ChatMessageEntity
import com.tomato.clock.domain.termux.RiskClassifier
import com.tomato.clock.domain.termux.TerminalRunState
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 对话内嵌终端工具卡（DSH 风格）：默认折叠为一行 `>_ 运行命令 ...`，点开全量显示命令/说明/风险/输出。
 * - /终端命令 的自然语言任务 → AI 规划 → AutoRun（低风险）或待确认（中/高）→ 结果原地更新
 * - 文件编辑 kind=edit 时显示目标路径和全量文本内容（实际执行的是 base64 安全写入命令）
 * - 状态持久化在 role=TOOL 的 chat_messages.content JSON 中；重启后仍可展开查看
 */
@Composable
internal fun TerminalToolCard(
    message: ChatMessageEntity,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val p = rememberGlassPalette()
    val state = remember(message.content) { TerminalRunState.decodeOrNull(message.content) }
    if (state == null) {
        GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
            Text(message.content, fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(12.dp))
        }
        return
    }
    val ctx = LocalContext.current
    var expanded by rememberSaveable(message.id) { mutableStateOf(false) }
    var acknowledged by remember(state.command, state.status) { mutableStateOf(false) }
    val isEdit = state.kind == TerminalRunState.KIND_EDIT
    val highRisk = state.actualRisk >= RiskClassifier.HIGH
    val (badgeText, tone) = terminalBadge(state)
    val shape = RoundedCornerShape(20.dp)
    val subtitle = when {
        isEdit && state.editPath.isNotBlank() -> state.editPath + if (state.append) " · 追加" else " · 覆盖"
        state.command.isNotBlank() -> state.command
        state.task.isNotBlank() -> state.task
        else -> "等待任务描述…"
    }

    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = shape) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.codeFill)
                        .border(1.dp, p.chipBorder, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(">_", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = p.accent)
                }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (isEdit) "编辑文件" else "运行命令",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text
                    )
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        color = p.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontFamily = if (!isEdit && state.command.isNotBlank()) FontFamily.Monospace else FontFamily.Default
                    )
                }
                Spacer(Modifier.width(6.dp))
                GlassBadge(text = badgeText, kind = tone)
                Spacer(Modifier.width(4.dp))
                Text(if (expanded) "▴" else "▾", fontSize = 12.sp, color = p.muted)
            }

            if (expanded) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(p.chipBorder))
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    if (state.task.isNotBlank()) {
                        Text("任务 · ${state.task}", fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
                    }
                    if (state.reason.isNotBlank()) {
                        Text("AI 说明 · ${state.reason}", fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
                    }
                    if (state.command.isNotBlank()) {
                        TerminalCodeBlock(
                            label = if (isEdit) "安全写入命令（base64）" else "命令",
                            text = "$ " + state.command
                        )
                    }
                    if (isEdit) {
                        Text(
                            text = "文件 · ${state.editPath}（${if (state.append) "追加" else "覆盖"}，${state.editContent.length} 字）",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.text
                        )
                        TerminalCodeBlock(label = "编辑后的完整内容", text = state.editContent.ifBlank { "（空文件）" })
                    }
                    if (state.hazards.isNotEmpty() && (state.status == TerminalRunState.AWAITING_CONFIRM || state.status == TerminalRunState.REJECTED)) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("执行危害", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                            state.hazards.forEach { h ->
                                Text("· $h", fontSize = 12.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    if (state.status == TerminalRunState.AWAITING_CONFIRM) {
                        Text(
                            text = "风险等级：" + com.tomato.clock.domain.termux.CommandPipeline.riskLabel(state.actualRisk),
                            fontSize = 11.sp,
                            color = p.muted
                        )
                        if (highRisk) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = acknowledged,
                                    onCheckedChange = { acknowledged = it },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = p.accent,
                                        checkmarkColor = p.onAccent,
                                        uncheckedColor = p.muted
                                    )
                                )
                                Text("我已阅读并理解上述危害", fontSize = 12.sp, color = p.text)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassPillButton(text = "取消", onClick = onCancel)
                            Spacer(Modifier.width(8.dp))
                            GlassPrimaryButton(
                                text = if (highRisk) "确认执行（高风险）" else "确认执行",
                                onClick = onConfirm,
                                enabled = !highRisk || acknowledged,
                                danger = highRisk
                            )
                        }
                    }
                    if (state.status == TerminalRunState.RUNNING || state.status == TerminalRunState.PLANNING) {
                        Text("Termux 处理中…", fontSize = 11.sp, color = p.muted)
                    }
                    if (state.error.isNotBlank()) {
                        Text(
                            text = state.error,
                            fontSize = 12.5.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (state.error.contains("allow-external-apps", ignoreCase = true)) {
                        val launch = ctx.packageManager.getLaunchIntentForPackage("com.termux")
                        if (launch != null) {
                            GlassPillButton(text = "打开 Termux 设置 allow-external-apps", onClick = {
                                ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            })
                        }
                    }
                    if (state.output.isNotBlank()) {
                        TerminalCodeBlock(label = "输出", text = state.output)
                    }
                    if (state.durationMs > 0L) {
                        Text("耗时 ${state.durationMs} ms", fontSize = 11.sp, color = p.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalCodeBlock(label: String, text: String) {
    val p = rememberGlassPalette()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 10.sp, color = p.muted, letterSpacing = 0.4.sp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(p.codeFill)
                .border(1.dp, p.chipBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 11.dp, vertical = 9.dp)
        ) {
            Text(
                text = text,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                color = p.text
            )
        }
    }
}

private fun terminalBadge(state: TerminalRunState): Pair<String, InkToneKind> = when (state.status) {
    TerminalRunState.PLANNING -> "◌ 规划中" to InkToneKind.Info
    TerminalRunState.AWAITING_CONFIRM -> "! 待确认" to InkToneKind.Warning
    TerminalRunState.RUNNING -> "… 执行中" to InkToneKind.Info
    TerminalRunState.OK -> "✓ 完成" to InkToneKind.Success
    TerminalRunState.FAILED -> "✗ 失败" to InkToneKind.Warning
    TerminalRunState.TIMEOUT -> "✗ 超时" to InkToneKind.Warning
    TerminalRunState.TERMUX_MISSING -> "! 未装 Termux" to InkToneKind.Warning
    TerminalRunState.REJECTED -> "⊘ 已拒绝" to InkToneKind.Warning
    TerminalRunState.CANCELLED -> "– 已取消" to InkToneKind.Neutral
    TerminalRunState.PLAN_ERROR -> "! 未规划" to InkToneKind.Warning
    TerminalRunState.BLOCKED -> "Ⅱ 专注中" to InkToneKind.Warning
    else -> state.status to InkToneKind.Neutral
}
