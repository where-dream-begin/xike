package com.tomato.clock.ui.screens.pomodoro

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 0.4.4 单次番茄时长选择：预设 + 自定义分钟数。
 * 只改这一次，不会改设置里的默认专注时长。
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun FocusDurationDialog(
    currentMinutes: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var custom by remember(currentMinutes) { mutableStateOf(currentMinutes.coerceIn(1, 480).toString()) }
    val parsed = custom.trim().toIntOrNull()?.takeIf { it in 1..480 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("本次专注多久？", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "只改这一次，不改默认的番茄时长。",
                    fontSize = 12.5.sp,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(15, 25, 45, 60, 90, 120).forEach { m ->
                        if (m == currentMinutes) {
                            TextButton(onClick = { onPick(m) }, modifier = Modifier.padding(0.dp)) {
                                Text("$m 分 ✓", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            TextButton(onClick = { onPick(m) }, modifier = Modifier.padding(0.dp)) { Text("$m 分") }
                        }
                    }
                }
                OutlinedTextField(
                    value = custom,
                    onValueChange = { v -> custom = v.filter { it.isDigit() }.take(3) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("自定义分钟（1–480）") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null, onClick = { parsed?.let(onPick) }) { Text("用这个时长") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
