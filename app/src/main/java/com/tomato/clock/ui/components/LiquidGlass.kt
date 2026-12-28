package com.tomato.clock.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.LocalInkExtra
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 液态玻璃：AI 对话的专属语言。半透明烟色 / 奶白面板 + 顶缘受光细线 + 低饱和暖光背景。
 * 不是通用皮肤——只有 AI 对话与 AI 建议卡使用，普通墨刻页面仍是纸与墨。
 */

/** 对话页底：在墨刻底色上叠三团低饱和暖光，让玻璃面板有可透的层次。 */
@Composable
fun LiquidGlassBackdrop(modifier: Modifier = Modifier) {
    val p = rememberGlassPalette()
    val base = MaterialTheme.colorScheme.background
    val drift by rememberInfiniteTransition(label = "glass-ambient").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glass-ambient-phase"
    )
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(color = base)
        val dx = (drift - 0.5f) * w * 0.06f
        fun glow(color: Color, center: Offset, radius: Float) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color, color.copy(alpha = 0f)),
                    center = center,
                    radius = radius
                ),
                center = center,
                radius = radius
            )
        }
        glow(p.glowA, Offset(w * 0.94f + dx, h * 0.04f), w * 0.74f)
        glow(p.glowB, Offset(-w * 0.06f - dx, h * 0.54f), w * 0.62f)
        glow(p.glowC, Offset(w * 0.88f + dx, h * 0.96f), w * 0.56f)
    }
}

/** 玻璃面板：shape 控制弧度；strong 用于输入舱 / 主要卡片，elevated 加一点悬浮阴影。 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    strong: Boolean = false,
    elevated: Boolean = false,
    /** true = 对话输入舱的折射玻璃：更暗更透，配合背后的模糊层使用 */
    refractive: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val p = rememberGlassPalette()
    val top = if (refractive) p.refractionTop else if (strong) p.strongTop else p.panelTop
    val bottom = if (refractive) p.refractionBottom else if (strong) p.strongBottom else p.panelBottom
    val shadow = if (elevated) Modifier.shadow(elevation = 14.dp, shape = shape, clip = false) else Modifier
    Box(
        modifier = modifier
            .then(shadow)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(top, bottom)), shape)
            .border(
                BorderStroke(1.dp, Brush.linearGradient(listOf(p.edgeTop, p.edgeBottom))),
                shape
            ),
        content = content
    )
}

@Composable
private fun toneFor(kind: InkToneKind, p: GlassPalette): Color {
    val extra = LocalInkExtra.current
    return when (kind) {
        InkToneKind.Accent -> extra.accent
        InkToneKind.Info -> extra.info
        InkToneKind.Warning -> extra.warning
        InkToneKind.Success -> extra.success
        InkToneKind.Neutral -> p.muted
    }
}

/** 玻璃小胶囊标签：语义色只做小面积点色，不铺亮底。 */
@Composable
fun GlassBadge(text: String, kind: InkToneKind = InkToneKind.Neutral, modifier: Modifier = Modifier) {
    val p = rememberGlassPalette()
    val tone = toneFor(kind, p)
    val shape = CircleShape
    val fill = when {
        kind == InkToneKind.Neutral -> p.chipFill
        p.isDark -> Color.Black.copy(alpha = 0.22f)
        else -> tone.copy(alpha = 0.10f)
    }
    val edge = if (kind == InkToneKind.Neutral) p.chipBorder else tone.copy(alpha = 0.30f)
    Row(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(1.dp, edge, shape)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(4.dp).background(tone, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(text = text, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = tone, letterSpacing = 0.4.sp)
    }
}

/** 玻璃胶囊按钮：@待办 / 命令 / 忽略 / 取消 / 重试 等次级操作。 */
@Composable
fun GlassPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    leadingGlyph: String? = null
) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(50)
    val fg = if (enabled) p.text else p.muted.copy(alpha = 0.55f)
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.6f)
            .clip(shape)
            .background(if (active) p.accent.copy(alpha = 0.16f) else p.chipFill)
            .border(1.dp, if (active) p.accent.copy(alpha = 0.42f) else p.chipBorder, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingGlyph != null) {
            Text(leadingGlyph, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = fg)
            Spacer(Modifier.width(5.dp))
        }
        Text(text = text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = fg)
    }
}

/** 主操作胶囊：暖朱砂渐变底 + 深墨字；高风险时换成主题 error，保证对比与警示。 */
@Composable
fun GlassPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false
) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(50)
    val top = if (danger) MaterialTheme.colorScheme.error else p.accentTop
    val bottom = if (danger) MaterialTheme.colorScheme.error else p.accentBottom
    val ink = if (danger) MaterialTheme.colorScheme.onError else p.onAccent
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.42f)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(top, bottom)), shape)
            .border(1.dp, Color.White.copy(alpha = if (danger) 0.10f else 0.22f), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ink)
    }
}

/** 对话内告知条：左侧色条 + 小标题，行动收成右侧小胶囊，不再用整块亮色告知。 */
@Composable
fun GlassNotice(
    text: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    kind: InkToneKind = InkToneKind.Info,
    actionText: String? = null,
    onAction: (() -> Unit)? = null
) {
    val p = rememberGlassPalette()
    val tone = toneFor(kind, p)
    GlassSurface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(3.dp).height(30.dp).clip(CircleShape).background(tone))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                if (title != null) {
                    Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = tone, letterSpacing = 0.8.sp)
                    Spacer(Modifier.height(2.dp))
                }
                Text(text, fontSize = 13.sp, lineHeight = 20.sp, color = p.text)
            }
            if (actionText != null && onAction != null) {
                Spacer(Modifier.width(8.dp))
                GlassPillButton(text = actionText, onClick = onAction, active = true)
            }
        }
    }
}
