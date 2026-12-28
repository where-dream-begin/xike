package com.tomato.clock.ui.screens.podcast

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.podcast.PodcastChapter
import com.tomato.clock.domain.podcast.PodcastGenerator
import com.tomato.clock.domain.podcast.PodcastScript
import com.tomato.clock.domain.podcast.PodcastSpeakerRole
import com.tomato.clock.domain.chat.ChatRoles
import com.tomato.clock.domain.chat.ChatReplayCodec
import com.tomato.clock.domain.chat.ChatReplayKind
import com.tomato.clock.ui.components.GlassNotice
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.InkKicker
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.LiquidGlassBackdrop
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.isActive

/**
 * 0.4.6 学习播客：由 AI 对话里的 generate_podcast 工具打开；不是首页入口。
 * 同一对话的上下文 + 当前 space（todospace/subjectspace/知识库）作为素材，生成一男一女双人播客。
 * 语音先尝试云端 TTS（Xiaoxiao 女声 / Yunxi 男声），失败自动回退系统 TTS。
 */
@Composable
fun PodcastScreen(
    onClose: () -> Unit,
    initialTopic: String = "",
    autoStart: Boolean = false,
    chatScopeType: Int = -1,
    chatScopeId: Long = 0L,
    chatSubjectName: String = ""
) {
    val context = LocalContext.current
    val container = context.applicationContext.appContainer
    val p = rememberGlassPalette()
    val vm: PodcastViewModel = viewModel {
        PodcastViewModel(
            todoRepository = container.pomodoroContainer.todoRepository,
            workspaceRepository = container.workspaceRepository,
            generator = PodcastGenerator(container.aiClient),
            now = { System.currentTimeMillis() },
            contextAssembler = container.contextAssembler,
            originScopeType = chatScopeType,
            originScopeId = chatScopeId,
            originSubjectName = chatSubjectName
        )
    }
    val state by vm.state.collectAsState()
    val script = state.script

    // 0.4.6：从 AI 工具进入 → 直接用当前对话与 space 自动生成一期播客。
    var autoStarted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(autoStart, chatScopeType, chatScopeId, chatSubjectName) {
        if (autoStart && !autoStarted) {
            autoStarted = true
            vm.generate(initialTopic)
        }
    }
    // 0.4.6：把生成结果写回同一 AI 对话（同一对话的另一视图，不是孤立页面）
    LaunchedEffect(state.announceGenerated, script?.generatedAt, chatScopeType, chatScopeId) {
        if (state.announceGenerated && script != null && chatScopeType >= 0) {
            vm.consumeGeneratedAnnouncement()
            val messageId = container.pomodoroContainer.chatRepository.append(
                chatScopeType, chatScopeId, ChatRoles.ASSISTANT,
                podcastChatSummary(script), System.currentTimeMillis()
            )
            runCatching {
                container.pomodoroContainer.chatRepository.updateReplay(
                    messageId, ChatReplayKind.PODCAST, ChatReplayCodec.encodePodcast(script)
                )
            }
        }
    }

    var playing by remember { mutableStateOf(false) }
    var activeChapter by remember { mutableIntStateOf(0) }
    var playNonce by remember { mutableIntStateOf(0) }
    var voiceNotice by remember { mutableStateOf<String?>(null) }
    val speaker = remember { PodcastSpeaker(context.applicationContext) }
    DisposableEffect(Unit) { onDispose { speaker.release() } }

    // 0.4.6：按章节 + 每句 speaker（女/男）连播：云端 TTS 优先，失败回退系统 TTS。
    LaunchedEffect(playing, playNonce, script?.generatedAt) {
        if (!playing) return@LaunchedEffect
        val current = script ?: run { playing = false; return@LaunchedEffect }
        if (activeChapter !in current.chapters.indices) activeChapter = 0
        voiceNotice = null
        var fellBack = false
        for (i in activeChapter until current.chapters.size) {
            if (!isActive) break
            activeChapter = i
            val lines = current.chapters[i].dialogue()
            for (line in lines) {
                if (!isActive) break
                when (speaker.speak(line.text, line.speaker)) {
                    PodcastSpeakResult.CLOUD -> Unit
                    PodcastSpeakResult.LOCAL -> {
                        if (!fellBack) {
                            fellBack = true
                            voiceNotice = "云端 TTS 暂不可用，已自动回退到系统 TTS（男女声用音高区分）。文字稿已保留。"
                        }
                    }
                    PodcastSpeakResult.FAILED -> {
                        voiceNotice = "语音不可用。文字稿已完整保留，可在系统设置安装中文语音引擎后重试。"
                        playing = false
                        break
                    }
                }
            }
            if (!playing) break
        }
        if (playing) {
            playing = false
            activeChapter = 0
        }
    }

    Box(Modifier.fillMaxSize()) {
        LiquidGlassBackdrop(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize()) {
            GlassTopbar(
                title = "学习播客",
                subtitle = "当前对话与资料 · 一男一女双人播客",
                onBack = { speaker.stop(); onClose() },
                trailing = {
                    if (script != null) {
                        GlassPillButton(
                            text = if (state.generating) "生成中…" else "重写",
                            enabled = !state.generating,
                            onClick = { speaker.stop(); playing = false; vm.generate(initialTopic) }
                        )
                    }
                }
            )
            if (script == null) {
                PodcastLanding(
                    generating = state.generating,
                    progress = state.progress,
                    error = state.error,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onGenerate = { vm.generate(initialTopic) }
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        PodcastHeader(
                            script = script,
                            sourceLabel = state.sourceLabel,
                            playing = playing,
                            activeChapter = activeChapter,
                            generating = state.generating,
                            progress = state.progress,
                            voiceNotice = voiceNotice,
                            onTogglePlay = {
                                if (playing) {
                                    speaker.stop(); playing = false
                                } else {
                                    if (activeChapter !in script.chapters.indices) activeChapter = 0
                                    playNonce++
                                    playing = true
                                }
                            },
                            onRestart = {
                                speaker.stop(); activeChapter = 0; playNonce++; playing = true
                            },
                            onRegenerate = {
                                speaker.stop(); playing = false; vm.generate(initialTopic)
                            }
                        )
                    }
                    state.error?.let { message ->
                        item {
                            GlassNotice(
                                title = "生成失败",
                                text = message,
                                kind = InkToneKind.Warning,
                                actionText = "重试",
                                onAction = { vm.generate(initialTopic) }
                            )
                        }
                    }
                    itemsIndexed(script.chapters, key = { i, _ -> "${script.generatedAt}-$i" }) { index, chapter ->
                        PodcastChapterCard(
                            index = index,
                            chapter = chapter,
                            active = playing && index == activeChapter,
                            onClick = {
                                speaker.stop()
                                activeChapter = index
                                playNonce++
                                playing = true
                            }
                        )
                    }
                    item {
                        Text(
                            "AI 生成 · 同一对话与当前 space 资料 · 双人对谈 · 不替代教材原文",
                            fontSize = 10.5.sp, color = p.muted,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PodcastLanding(
    generating: Boolean, progress: String, error: String?,
    modifier: Modifier = Modifier, onGenerate: () -> Unit
) {
    val p = rememberGlassPalette()
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), strong = true, elevated = true) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InkKicker("AI 学习播客 · 双人对谈")
                Text(
                    "把这段对话，讲成一期播客",
                    fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black,
                    fontSize = 28.sp, lineHeight = 36.sp, color = p.text
                )
                Text(
                    "把当前对话的重点、所在 space 的待办与资料，编成 3–5 段一男一女对谈的学习播客。戴耳机听一遍，再去专注。",
                    fontSize = 13.5.sp, lineHeight = 22.sp, color = p.muted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassTag("当前对话", InkToneKind.Accent)
                    GlassTag("当前 space 资料", InkToneKind.Info)
                    GlassTag("一男一女对谈", InkToneKind.Success)
                }
                Spacer(Modifier.height(4.dp))
                if (generating) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = p.accent)
                        Text(progress.ifBlank { "正在生成播客…" }, fontSize = 13.sp, color = p.text)
                    }
                    Text("通常需要 20–90 秒；可以离开本页，生成会在后台继续。", fontSize = 11.sp, color = p.muted)
                } else {
                    GlassPrimaryButton(
                        text = if (error == null) "生成这期播客" else "重新生成",
                        onClick = onGenerate,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        if (error != null) {
            GlassNotice(title = "暂时没生成出来", text = error, kind = InkToneKind.Warning)
        }
        Text(
            "素材范围：本段 AI 对话 + 它所在 space（todospace / subjectspace / 知识库）的资料节选。\n语音优先云端 TTS（女声 / 男声），失败自动回退系统 TTS；文字稿也会完整保留。",
            fontSize = 11.5.sp, lineHeight = 19.sp, color = p.muted,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun PodcastHeader(
    script: PodcastScript,
    sourceLabel: String,
    playing: Boolean,
    activeChapter: Int,
    generating: Boolean,
    progress: String,
    voiceNotice: String?,
    onTogglePlay: () -> Unit,
    onRestart: () -> Unit,
    onRegenerate: () -> Unit
) {
    val p = rememberGlassPalette()
    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), strong = true, elevated = true) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InkKicker(if (script.isDialogue) "AI 学习播客 · 双人对谈" else "AI 学习播客", Modifier.weight(1f))
                GlassTag("约 ${script.estimatedMinutes} 分钟 · ${script.chapters.size} 段", InkToneKind.Neutral)
            }
            Text(
                script.title,
                fontFamily = FontFamily.Serif, fontWeight = FontWeight.Black,
                fontSize = 26.sp, lineHeight = 34.sp, color = p.text
            )
            if (script.summary.isNotBlank()) {
                Text(script.summary, fontSize = 13.5.sp, lineHeight = 22.sp, color = p.muted)
            }
            Text(
                (if (sourceLabel.isNotBlank()) "素材：$sourceLabel · " else "") + "${script.totalChars} 字文字稿",
                fontSize = 11.sp, color = p.muted
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassPrimaryButton(
                    text = if (playing) "⏸ 暂停" else if (activeChapter > 0) "▶ 继续播客" else "▶ 播放播客",
                    onClick = onTogglePlay,
                    modifier = Modifier.weight(1f)
                )
                if (activeChapter > 0 && !playing) GlassPillButton(text = "从头", onClick = onRestart)
                GlassPillButton(text = if (generating) "生成中…" else "重写", enabled = !generating, onClick = onRegenerate)
            }
            if (generating) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accent)
                    Text(progress.ifBlank { "正在重写播客…" }, fontSize = 12.sp, color = p.muted)
                }
            }
            voiceNotice?.let {
                Text(it, fontSize = 12.sp, lineHeight = 19.sp, color = p.accent)
            }
        }
    }
}

@Composable
private fun PodcastChapterCard(index: Int, chapter: PodcastChapter, active: Boolean, onClick: () -> Unit) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(22.dp)
    GlassSurface(
        modifier = Modifier.fillMaxWidth().clip(shape)
            .border(1.5.dp, if (active) p.accent else Color.Transparent, shape)
        , shape = shape, strong = active
    ) {
        Column(
            Modifier.fillMaxWidth().clickable(onClickLabel = "从这一段播放", onClick = onClick).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(26.dp).clip(CircleShape)
                        .background(if (active) p.accentTop else p.chipFill),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (active) "▶" else "${index + 1}",
                        fontSize = 11.sp, color = if (active) p.onAccent else p.muted, fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    chapter.title,
                    modifier = Modifier.weight(1f),
                    fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (active) InkKicker("正在播放")
            }
            if (chapter.lines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    chapter.dialogue().forEach { line ->
                        Row(verticalAlignment = Alignment.Top) {
                            Text(
                                text = line.speaker.hostName,
                                modifier = Modifier.width(44.dp),
                                fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                color = if (line.speaker == PodcastSpeakerRole.FEMALE) p.accent else p.text,
                                lineHeight = 24.sp
                            )
                            Text(
                                text = line.text,
                                modifier = Modifier.weight(1f),
                                fontSize = 14.sp, lineHeight = 24.sp,
                                color = if (active) p.text else p.text.copy(alpha = 0.86f)
                            )
                        }
                    }
                }
            } else {
                Text(
                    chapter.text,
                    fontSize = 14.sp, lineHeight = 24.sp, color = if (active) p.text else p.text.copy(alpha = 0.86f)
                )
            }
        }
    }
}

/** 0.4.6：把播客结果摘要写回原 AI 对话，让同一对话知道刚生成了什么。 */
private fun podcastChatSummary(script: PodcastScript): String {
    val chapters = script.chapters.joinToString("、") { it.title }.take(180)
    return buildString {
        append("已生成学习播客《").append(script.title).append("》\n")
        if (script.summary.isNotBlank()) append(script.summary).append("\n")
        append("双人对谈 · 约 ").append(script.estimatedMinutes).append(" 分钟 · ").append(script.chapters.size).append(" 段")
        if (chapters.isNotBlank()) append("：").append(chapters)
        append("。点回播客视图即可收听，文字稿已完整保留。")
    }
}
