package com.tomato.clock.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.ui.theme.LocalInkExtra
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 全局装饰件（2026-12-26 统一到液态玻璃）：
 * 组件名保留 Ink*（调用方零改动），实现改为 GlassChrome 的玻璃皮肤。
 * 语义色仍由 [InkTone] 下发；面板 / 细线 / 底栏走 GlassPalette。
 */

/** 语义色（明暗跟随 TomatoTheme）：对齐 design/inkwell/tokens.css 的几档。 */
object InkTone {
    val Accent: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.accent
    val AccentSoft: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.accentSoft
    val Success: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.success
    val SuccessSoft: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.successSoft
    val Warning: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.warning
    val WarningSoft: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.warningSoft
    val WarningFill: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.warningFill
    val Danger: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.danger
    val DangerSoft: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.dangerSoft
    val Info: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.info
    val InfoSoft: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.infoSoft
    val Highlight: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.highlight
    val MeterMid: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.meterMid
    val MeterPale: Color @Composable @ReadOnlyComposable get() = LocalInkExtra.current.meterPale
}

/** 顶栏：玻璃圆形返回 + 宋体标题 + 右侧动作。 */
@Composable
fun InkTopbar(
    title: String,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    GlassTopbar(title = title, onBack = onBack, trailing = trailing)
}

/** 报头（番茄钟页）：日期行 + 习刻报头 + 栏目导航，收进一层玻璃面板。 */
@Composable
fun InkMasthead(
    dateLine: String,
    subtitle: String,
    items: List<Pair<String, () -> Unit>>,
    currentIndex: Int = 0
) {
    val p = rememberGlassPalette()
    GlassSurface(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(dateLine, fontSize = 12.sp, color = p.muted)
                Text(subtitle, fontSize = 12.sp, color = p.muted)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "习刻",
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Black,
                    fontSize = 30.sp,
                    color = p.text
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .border(1.dp, p.accent.copy(alpha = 0.6f), RoundedCornerShape(50))
                        .padding(horizontal = 7.dp, vertical = 1.dp)
                ) {
                    Text("墨刻", fontSize = 10.sp, color = p.accent, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                Text("把时间刻在纸上", fontSize = 11.sp, color = p.muted, fontFamily = FontFamily.Serif)
            }
            GlassHairline()
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                items.forEachIndexed { i, (label, onClick) ->
                    Column(
                        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            fontSize = 15.sp,
                            fontWeight = if (i == currentIndex) FontWeight.Bold else FontWeight.Normal,
                            color = if (i == currentIndex) p.text else p.muted
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier.width(18.dp).height(2.dp)
                                .background(if (i == currentIndex) p.accent else Color.Transparent, RoundedCornerShape(50))
                        )
                    }
                }
            }
        }
    }
}

/** 底栏：玻璃面板。 */
@Composable
fun InkTabBar(currentRoute: String, onSelect: (String) -> Unit) {
    GlassTabBar(currentRoute = currentRoute, onSelect = onSelect)
}

/** 栏目名：朱砂小字 + 字距。 */
@Composable
fun InkKicker(text: String, modifier: Modifier = Modifier) = GlassKicker(text, modifier)

/** 栏目标题 + 右侧动作。 */
@Composable
fun InkSectionHead(title: String, trailing: (@Composable () -> Unit)? = null) =
    GlassSectionHead(title = title, trailing = trailing)

enum class InkToneKind { Neutral, Accent, Info, Warning, Success }

/** 小标签：玻璃胶囊。 */
@Composable
fun InkTag(text: String, kind: InkToneKind = InkToneKind.Neutral) = GlassTag(text = text, kind = kind)

/** 告知条：玻璃面板 + 左侧语义色条。 */
@Composable
fun InkNotice(
    title: String,
    text: String,
    kind: InkToneKind = InkToneKind.Info,
    actionText: String? = null,
    onAction: (() -> Unit)? = null
) {
    GlassNotice(
        text = text,
        title = title,
        kind = kind,
        actionText = actionText,
        onAction = onAction
    )
}

/** 分段控件：玻璃槽 + 选中朱砂渐变。 */
@Composable
fun InkSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    GlassSegmented(options = options, selected = selected, onSelect = onSelect)

/** 细线：半透明玻璃线。 */
@Composable
fun InkHairline(modifier: Modifier = Modifier) = GlassHairline(modifier)

/** 数据单元格：大字 + 小标签。 */
@Composable
fun InkStatCell(value: String, label: String, modifier: Modifier = Modifier, valueUnit: String = "") =
    GlassStatCell(value = value, label = label, modifier = modifier, valueUnit = valueUnit)
