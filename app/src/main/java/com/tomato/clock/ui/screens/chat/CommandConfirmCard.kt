package com.tomato.clock.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.termux.CommandPipeline
import com.tomato.clock.domain.termux.ExecResult
import com.tomato.clock.domain.termux.PlannedCommand
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette

/** 024 §3.4 分级确认卡（液态玻璃内嵌片）：中风险普通确认；高风险列危害清单 + 勾选后红色二次确认 */
@Composable
fun CommandConfirmCard(
    planned: PlannedCommand,
    decision: CommandPipeline.Decision.NeedConfirm,
    executing: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val p = rememberGlassPalette()
    val high = decision.risk >= 2
    var acknowledged by remember(planned.command) { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    val edge = if (high) MaterialTheme.colorScheme.error.copy(alpha = 0.32f) else p.chipBorder
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.codeFill)
            .border(1.dp, edge, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassBadge(
                text = if (high) "高风险" else "中风险",
                kind = if (high) InkToneKind.Warning else InkToneKind.Info
            )
            Spacer(Modifier.width(8.dp))
            Text("确认后执行", fontSize = 12.sp, color = p.muted, modifier = Modifier.weight(1f))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.chipFill)
                .border(1.dp, p.chipBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(planned.command, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp, color = p.text)
        }
        if (planned.reason.isNotBlank()) {
            Text("理由：${planned.reason}", fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
        }
        if (high) {
            Text("执行危害：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
            decision.hazards.forEach { h ->
                Text("· $h", fontSize = 12.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.error)
            }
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
            GlassPillButton(text = "取消", onClick = onCancel, enabled = !executing)
            Spacer(Modifier.width(8.dp))
            GlassPrimaryButton(
                text = if (executing) "执行中…" else if (high) "确认执行（高风险）" else "确认执行",
                onClick = onConfirm,
                enabled = !executing && (!high || acknowledged),
                danger = high
            )
        }
    }
}

/** 024 §3.4 执行结果回显卡（仅内存态，不写聊天库/事件，避免输出全文落盘） */
@Composable
fun CommandResultCard(result: ExecResult) {
    val p = rememberGlassPalette()
    val label = when (result.status) {
        "ok" -> "执行成功"
        "termux_missing" -> "未安装 Termux"
        "timeout" -> "执行超时"
        "rejected" -> "已拒绝"
        else -> "执行失败"
    }
    val tone = when (result.status) {
        "ok" -> InkToneKind.Success
        else -> InkToneKind.Warning
    }
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.codeFill)
            .border(1.dp, p.chipBorder, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassBadge(text = label, kind = tone)
            if (result.durationMs > 0) {
                Spacer(Modifier.width(8.dp))
                Text("${result.durationMs}ms", fontSize = 11.sp, color = p.muted)
            }
            Spacer(Modifier.weight(1f))
            Text("执行回显", fontSize = 10.sp, color = p.muted, letterSpacing = 0.4.sp)
        }
        if (result.output.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.chipFill)
                    .border(1.dp, p.chipBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    result.output,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                    color = p.text
                )
            }
        }
        result.error?.let { err ->
            Text(err, fontSize = 12.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.error)
        }
    }
}
