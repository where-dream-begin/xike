package com.tomato.clock.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.chat.AskQuestion
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassOutlineButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 2026-12-27 0.2.10 AI 主动提问卡：1-4 个问题，可点选项（支持多选）+「其他」自定义输入，
 * 提交后作为用户回答回灌，AI 在同一轮里继续。
 */
@Composable
fun AskQuestionCard(
    questions: List<AskQuestion>,
    onSubmit: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val p = rememberGlassPalette()
    // 每题已选中的选项下标
    var picked by remember(questions) { mutableStateOf<Map<Int, Set<Int>>>(emptyMap()) }
    // 每题「其他」开关与文本
    val otherOn = remember(questions) { mutableStateMapOf<Int, Boolean>() }
    val otherText = remember(questions) { mutableStateMapOf<Int, String>() }

    fun answered(index: Int): Boolean =
        (picked[index]?.isNotEmpty() == true) ||
            (otherOn[index] == true && otherText[index].orEmpty().isNotBlank())

    val canSubmit = questions.isNotEmpty() && questions.indices.all { answered(it) }

    fun buildAnswers(): List<String> = questions.mapIndexed { i, q ->
        val labels = picked[i].orEmpty().sorted().mapNotNull { q.options.getOrNull(it)?.label }
        val parts = labels.toMutableList()
        if (otherOn[i] == true) {
            val t = otherText[i].orEmpty().trim()
            if (t.isNotEmpty()) parts += "其他：$t"
        }
        parts.joinToString("；")
    }

    GlassSurface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        elevated = true
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassBadge("AI 想确认", InkToneKind.Accent)
                Spacer(Modifier.weight(1f))
                Text("${questions.size} 个问题", fontSize = 10.sp, color = p.muted, letterSpacing = 0.4.sp)
            }
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                questions.forEachIndexed { qi, q ->
                    if (qi > 0) Spacer(Modifier.height(12.dp))
                    if (q.header.isNotBlank()) {
                        Text(
                            q.header + if (q.multiple) "（可多选）" else "",
                            fontSize = 11.sp, color = p.muted, letterSpacing = 0.4.sp
                        )
                        Spacer(Modifier.height(3.dp))
                    }
                    Text(
                        "${qi + 1}. ${q.question}",
                        fontSize = 13.5.sp, lineHeight = 20.sp, color = p.text, fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(6.dp))
                    q.options.forEachIndexed { oi, option ->
                        val selected = picked[qi]?.contains(oi) == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) p.accentTop.copy(alpha = 0.16f) else p.accentTop.copy(alpha = 0.04f),
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    val cur = picked[qi].orEmpty()
                                    picked = picked + (qi to if (q.multiple) {
                                        if (selected) cur - oi else cur + oi
                                    } else {
                                        if (selected) emptySet() else setOf(oi)
                                    })
                                    if (selected) otherOn[qi] = false
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (selected) "✓" else "${'A' + oi}",
                                fontSize = 12.sp,
                                color = if (selected) p.accentTop else p.muted,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.width(9.dp))
                            Column {
                                Text(option.label, fontSize = 13.sp, color = p.text)
                                if (option.description.isNotBlank()) {
                                    Text(option.description, fontSize = 11.sp, lineHeight = 16.sp, color = p.muted)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    // 其他
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                val on = otherOn[qi] == true
                                otherOn[qi] = !on
                                if (on) otherText[qi] = ""
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (otherOn[qi] == true) "✓" else "…",
                            fontSize = 12.sp,
                            color = if (otherOn[qi] == true) p.accentTop else p.muted,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(9.dp))
                        Text("其他（自己填）", fontSize = 13.sp, color = p.text)
                    }
                    if (otherOn[qi] == true) {
                        OutlinedTextField(
                            value = otherText[qi].orEmpty(),
                            onValueChange = { otherText[qi] = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("补充你的想法…", fontSize = 13.sp) },
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                            shape = RoundedCornerShape(14.dp),
                            singleLine = true
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassOutlineButton(text = "取消", onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                GlassPrimaryButton(
                    text = "提交回答",
                    enabled = canSubmit,
                    onClick = { onSubmit(buildAnswers()) }
                )
            }
        }
    }
}
