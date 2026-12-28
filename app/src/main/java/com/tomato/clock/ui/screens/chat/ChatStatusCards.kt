package com.tomato.clock.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.chat.ChatConfirmRequest
import com.tomato.clock.domain.chat.ChatTaskProgress
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassOutlineButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette

/** 0.2.11 report_progress：AI 多步任务进度卡（步骤 + 进度条），可收起，不落库。 */
@Composable
fun TaskProgressCard(progress: ChatTaskProgress, onDismiss: () -> Unit) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(24.dp)
    GlassSurface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = shape,
        elevated = true
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassBadge("任务进度", InkToneKind.Info)
                Spacer(Modifier.weight(1f))
                Text("${progress.current}/${progress.steps.size} · ${progress.percent}%", fontSize = 11.sp, color = p.muted)
            }
            Spacer(Modifier.height(8.dp))
            Text(progress.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.chipFill)
            ) {
                Box(
                    Modifier.fillMaxWidth(progress.percent.coerceIn(0, 100) / 100f)
                        .height(6.dp).clip(RoundedCornerShape(3.dp))
                        .background(Brush.horizontalGradient(listOf(p.accentTop, p.accentBottom)))
                )
            }
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier.fillMaxWidth().heightIn(max = 150.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                progress.steps.forEachIndexed { i, step ->
                    val marker = when { i < progress.current -> "✓"; i == progress.current -> "▸"; else -> "·" }
                    val color = when { i < progress.current -> p.accent; i == progress.current -> p.text; else -> p.muted }
                    Row(verticalAlignment = Alignment.Top) {
                        Text(marker, fontSize = 12.sp, color = color, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(18.dp))
                        Text(step, fontSize = 12.5.sp, lineHeight = 19.sp, color = color, modifier = Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GlassOutlineButton(text = "收起", onClick = onDismiss)
            }
        }
    }
}

/** 0.2.11 confirm_action：通用授权卡（中/高风险确认），确认或取消后回执继续给 AI。 */
@Composable
fun ConfirmActionCard(request: ChatConfirmRequest, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(24.dp)
    val high = request.danger == "高"
    GlassSurface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = shape,
        elevated = true
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassBadge("需要确认", if (high) InkToneKind.Accent else InkToneKind.Warning)
                Spacer(Modifier.weight(1f))
                Text("风险 · ${request.danger}", fontSize = 11.sp, color = if (high) p.accent else p.muted)
            }
            Spacer(Modifier.height(8.dp))
            Text(request.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            if (request.detail.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(request.detail, fontSize = 12.5.sp, lineHeight = 19.sp, color = p.muted)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GlassOutlineButton(text = "取消", onClick = onCancel)
                Spacer(Modifier.width(8.dp))
                GlassPrimaryButton(text = if (high) "确认执行" else "确认", onClick = onConfirm, danger = high)
            }
        }
    }
}
