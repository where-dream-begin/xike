package com.tomato.clock.ui.screens.lecture

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.lecture.LectureApproach
import com.tomato.clock.domain.lecture.LectureProblem
import com.tomato.clock.domain.lecture.LectureVerifyStatus
import com.tomato.clock.domain.lecture.MathPretty
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.GlassPalette

/**
 * 0.4.34：独立复算校验提示条。
 * 一致时低调展示；不一致时明确提醒「答案待核对」，避免自信地讲错。
 */
@Composable
internal fun LectureVerifyBanner(state: LectureUiState, p: GlassPalette) {
    val status = state.verifyStatus ?: return
    if (status == LectureVerifyStatus.UNKNOWN) return
    val mismatch = status == LectureVerifyStatus.MISMATCH
    val bg = if (mismatch) p.accent.copy(alpha = 0.12f) else p.chipFill
    val border = if (mismatch) p.accent.copy(alpha = 0.55f) else p.chipBorder
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (mismatch) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("答案待核对：独立复算与参考答案不一致", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.accent)
                if (state.verifyNote.isNotBlank()) {
                    Text(state.verifyNote, fontSize = 11.sp, lineHeight = 17.sp, color = p.text)
                }
                if (state.verifySecondAnswer.isNotBlank()) {
                    Text("复算结果：" + MathPretty.pretty(state.verifySecondAnswer), fontSize = 11.sp, lineHeight = 17.sp, color = p.muted)
                }
            }
        } else {
            Text("已独立复算校验：与参考答案一致", fontSize = 11.5.sp, color = p.muted, modifier = Modifier.weight(1f))
            GlassBadge("校验通过", InkToneKind.Accent)
        }
    }
}

/**
 * 0.4.36：解法思路卡片——展示主推解法，其余备选解法折叠可展开。
 */
@Composable
internal fun LectureApproachCard(problem: LectureProblem, p: GlassPalette) {
    val approaches = problem.approaches.filter { it.name.isNotBlank() || it.idea.isNotBlank() }
    if (approaches.isEmpty()) return
    val primary = approaches.first()
    val others = approaches.drop(1)
    var expanded by remember(problem.normalizedText) { mutableStateOf(false) }
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("解法思路", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.width(8.dp))
                GlassBadge("主推 · ${primary.name.ifBlank { "首选解法" }}", InkToneKind.Accent)
                Spacer(Modifier.weight(1f))
                if (others.isNotEmpty()) {
                    GlassPillButton(
                        text = if (expanded) "收起其他解法" else "其他解法（${others.size}）",
                        onClick = { expanded = !expanded }
                    )
                }
            }
            if (primary.idea.isNotBlank()) {
                Text(MathPretty.pretty(primary.idea), fontSize = 12.5.sp, lineHeight = 20.sp, color = p.text)
            }
            if (primary.keySteps.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    primary.keySteps.forEachIndexed { i, step ->
                        Row(verticalAlignment = Alignment.Top) {
                            Text("${i + 1}.", fontSize = 11.5.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(6.dp))
                            Text(MathPretty.pretty(step), fontSize = 12.sp, lineHeight = 19.sp, color = p.text)
                        }
                    }
                }
            }
            if (primary.caution.isNotBlank()) {
                Text("易错点：" + MathPretty.pretty(primary.caution), fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
            }
            if (expanded && others.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                others.forEachIndexed { idx, alt ->
                    ApproachBlock(title = "备选解法 ${idx + 1} · ${alt.name.ifBlank { "其他思路" }}", approach = alt, p = p)
                }
            }
        }
    }
}

@Composable
private fun ApproachBlock(title: String, approach: LectureApproach, p: GlassPalette) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(p.codeFill).padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
        if (approach.idea.isNotBlank()) {
            Text(MathPretty.pretty(approach.idea), fontSize = 12.sp, lineHeight = 19.sp, color = p.text)
        }
        if (approach.keySteps.isNotEmpty()) {
            Text(
                approach.keySteps.mapIndexed { i, s -> "${i + 1}. " + MathPretty.pretty(s) }.joinToString("\n"),
                fontSize = 11.5.sp, lineHeight = 19.sp, color = p.text
            )
        }
        if (approach.caution.isNotBlank()) {
            Text("易错点：" + MathPretty.pretty(approach.caution), fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted)
        }
    }
}
