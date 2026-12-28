package com.tomato.clock.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 液态玻璃统一装饰件（2026-12-26 UI 统一）。
 *
 * 全应用统一到「暖光 + 烟色玻璃」一套语言：顶栏 / 栏目头 / 标签 / 细线 / 分段 / 底栏 / 数据格。
 * 页面根节点用 [GlassScreen] 铺环境光，所有面板用 GlassSurface；不再有纸面 3dp 黑规线。
 */

/** 页面根：铺液态玻璃环境光，内容叠在上面。 */
@Composable
fun GlassScreen(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier = modifier.fillMaxSize()) {
        LiquidGlassBackdrop(Modifier.matchParentSize())
        content()
    }
}

/** 玻璃顶栏：圆形返回键 + 宋体标题 + 右侧动作；不再有底部黑规线。 */
@Composable
fun GlassTopbar(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val p = rememberGlassPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 14.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(p.chipFill)
                    .border(1.dp, p.chipBorder, CircleShape)
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = p.text,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.width(11.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                color = p.text
            )
            if (subtitle != null) {
                Spacer(Modifier.height(1.dp))
                Text(text = subtitle, fontSize = 11.sp, color = p.muted, letterSpacing = 0.5.sp)
            }
        }
        if (trailing != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = trailing)
        }
    }
}

/** 栏目名：朱砂小字 + 字距。 */
@Composable
fun GlassKicker(text: String, modifier: Modifier = Modifier) {
    val p = rememberGlassPalette()
    Text(
        text = text,
        modifier = modifier,
        fontSize = 12.sp,
        letterSpacing = 1.4.sp,
        color = p.accent,
        fontWeight = FontWeight.SemiBold
    )
}

/** 栏目标题 + 可选右侧动作 + 一条玻璃细线。 */
@Composable
fun GlassSectionHead(title: String, trailing: (@Composable () -> Unit)? = null) {
    val p = rememberGlassPalette()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            color = p.text,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) trailing()
    }
    Spacer(Modifier.height(6.dp))
    GlassHairline()
}

/** 玻璃细线：半透明，替代纸面黑规线。 */
@Composable
fun GlassHairline(modifier: Modifier = Modifier) {
    val p = rememberGlassPalette()
    Box(modifier.fillMaxWidth().height(1.dp).background(p.chipBorder.copy(alpha = 0.55f)))
}

/** 玻璃小标签：胶囊 + 语义色文字，语义色只点色不铺亮底。 */
@Composable
fun GlassTag(text: String, kind: InkToneKind = InkToneKind.Neutral, modifier: Modifier = Modifier) {
    val p = rememberGlassPalette()
    val tone = when (kind) {
        InkToneKind.Accent -> p.accent
        InkToneKind.Info -> InkTone.Info
        InkToneKind.Warning -> InkTone.Warning
        InkToneKind.Success -> InkTone.Success
        InkToneKind.Neutral -> p.muted
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (kind == InkToneKind.Neutral) p.chipFill else tone.copy(alpha = if (p.isDark) 0.20f else 0.11f))
            .border(1.dp, if (kind == InkToneKind.Neutral) p.chipBorder else tone.copy(alpha = 0.30f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(text = text, fontSize = 11.sp, color = tone, fontWeight = FontWeight.SemiBold)
    }
}

/** 玻璃分段控件：整体一条玻璃槽，选中项朱砂渐变。 */
@Composable
fun GlassSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val p = rememberGlassPalette()
    GlassSurface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { index, label ->
                val isSelected = index == selected
                val shape = RoundedCornerShape(18.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .then(
                            if (isSelected) Modifier.background(
                                Brush.verticalGradient(listOf(p.accentTop, p.accentBottom)), shape
                            ) else Modifier
                        )
                        .clickable(role = Role.Tab) { onSelect(index) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) p.onAccent else p.muted,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** 玻璃数据格：大字 + 小标签（宋体大数）。 */
@Composable
fun GlassStatCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueUnit: String = "",
    center: Boolean = false
) {
    val p = rememberGlassPalette()
    Column(
        modifier = modifier,
        horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                color = p.text
            )
            if (valueUnit.isNotBlank()) {
                Text(valueUnit, fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(start = 3.dp, bottom = 4.dp))
            }
        }
        Text(label, fontSize = 11.sp, color = p.muted)
    }
}

/** 玻璃底栏：半透明面板 + 顶缘细线 + 选中朱砂指示条。 */
@Composable
fun GlassTabBar(currentRoute: String, onSelect: (String) -> Unit) {
    val p = rememberGlassPalette()
    val tabs = listOf(
        Triple("pomodoro", "番茄钟", Icons.Outlined.Timer),
        Triple("todos", "待办", Icons.Outlined.Checklist),
        Triple("sleep", "健康", Icons.Outlined.MonitorHeart),
        Triple("dashboard", "看板", Icons.Outlined.BarChart),
        Triple("butler", "智能管家", Icons.Outlined.AutoAwesome),
        Triple("goals", "目标", Icons.Outlined.Flag),
    )
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(p.panelTop, p.panelBottom)))
            .navigationBarsPadding()
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.edgeTop))
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { (route, label, icon) ->
                val selected = currentRoute == route
                Column(
                    modifier = Modifier.weight(1f).clickable { onSelect(route) }.padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (selected) p.accent else p.muted,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) p.text else p.muted
                    )
                    Spacer(Modifier.height(2.dp))
                    Box(
                        Modifier
                            .width(14.dp)
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(if (selected) p.accent else Color.Transparent)
                    )
                }
            }
        }
    }
}

/** 玻璃主按钮（复用胶囊主操作），供未引入 GlassPrimaryButton 的旧页面无缝替换 M3 Button。 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    GlassPrimaryButton(text = text, onClick = onClick, modifier = modifier, enabled = enabled)
}

/** 玻璃次按钮（复用胶囊按钮）。 */
@Composable
fun GlassOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    GlassPillButton(text = text, onClick = onClick, modifier = modifier, enabled = enabled)
}

/** 玻璃卡片容器：统一 24dp 弧度的半透明面板。 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    strong: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    GlassSurface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), strong = strong, content = content)
}

/** 玻璃色调取用：页面里需要裸色时统一走这里，不再直接用 MaterialTheme 纸面色。 */
@Composable
fun glassPalette(): GlassPalette = rememberGlassPalette()
