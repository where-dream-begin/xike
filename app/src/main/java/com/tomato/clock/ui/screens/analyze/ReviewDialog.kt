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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.analyze.ReviewState
import com.tomato.clock.ui.components.InkMarkdownText
import com.tomato.clock.ui.theme.InkButtonShape
import com.tomato.clock.ui.theme.rememberGlassPalette

/** 完成待办后的复盘对话框（011 §3.4：Loading/QuestionReady/Analyzed/Failed 四态） */
@Composable
fun ReviewDialog(
    state: ReviewState,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var answers by remember { mutableStateOf("") }
    val p = rememberGlassPalette()
    AlertDialog(
        onDismissRequest = { if (state !is ReviewState.Loading) onDismiss() },
        title = {
            Text(text = if (state is ReviewState.Analyzed) "复盘结果" else "完成复盘")
        },
        text = {
            when (state) {
                is ReviewState.Loading -> Text(text = "正在生成问题…")
                is ReviewState.QuestionReady -> Column {
                    InkMarkdownText(text = state.question, p = p, baseSize = 15.sp, lineHeight = 24.sp)
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = answers,
                        onValueChange = { answers = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(text = "写下你的复盘回答") },
                        minLines = 3
                    )
                }
                is ReviewState.Analyzed -> Column {
                    Text(text = "状态：${state.label}（${state.score}分）", fontSize = 16.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (state.fromAi) "AI 生成" else "本地规则",
                        fontSize = 12.sp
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
                is ReviewState.QuestionReady -> Button(shape = InkButtonShape, 
                    onClick = { onSubmit(answers) },
                    enabled = answers.isNotBlank()
                ) { Text(text = "提交") }
                is ReviewState.Failed -> Button(shape = InkButtonShape, onClick = { onSubmit(answers) }) { Text(text = "重试") }
                is ReviewState.Analyzed -> Button(shape = InkButtonShape, onClick = onDismiss) { Text(text = "关闭") }
                else -> {}
            }
        },
        dismissButton = {
            when (state) {
                is ReviewState.QuestionReady -> OutlinedButton(shape = InkButtonShape, onClick = onDismiss) { Text(text = "取消") }
                is ReviewState.Failed -> OutlinedButton(shape = InkButtonShape, onClick = onDismiss) { Text(text = "关闭") }
                else -> {}
            }
        }
    )
}
