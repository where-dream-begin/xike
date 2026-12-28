package com.tomato.clock.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.clarify.ClarifyEngine
import com.tomato.clock.domain.clarify.ClarifyScene
import com.tomato.clock.domain.clarify.ClarifyState
import com.tomato.clock.domain.clarify.ClarifyTrigger
import kotlinx.coroutines.launch

/**
 * 2026-12-27 v10.1 自动追问卡（跨 AI 通用）：
 * 当入口检测到「信息不全」时先弹这张卡；用户答完或跳过后再执行原动作。
 * 待办 AI、学科 AI、管家 AI、目标 AI 共用。
 */
@Composable
fun AutoClarifyDialog(
    scene: ClarifyScene,
    topic: String,
    context: String,
    originalInput: String,
    onProceed: (enrichedInput: String) -> Unit,
    onDismiss: () -> Unit
) {
    val container = LocalContext.current.appContainer
    val engine = remember { ClarifyEngine(container.aiClient) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(ClarifyState(scene = scene, maxRounds = 2)) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        busy = true
        val next = state.withDecision(engine.ask(scene, topic, context, state))
        state = next
        busy = false
        // AI 判定信息已足够：不打扰，直接执行原动作
        if (next.finished) onProceed(originalInput)
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("先确认几件事", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "信息不太全，先补两句会让结果更准（最多 ${state.maxRounds} 轮）。",
                    fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (busy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier)
                        Text("AI 正在判断还需要什么…", fontSize = 12.5.sp)
                    }
                } else {
                    state.questions.forEach { q ->
                        Text(q.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        q.options.chunked(2).forEach { row ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                row.forEach { option ->
                                    GlassPillButton(
                                        text = "${option.key} ${option.label}",
                                        onClick = { state = state.select(q.id, option.label) },
                                        active = state.selected[q.id] == option.label,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        if (q.allowCustom) {
                            val selectedText = state.selected[q.id].orEmpty()
                            val isOption = q.options.any { it.label == selectedText }
                            OutlinedTextField(
                                value = if (isOption) "" else selectedText,
                                onValueChange = { state = state.select(q.id, it) },
                                placeholder = { Text("E 其他：也可以自己写", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = state.allAnswered && !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        val committed = state.commitRound()
                        val decision = engine.ask(scene, topic, context, committed)
                        val next = committed.withDecision(decision)
                        state = next
                        busy = false
                        // 判定足够 / 轮数用尽 → 带着补充信息执行原动作
                        if (next.finished) onProceed(ClarifyTrigger.enrich(originalInput, next))
                    }
                }
            ) { Text("继续") }
        },
        dismissButton = {
            Row {
                TextButton(enabled = !busy, onClick = { onProceed(originalInput) }) { Text("不用补充") }
                TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") }
            }
        }
    )
}
