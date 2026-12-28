package com.tomato.clock.ui.screens.focus

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.tomato.clock.ui.theme.InkButtonShape

/**
 * 需求 #13「顺手加白名单」弹窗：FOCUS 中切出 >30 秒后返回，展示使用情况探测到的最长非白名单应用，
 * 用户确认后加入白名单（autoAdded=true），取消则不写入。
 */
@Composable
fun AddToWhitelistDialog(packageName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val label = remember(packageName) {
        runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault(packageName)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "把 $label 加入学习桌面？") },
        text = { Text(text = "加入后可在专注页一键拉起该应用。") },
        confirmButton = {
            Button(shape = InkButtonShape, onClick = onConfirm) { Text(text = "加入") }
        },
        dismissButton = {
            OutlinedButton(shape = InkButtonShape, onClick = onDismiss) { Text(text = "取消") }
        }
    )
}
