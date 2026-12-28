package com.tomato.clock.ui.screens.whitelist

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import com.tomato.clock.domain.strict.StrictExternalFlow
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.whitelist.AppCatalog
import com.tomato.clock.domain.whitelist.WhitelistRecommender
import com.tomato.clock.ui.components.GlassButton
import com.tomato.clock.ui.components.GlassOutlineButton
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.launch
import com.tomato.clock.ui.theme.InkButtonShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun WhitelistScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val scope = rememberCoroutineScope()
    val apps by container.budgetContainer.whitelistRepository.observeAll()
        .collectAsState(initial = emptyList())
    val catalog = remember { AppCatalog(context) }
    var showPicker by remember { mutableStateOf(false) }
    var recommendations by remember { mutableStateOf(emptyList<com.tomato.clock.domain.whitelist.RecommendedApp>()) }
    var recommendHint by remember { mutableStateOf("") }
    // 009 §1 验收 5：无未完成待办或无匹配 → 推荐区空态提示
    var recommendEmpty by remember { mutableStateOf(false) }

    val p = rememberGlassPalette()
    Column(modifier = Modifier.fillMaxSize()) {
        GlassTopbar(
            title = "白名单管理",
            subtitle = "专注时会屏蔽未加入的应用",
            onBack = onClose,
            trailing = { OverlayAuthButton(context) }
        )
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        if (apps.isEmpty()) {
            Text(text = "白名单为空，点击下方添加应用或查看推荐", fontSize = 13.sp, color = p.muted)
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(apps, key = { it.packageName }) { app ->
                GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Row(
                        modifier = Modifier.padding(12.dp).clickable {
                            val launch = catalog.launchIntentOf(app.packageName) ?: return@clickable
                            // 严格模式的屏幕固定会阻止跳到别的 Activity，无障碍也会把非系统应用拉回。
                            // 白名单是用户明确允许的应用：解除固定、给该包名放行，再打开；回到习刻会重新固定。
                            StrictExternalFlow.beginForPackage(app.packageName)
                            runCatching { context.findActivity()?.stopLockTask() }
                            runCatching { context.startActivity(launch) }
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = app.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                            Text(text = app.packageName, fontSize = 11.sp, color = p.muted)
                        }
                        GlassTag(if (app.autoAdded) "顺手加入" else "手动添加", if (app.autoAdded) InkToneKind.Warning else InkToneKind.Neutral)
                        IconButton(onClick = {
                            scope.launch {
                                container.budgetContainer.whitelistRepository.remove(app.packageName)
                            }
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = "删除", tint = p.muted)
                        }
                    }
                }
            }
        }

        if (recommendations.isNotEmpty()) {
            Text(text = "推荐（基于最近待办：$recommendHint）", fontSize = 13.sp, color = p.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                recommendations.take(4).forEach { rec ->
                    GlassPillButton(text = "${rec.app.label}（${rec.taskTypeHint}）", onClick = {
                        scope.launch {
                            container.budgetContainer.whitelistRepository.addOrMoveToTop(
                                packageName = rec.app.packageName, label = rec.app.label,
                                taskTypeHint = rec.taskTypeHint, autoAdded = false,
                                now = System.currentTimeMillis()
                            )
                            recommendations = recommendations.filterNot { it.app.packageName == rec.app.packageName }
                        }
                    })
                }
            }
        } else if (recommendEmpty) {
            Text(text = "暂无推荐：先添加一个待办，或直接手动添加应用", fontSize = 13.sp, color = p.muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassButton(text = "添加应用", onClick = { showPicker = true })
            GlassOutlineButton(text = "查看推荐", onClick = {
                scope.launch {
                    val todo = container.pomodoroContainer.todoRepository.getByStatus(0).firstOrNull()
                    if (todo == null) {
                        recommendHint = ""
                        recommendations = emptyList()
                        recommendEmpty = true
                    } else {
                        recommendHint = if (todo.subject.isBlank()) todo.title else todo.subject
                        val whitelist = container.budgetContainer.whitelistRepository
                            .getAll().map { it.packageName }.toSet()
                        recommendations = WhitelistRecommender.recommend(
                            installed = catalog.installedLaunchableApps(),
                            subject = todo.subject, taskTitle = todo.title,
                            whitelistedPackages = whitelist
                        )
                        recommendEmpty = recommendations.isEmpty()
                    }
                }
            })
        }
        }
    }

    if (showPicker) {
        AppPickerDialog(
            catalog = catalog,
            alreadyWhitelisted = apps.map { it.packageName }.toSet(),
            onPick = { picked ->
                scope.launch {
                    container.budgetContainer.whitelistRepository.addOrMoveToTop(
                        packageName = picked.packageName, label = picked.label,
                        taskTypeHint = "", autoAdded = false, now = System.currentTimeMillis()
                    )
                    showPicker = false
                }
            },
            onDismiss = { showPicker = false }
        )
    }
}

/** 000 §9.4 悬浮窗授权引导：未授权跳系统设置，已授权显示「已授权」 */
@Composable
private fun OverlayAuthButton(context: Context) {
    var granted by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
    LaunchedEffect(Unit) {
        granted = android.provider.Settings.canDrawOverlays(context)
    }
    if (granted) {
        GlassTag("悬浮窗已授权", InkToneKind.Success)
    } else {
        GlassPillButton(text = "开启悬浮窗", onClick = {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }, active = true)
    }
}
