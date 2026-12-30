package com.tomato.clock.ui.screens.lecture

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.lecture.GraphFacts
import com.tomato.clock.domain.lecture.GraphFactsAnalyzer
import com.tomato.clock.domain.lecture.LectureParam
import com.tomato.clock.domain.lecture.LectureStep
import com.tomato.clock.domain.lecture.MathExpression
import com.tomato.clock.domain.lecture.MathPretty
import com.tomato.clock.domain.lecture.fmtNumber
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlin.math.abs
import kotlin.math.max

/**
 * 0.4.0 函数题画布：滑块 → 立即重算表达式 → 重画曲线 → 数据卡片同步刷新。
 * 拖动 a 让判别式由正变负时，x 轴交点会当场消失、卡片从「2 个交点」变成「无交点」。
 */
@Composable
fun LectureGraphCard(step: LectureStep, progress: Float, modifier: Modifier = Modifier) {
    val p = rememberGlassPalette()
    val params = step.params
    // 0.4.65：模型输出重复参数名时只保留首个滑块，避免两个滑块绑同一个值联动跳变
    val shownParams = remember(step) { params.distinctBy { it.name } }
    var values by remember(step) { mutableStateOf(params.associate { it.name to it.value }) }
    val expr = remember(step, values) { MathExpression.substitute(step.visual.expression, values) }
    val facts = remember(expr) { GraphFactsAnalyzer.analyze(expr) }
    val visual = remember(step, expr) {
        val range = if (params.isEmpty()) null
        else GraphFactsAnalyzer.yRange(expr, step.visual.xMin, step.visual.xMax)
        if (range == null) step.visual.copy(expression = expr)
        else {
            val pad = max((range.second - range.first) * 0.18, 0.5)
            step.visual.copy(expression = expr, yMin = range.first - pad, yMax = range.second + pad)
        }
    }

    Column(modifier.fillMaxWidth()) {
        LectureVisualCanvas(visual = visual, progress = progress, modifier = Modifier.fillMaxWidth())
        if (shownParams.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            shownParams.forEach { param ->
                val v = values[param.name] ?: param.value
                GlassParamSlider(
                    param = param, value = v,
                    onChange = { nv -> values = values + (param.name to nv) },
                    p = p
                )
            }
        }
        if (facts != null) {
            Spacer(Modifier.height(8.dp))
            FactsRow(facts, p)
            Spacer(Modifier.height(5.dp))
            Text(
                MathPretty.pretty("拖动滑块看图像怎么变 · " + facts.openingText),
                fontSize = 10.sp, color = p.muted
            )
        }
    }
}

@Composable
private fun GlassParamSlider(param: LectureParam, value: Double, onChange: (Double) -> Unit, p: GlassPalette) {
    val span = (param.max - param.min).coerceAtLeast(1e-6)
    val frac = ((value - param.min) / span).toFloat().coerceIn(0f, 1f)
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            param.name, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
            fontSize = 15.sp, color = p.accent, modifier = Modifier.width(22.dp)
        )
        Box(
            Modifier.weight(1f).height(28.dp)
                .pointerInput(param) {
                    // 0.4.65：横向拖动调参、单击（未拖动）跳到点击位置；纵向拖动不消费事件，
                    // 让父级列表正常滚动——此前 drag 消费全方向手势，手指落在滑块上页面就滚不动
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var horizontal = false
                        val slop = viewConfiguration.touchSlop
                        var last = down.position
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (!horizontal) {
                                    onChange(param.snap(param.min + span * (change.position.x / size.width)))
                                }
                                break
                            }
                            val pos = change.position
                            val dx = pos.x - last.x
                            val dy = pos.y - last.y
                            last = pos
                            if (!horizontal) {
                                if (abs(dx) > slop && abs(dx) >= abs(dy)) {
                                    horizontal = true
                                    onChange(param.snap(param.min + span * (pos.x / size.width)))
                                    change.consume()
                                }
                            } else {
                                onChange(param.snap(param.min + span * (pos.x / size.width)))
                                change.consume()
                            }
                        }
                    }
                }
        ) {
            Canvas(Modifier.fillMaxWidth().height(28.dp)) {
                val cy = size.height / 2f
                val h = 5.dp.toPx()
                drawRoundRect(
                    color = p.chipFill,
                    topLeft = Offset(0f, cy - h / 2),
                    size = Size(size.width, h),
                    cornerRadius = CornerRadius(h / 2, h / 2)
                )
                drawRoundRect(
                    color = p.accent,
                    topLeft = Offset(0f, cy - h / 2),
                    size = Size(size.width * frac, h),
                    cornerRadius = CornerRadius(h / 2, h / 2)
                )
                val tx = size.width * frac
                drawCircle(p.scrim.copy(alpha = 0.9f), radius = 9.dp.toPx(), center = Offset(tx, cy))
                drawCircle(p.accent, radius = 6.dp.toPx(), center = Offset(tx, cy))
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            param.name + " = " + fmtNumber(value),
            fontSize = 11.5.sp, color = p.text, modifier = Modifier.width(66.dp)
        )
    }
}

@Composable
private fun FactsRow(facts: GraphFacts, p: GlassPalette) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FactCell("顶点", facts.vertexText, p, Modifier.weight(1f))
        FactCell("对称轴", facts.axisText, p, Modifier.weight(1f))
        FactCell("Δ", facts.deltaText, p, Modifier.weight(0.8f))
        FactCell("与 x 轴", facts.rootText, p, Modifier.weight(1.3f))
    }
}

@Composable
private fun FactCell(title: String, value: String, p: GlassPalette, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).background(p.codeFill).padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(title, fontSize = 9.sp, color = p.muted)
        Spacer(Modifier.height(2.dp))
        Text(MathPretty.pretty(value), fontSize = 11.5.sp, color = p.text, fontWeight = FontWeight.SemiBold)
    }
}
