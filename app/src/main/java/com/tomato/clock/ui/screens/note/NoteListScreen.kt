package com.tomato.clock.ui.screens.note

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.note.NoteAnalyzer
import com.tomato.clock.domain.note.NoteViewModel
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.InkMarkdownText
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val takenFormat = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

/** 查看态（ui 本地结构，避免 ui 层 import data.db —— 000 §3.1） */
private data class ViewingNote(val path: String, val subject: String, val takenAt: Long, val analysis: String?)

@Composable
fun NoteListScreen(onClose: () -> Unit, onCapture: () -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val vm: NoteViewModel = viewModel {
        NoteViewModel(
            notePhotoRepository = container.studyContainer.notePhotoRepository,
            analyzer = NoteAnalyzer(container.aiClient, container.lectureOcrClient),
            filesDir = context.filesDir,
            now = { System.currentTimeMillis() }
        )
    }
    val photos by vm.photos.collectAsState()
    val aiMessage by vm.aiMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var viewing by remember { mutableStateOf<ViewingNote?>(null) }
    val p = rememberGlassPalette()

    // 012 §3.3：aiMessage 非空时 SnackBar（分析中/完成/失败分型提示）
    LaunchedEffect(aiMessage) {
        if (aiMessage.isNotBlank()) snackbarHostState.showSnackbar(aiMessage)
    }

    Column(Modifier.fillMaxSize()) {
        GlassTopbar(
            title = "学习笔记",
            subtitle = "拍照 → AI 分析 → 归档到学科空间",
            onBack = onClose,
            trailing = { GlassPillButton(text = "拍照", onClick = onCapture, leadingGlyph = "◉") }
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (photos.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(48.dp))
                    GlassSurface(shape = RoundedCornerShape(24.dp)) {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 20.dp)) {
                            Text("暂无笔记", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = p.text)
                            Spacer(Modifier.height(6.dp))
                            Text("点右上角「拍照」记录一页笔记，AI 会提取概括、要点与建议。", fontSize = 13.sp, lineHeight = 21.sp, color = p.muted)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(photos, key = { it.id }) { photo ->
                        GlassSurface(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable {
                                viewing = ViewingNote(
                                    path = photo.photoPath,
                                    subject = photo.subject,
                                    takenAt = photo.takenAt,
                                    analysis = photo.aiAnalysis
                                )
                            },
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = File(context.filesDir, photo.photoPath),
                                    contentDescription = null,
                                    modifier = Modifier.size(88.dp).clip(RoundedCornerShape(14.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = photo.subject.ifBlank { "未标注学科" },
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        color = p.text
                                    )
                                    Text(takenFormat.format(Date(photo.takenAt)), fontSize = 11.sp, color = p.muted)
                                    if (photo.aiAnalysis != null) {
                                        GlassTag("已分析", InkToneKind.Success)
                                    } else {
                                        GlassTag("未分析", InkToneKind.Neutral)
                                    }
                                }
                                IconButton(
                                    onClick = { vm.analyzeNote(photo.id) },
                                    enabled = aiMessage != "分析中…"
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = "AI 分析", tint = p.accent)
                                }
                                IconButton(onClick = { vm.remove(photo.id) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "删除", tint = p.muted)
                                }
                            }
                        }
                    }
                }
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
            )
        }
    }

    viewing?.let { note ->
        Dialog(onDismissRequest = { viewing = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(
                Modifier.fillMaxSize().background(p.scrim).padding(horizontal = 16.dp, vertical = 26.dp),
                contentAlignment = Alignment.Center
            ) {
                GlassSurface(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(0.9f).clip(RoundedCornerShape(26.dp)),
                    shape = RoundedCornerShape(26.dp), strong = true, elevated = true
                ) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "笔记 · ${note.subject.ifBlank { "未标注学科" }}",
                                fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                                fontSize = 18.sp, color = p.text, modifier = Modifier.weight(1f)
                            )
                            GlassPillButton(text = "关闭", onClick = { viewing = null })
                        }
                        Text(takenFormat.format(Date(note.takenAt)), fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            AsyncImage(
                                model = File(context.filesDir, note.path),
                                contentDescription = null,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                                contentScale = ContentScale.Fit
                            )
                            Spacer(Modifier.height(10.dp))
                            val analysis = note.analysis
                            if (analysis == null) {
                                Text("尚未 AI 分析", fontSize = 13.sp, color = p.muted)
                            } else {
                                val parsed = remember(analysis) {
                                    runCatching { JSONObject(analysis) }.getOrNull()
                                }
                                if (parsed == null) {
                                    InkMarkdownText(text = analysis, p = p, baseSize = 13.sp, lineHeight = 22.sp)
                                } else {
                                    val sb = StringBuilder()
                                    val summary = parsed.optString("summary")
                                    if (summary.isNotBlank()) sb.append("**概括**：").append(summary).append("\n\n")
                                    val topics = parsed.optJSONArray("topics")?.let { arr ->
                                        (0 until arr.length()).joinToString("、") { arr.optString(it) }
                                    }.orEmpty()
                                    if (topics.isNotBlank()) sb.append("**要点**：").append(topics).append("\n\n")
                                    val quality = parsed.optString("quality")
                                    if (quality.isNotBlank()) sb.append("**书写**：").append(quality).append("\n\n")
                                    val suggestion = parsed.optString("suggestion")
                                    if (suggestion.isNotBlank()) sb.append("**建议**：").append(suggestion)
                                    InkMarkdownText(text = sb.toString(), p = p, baseSize = 13.sp, lineHeight = 22.sp)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
    }
}
