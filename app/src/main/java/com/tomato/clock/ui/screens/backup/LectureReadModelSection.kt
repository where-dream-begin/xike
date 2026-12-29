package com.tomato.clock.ui.screens.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.data.datastore.AppSettings
import com.tomato.clock.di.appContainer
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.launch

/**
 * 0.4.26：读题模型独立于聊天模型。
 * 聊天常用的纯文本模型不一定会读图，这里可以单独指定一个视觉模型，留空则跟随会话模型。
 */
@Composable
fun LectureReadModelSection() {
    val context = LocalContext.current
    val container = context.appContainer
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val p = rememberGlassPalette()
    val scope = rememberCoroutineScope()
    var input by remember(settings.lectureReadModel) { mutableStateOf(settings.lectureReadModel) }
    var notice by remember { mutableStateOf<String?>(null) }

    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("AI 讲题 · 读题模型", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.text)
            GlassHairline()
            Text(
                "留空则跟随当前会话模型。若聊天用的是纯文本模型、或读图总失败，可以在这里单独指定一个视觉模型（填写模型名，例如 gpt-4o、qwen-vl-max）。",
                fontSize = 12.sp, lineHeight = 18.sp, color = p.muted
            )
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("读题模型（可留空）") },
                placeholder = { Text("跟随会话模型") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassPrimaryButton(
                    text = "保存",
                    onClick = {
                        scope.launch {
                            container.settingsRepository.setLectureReadModel(input)
                            notice = if (input.isBlank()) "已恢复为跟随会话模型" else "读题将优先使用 $input"
                        }
                    }
                )
                GlassPillButton(
                    text = "清空",
                    onClick = {
                        input = ""
                        scope.launch {
                            container.settingsRepository.setLectureReadModel("")
                            notice = "已恢复为跟随会话模型"
                        }
                    }
                )
            }
            notice?.let { Text(it, fontSize = 12.sp, color = p.accent) }
            Text(
                "读图失败时应用会自动对该模型跑一次图片探针并重试；探针结果会保存在模型能力里。",
                fontSize = 11.sp, lineHeight = 16.sp, color = p.muted
            )
        }
    }
}
