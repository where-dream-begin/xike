package com.tomato.clock.ui.screens.analyze

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.analyze.ReviewState
import com.tomato.clock.ui.components.InkMarkdownText
import com.tomato.clock.ui.theme.InkButtonShape
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 0.4.63：教练式待办复盘对话框。
 * 流程：一句观察 + 1 个关键问题 → 用户回答 → 1 个追问 → 可执行建议 + 已沉淀的行动规则。
 */
@Composable
fun ReviewDialog(
    state: ReviewState,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var answers by remember(state) { mutableStateOf("") }
    val p = rememberGlassPalette()
    AlertDialog(
        onDismissRequest = { if (state !is ReviewState.Loading) onDismiss() },
        title = {
            Text(
                text = when {
                    state is ReviewState.Analyzed -> "复盘结果"
                    state is ReviewState.QuestionReady && state.round > 1 -> "AI 教练 · 追问"
                    else -> "AI 教练复盘"
                }
            )
        },
        text = {
            when (state) {
                is ReviewState.Loading -> Column {
                    Text(text = "AI 教练正在结合本次专注数据思考…", fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(text = "先看一句观察，只问一个关键问题。", fontSize = 12.sp, color = p.muted)
                }
                is ReviewState.QuestionReady -> Column {
                    if (state.observation.isNotBlank()) {
                        Text(text = "教练观察", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                        Text(text = state.observation, fontSize = 13.sp, lineHeight = 20.sp, color = p.muted)
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    if (state.round > 1 && state.previousQuestion.isNotBlank()) {
                        Text(
                            text = "上一问：${state.previousQuestion}",
                            fontSize = 11.5.sp, color = p.muted, lineHeight = 17.sp
                        )
                        Text(
                            text = "你的回答：${state.previousAnswer.ifBlank { "（未填写）" }}",
                            fontSize = 11.5.sp, color = p.muted, lineHeight = 17.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    Text(
                        text = if (state.round > 1) "追问" else "关键问题",
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.accent
                    )
                    InkMarkdownText(text = state.question, p = p, baseSize = 15.sp, lineHeight = 24.sp)
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = answers,
                        onValueChange = { answers = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = {
                            Text(
                                if (state.round > 1) "回答追问，帮你生成可执行规则"
                                else "用 1-2 句话回答即可"
                            )
                        },
                        minLines = 3
                    )
                }
                is ReviewState.Analyzed -> Column {
                    if (state.observation.isNotBlank()) {
                        Text(text = "教练观察", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                        Text(text = state.observation, fontSize = 13.sp, lineHeight = 20.sp, color = p.muted)
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    if (state.advice.isNotBlank()) {
                        Text(text = "可执行建议", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                        Text(text = state.advice, fontSize = 14.sp, lineHeight = 21.sp)
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    if (state.rule.isNotBlank()) {
                        Text(
                            text = if (state.ruleSaved) "行动规则 · 已保存，下次 AI 规划待办会自动参考"
                            else "行动规则",
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.accent
                        )
                        Text(text = state.rule, fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    Text(
                        text = "今日状态：${state.label}（${state.score} 分）· " +
                            if (state.fromAi) "AI 教练" else "本地教练规则",
                        fontSize = 12.sp, color = p.muted
                    )
                }
                is ReviewState.Failed -> Column {
                    InkMarkdownText(text = state.message, p = p, baseSize = 14.sp, lineHeight = 22.sp)
                }
                ReviewState.Idle -> Unit
            }
        },
        confirmButton = {
            when (state) {
                is ReviewState.QuestionReady -> Button(
                    shape = InkButtonShape,
                    onClick = {
                        val text = answers.trim()
                        if (text.isNotEmpty()) {
                            onSubmit(text)
                            answers = ""
                        }
                    },
                    enabled = answers.isNotBlank()
                ) { Text(text = if (state.round > 1) "生成行动规则" else "继续追问") }
                is ReviewState.Analyzed -> Button(shape = InkButtonShape, onClick = onDismiss) { Text(text = "完成") }
                is ReviewState.Failed -> Button(shape = InkButtonShape, onClick = onDismiss) { Text(text = "关闭") }
                else -> {}
            }
        },
        dismissButton = {
            when (state) {
                is ReviewState.QuestionReady -> OutlinedButton(shape = InkButtonShape, onClick = onDismiss) { Text(text = "稍后再说") }
                else -> {}
            }
        }
    )
}
