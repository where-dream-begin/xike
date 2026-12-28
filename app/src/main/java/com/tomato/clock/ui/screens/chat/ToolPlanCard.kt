package com.tomato.clock.ui.screens.chat

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.chat.ChatToolPlan
import com.tomato.clock.domain.chat.ChatTools
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 2026-12-27 0.2.6 单轮多工具确认卡：AI 一轮里规划的多条待办/目标操作先列出来，
 * 点「全部执行」才依次落库；执行结果会回灌给 AI 继续这一轮并给出总结。
 */
@Composable
fun ToolPlanCard(plan: ChatToolPlan, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val p = rememberGlassPalette()
    GlassSurface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        elevated = true
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassBadge("待执行操作", InkToneKind.Accent)
                Spacer(Modifier.weight(1f))
                Text("${plan.calls.size} 项 · 等你确认", fontSize = 10.sp, color = p.muted, letterSpacing = 0.4.sp)
            }
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 168.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                plan.calls.forEachIndexed { index, call ->
                    Text(
                        "${index + 1}. ${ChatTools.describe(call)}",
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = p.text,
                        fontWeight = FontWeight.Medium
                    )
                    if (index != plan.calls.lastIndex) Spacer(Modifier.height(6.dp))
                }
            }
            val pre = plan.prefetched
            if (pre.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "另已自动查询：" + pre.joinToString("；") { it.message.lineSequence().first() },
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = p.muted
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassPillButton(text = "取消", onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                GlassPrimaryButton(text = "全部执行", onClick = onConfirm)
            }
        }
    }
}
