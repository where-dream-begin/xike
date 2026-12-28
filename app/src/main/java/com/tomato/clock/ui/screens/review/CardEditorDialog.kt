package com.tomato.clock.ui.screens.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.unit.dp
import com.tomato.clock.ui.theme.InkButtonShape

/** 013 §3.3：学科（可选）/ 正面（必填）/ 背面（必填）三输入框 + 保存 */
@Composable
fun CardEditorDialog(
    onSave: (subject: String, front: String, back: String) -> Unit,
    onDismiss: () -> Unit
) {
    var subject by remember { mutableStateOf("") }
    var front by remember { mutableStateOf("") }
    var back by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "新建卡片") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = subject, onValueChange = { subject = it },
                    label = { Text(text = "学科（可选）") }, singleLine = true
                )
                OutlinedTextField(
                    value = front, onValueChange = { front = it },
                    label = { Text(text = "正面（必填）") }
                )
                OutlinedTextField(
                    value = back, onValueChange = { back = it },
                    label = { Text(text = "背面（必填）") }
                )
            }
        },
        confirmButton = {
            Button(shape = InkButtonShape, 
                onClick = { onSave(subject.trim(), front.trim(), back.trim()) },
                enabled = front.isNotBlank() && back.isNotBlank()
            ) { Text(text = "保存") }
        },
        dismissButton = {
            OutlinedButton(shape = InkButtonShape, onClick = onDismiss) { Text(text = "取消") }
        }
    )
}
