package com.tomato.clock.ui.screens.whitelist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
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
import com.tomato.clock.domain.whitelist.AppCatalog
import com.tomato.clock.domain.whitelist.InstalledApp
import com.tomato.clock.ui.theme.InkButtonShape

/** 已安装应用选择：搜索框（label/包名包含匹配，大小写不敏感）+ 已加入白名单的置灰不可选 */
@Composable
fun AppPickerDialog(
    catalog: AppCatalog,
    alreadyWhitelisted: Set<String>,
    onPick: (InstalledApp) -> Unit,
    onDismiss: () -> Unit
) {
    val installed = remember { catalog.installedLaunchableApps() }
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, installed) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) installed
        else installed.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "选择要加入白名单的应用") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(text = "搜索应用名或包名") },
                    singleLine = true
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    items(filtered, key = { it.packageName }) { app ->
                        val added = app.packageName in alreadyWhitelisted
                        ListItem(
                            headlineContent = { Text(text = app.label) },
                            supportingContent = { Text(text = app.packageName, fontSize = 11.sp) },
                            // 009 §3.4 实现说明：未加入项整行 clickable（唯一交互），已加入项不挂 clickable
                            modifier = Modifier.padding(vertical = 2.dp).then(
                                if (added) Modifier else Modifier.clickable { onPick(app) }
                            ),
                            trailingContent = {
                                if (added) Text(text = "已加入", fontSize = 11.sp)
                            },
                            tonalElevation = if (added) 0.dp else 2.dp
                        )
                        if (!added) {
                            Text(
                                text = "加入",
                                fontSize = 12.sp,
                                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            OutlinedButton(shape = InkButtonShape, onClick = onDismiss) { Text(text = "取消") }
        }
    )
}
