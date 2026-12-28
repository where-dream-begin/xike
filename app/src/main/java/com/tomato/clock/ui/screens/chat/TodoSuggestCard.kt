package com.tomato.clock.ui.screens.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.chat.ProgressEval
import com.tomato.clock.domain.chat.TodoSuggestion
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette

/** 021 T6：AI 返回待办建议 → 液态玻璃确认卡（标题/分钟/日期）→ 确认才落库 */
@Composable
fun TodoSuggestCard(suggestion: TodoSuggestion, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val p = rememberGlassPalette()
    GlassSurface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        elevated = true
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassBadge("待办建议", InkToneKind.Accent)
                Spacer(Modifier.weight(1f))
                Text("等你确认", fontSize = 10.sp, color = p.muted, letterSpacing = 0.4.sp)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                suggestion.title,
                fontSize = 17.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.text
            )
            Spacer(Modifier.height(7.dp))
            Text(
                "约 ${suggestion.minutes} 分钟" +
                    (if (suggestion.date.isNotBlank()) "  ·  ${suggestion.date}" else "  ·  今天"),
                fontSize = 12.sp,
                color = p.muted
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassPillButton(text = "忽略", onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                GlassPrimaryButton(text = "确认添加", onClick = onConfirm)
            }
        }
    }
}

/** 021 T6：进度评估结果卡 → 确认写入 / 本地估算（AI 失败回退） / 忽略 */
@Composable
fun ProgressEvalCard(
    eval: ProgressEval,
    onConfirm: () -> Unit,
    onLocalEstimate: () -> Unit,
    onDismiss: () -> Unit
) {
    val p = rememberGlassPalette()
    val percent = eval.progress.coerceIn(0, 100)
    GlassSurface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        elevated = true
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassBadge("进度评估", InkToneKind.Info)
                Spacer(Modifier.weight(1f))
                Text("AI 评估", fontSize = 10.sp, color = p.muted, letterSpacing = 0.4.sp)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text("建议进度", fontSize = 13.sp, color = p.muted, modifier = Modifier.padding(bottom = 5.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "$percent%",
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 30.sp,
                    color = p.text
                )
            }
            if (eval.note.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(eval.note, fontSize = 13.sp, lineHeight = 20.sp, color = p.muted)
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassPillButton(text = "忽略", onClick = onDismiss)
                Spacer(Modifier.width(6.dp))
                GlassPillButton(text = "本地估算", onClick = onLocalEstimate)
                Spacer(Modifier.width(6.dp))
                GlassPrimaryButton(text = "确认写入", onClick = onConfirm)
            }
        }
    }
}
