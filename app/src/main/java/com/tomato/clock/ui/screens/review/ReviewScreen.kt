package com.tomato.clock.ui.screens.review

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tomato.clock.data.db.ReviewCardEntity
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.fsrs.FsrsScheduler
import com.tomato.clock.domain.fsrs.ReviewViewModel
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.InkMarkdownText
import com.tomato.clock.ui.components.InkTone
import com.tomato.clock.ui.theme.rememberGlassPalette

/** 013 复习页：到期卡（dueAt 升序 ≤20/轮）→ 翻面 → 四评分 → FSRS 排程落库；正反面支持 Markdown/公式 */
@Composable
fun ReviewScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val vm: ReviewViewModel = viewModel {
        ReviewViewModel(
            cardRepository = container.studyContainer.reviewCardRepository,
            logRepository = container.studyContainer.reviewLogRepository,
            now = { System.currentTimeMillis() }
        )
    }
    val card by vm.currentCard.collectAsState()
    val allCards by vm.dueCards.collectAsState()
    var showEditor by remember { mutableStateOf(false) }
    var flipped by remember { mutableStateOf(false) }
    val p = rememberGlassPalette()

    LaunchedEffect(Unit) { vm.startSession() }
    // 换卡（评分推进/清空）后回到正面
    LaunchedEffect(card?.id) { flipped = false }

    val dueCount = allCards.count { it.dueAt <= System.currentTimeMillis() }

    Column(modifier = Modifier.fillMaxSize()) {
        GlassTopbar(
            title = "巩固复习",
            subtitle = "剩余 $dueCount 张到期卡片",
            onBack = onClose,
            trailing = { GlassPillButton(text = "返回", onClick = onClose) }
        )
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val current = card
            if (current == null) {
                Spacer(Modifier.weight(1f))
                GlassSurface(shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("今日无到期卡片", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = p.text)
                        Spacer(Modifier.padding(2.dp))
                        Text("完成待办后可以把要点做成卡片，到期后会出现在这里。", fontSize = 13.sp, lineHeight = 21.sp, color = p.muted, textAlign = TextAlign.Center)
                    }
                }
                Spacer(Modifier.padding(2.dp))
                GlassPillButton(text = "新建卡片", onClick = { showEditor = true }, leadingGlyph = "＋")
                Spacer(Modifier.weight(1f))
            } else {
                Spacer(Modifier.padding(2.dp))
                GlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .clickable { flipped = !flipped },
                    shape = RoundedCornerShape(26.dp), strong = true, elevated = true
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (current.subject.isNotBlank()) {
                            Text(current.subject, fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                        }
                        InkMarkdownText(
                            text = if (flipped) current.back else current.front,
                            p = p,
                            color = p.text,
                            baseSize = if (flipped) 18.sp else 22.sp,
                            lineHeight = if (flipped) 28.sp else 34.sp
                        )
                        Text(
                            text = if (flipped) "背面 · 再点一次看正面" else "正面 · 点击翻面",
                            fontSize = 12.sp,
                            color = p.muted
                        )
                    }
                }

                if (flipped) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        RatingButton("Again", current, 1, MaterialTheme.colorScheme.error, { vm.rate(1) }, Modifier.weight(1f))
                        RatingButton("Hard", current, 2, InkTone.Warning, { vm.rate(2) }, Modifier.weight(1f))
                        RatingButton("Good", current, 3, InkTone.Accent, { vm.rate(3) }, Modifier.weight(1f))
                        RatingButton("Easy", current, 4, InkTone.Success, { vm.rate(4) }, Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.weight(1f))
                GlassPillButton(text = "新建卡片", onClick = { showEditor = true })
            }
        }
    }

    if (showEditor) {
        CardEditorDialog(
            onSave = { s, f, b ->
                vm.addCard(subject = s, front = f, back = b)
                showEditor = false
            },
            onDismiss = { showEditor = false }
        )
    }
}

/** 四评分按钮：玻璃胶囊 + 语义色描边，标签含 FSRS 试算间隔预览（只读，不改库） */
@Composable
private fun RatingButton(
    label: String,
    card: ReviewCardEntity,
    rating: Int,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = rememberGlassPalette()
    val preview = remember(card.id, card.stability, card.difficulty, card.phase, rating) {
        FsrsScheduler.schedule(
            rating = rating, stability = card.stability, difficulty = card.difficulty,
            lastReviewAt = card.lastReviewAt, reviewCount = card.reviewCount,
            phase = card.phase, nowMillis = System.currentTimeMillis()
        ).intervalDays
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(color.copy(alpha = if (p.isDark) 0.22f else 0.12f))
            .border(1.dp, color.copy(alpha = 0.38f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color)
            Text("${preview}天后", fontSize = 10.sp, color = p.muted)
        }
    }
}
