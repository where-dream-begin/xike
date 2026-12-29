package com.tomato.clock.ui.screens.lecture

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.lecture.LectureBar
import com.tomato.clock.domain.lecture.LectureMarker
import com.tomato.clock.domain.lecture.LecturePoint
import com.tomato.clock.domain.lecture.LectureVisual
import com.tomato.clock.domain.lecture.MathExpression
import com.tomato.clock.domain.lecture.MathPretty
import com.tomato.clock.ui.components.InkMarkdownText
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 该视觉是否可由 Canvas 渲染；false 时播放器退回「手写板书」演出 */
internal fun canRenderLectureVisual(v: LectureVisual): Boolean = when (v.type.lowercase()) {
    "graph" -> v.expression.isNotBlank() && v.xMin.isFinite() && v.xMax.isFinite() && v.xMax > v.xMin
    "number_line" -> v.xMin.isFinite() && v.xMax.isFinite() && v.xMax > v.xMin
    "geometry" -> v.points.isNotEmpty()
    "bars" -> v.bars.isNotEmpty()
    else -> false
}

/**
 * 0.3.0 数学动画画布：函数图像 / 数轴 / 几何 / 条形图 + 板书书写兜底。
 * [progress] 0→1 决定绘制进度，由播放器的时间轴驱动并与 TTS 同步。
 */
@Composable
fun LectureVisualCanvas(
    visual: LectureVisual,
    progress: Float,
    modifier: Modifier = Modifier,
    fallbackBoard: String = ""
) {
    val p = rememberGlassPalette()
    val prog = easeOutCubic(progress.coerceIn(0f, 1f))
    val kind = visual.type.lowercase()
    if (!canRenderLectureVisual(visual)) {
        Column(modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = 112.dp)
                    .clip(RoundedCornerShape(16.dp)).background(p.codeFill).padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().drawWithContent {
                        val edge = size.width * prog.coerceIn(0.08f, 1f)
                        clipRect(right = edge) { this@drawWithContent.drawContent() }
                        // 0.4.28：板书书写进度线（笔尖处一条渐隐竖线），让「正在写」更有动感
                        if (prog < 0.999f) {
                            drawLine(
                                color = p.accent.copy(alpha = 0.55f),
                                start = Offset(edge, 4.dp.toPx()),
                                end = Offset(edge, size.height - 4.dp.toPx()),
                                strokeWidth = 1.6.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            drawCircle(p.accent.copy(alpha = 0.22f), radius = 6.dp.toPx(), center = Offset(edge, size.height * 0.5f))
                        }
                    }
                ) {
                    InkMarkdownText(
                        text = fallbackBoard.ifBlank { visual.caption.ifBlank { "边讲边写…" } },
                        p = p, baseSize = 14.sp, lineHeight = 23.sp
                    )
                }
            }
            if (visual.caption.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                VisualCaption(visual.caption, p)
            }
        }
        return
    }

    Column(modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier.fillMaxWidth().height(208.dp)
                .clip(RoundedCornerShape(16.dp)).background(p.codeFill)
        ) {
            Canvas(Modifier.fillMaxWidth().height(208.dp)) {
                when (kind) {
                    "graph" -> drawLectureGraph(visual, prog, p)
                    "number_line" -> drawLectureNumberLine(visual, prog, p)
                    "geometry" -> drawLectureGeometry(visual, prog, p)
                    "bars" -> drawLectureBars(visual, prog, p)
                }
            }
        }
        if (visual.caption.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            VisualCaption(visual.caption, p)
        }
    }
}

@Composable
private fun VisualCaption(text: String, p: GlassPalette) {
    Text(text = "✦ " + MathPretty.pretty(text), fontSize = 11.sp, lineHeight = 17.sp, color = p.muted, maxLines = 2)
}

private fun DrawScope.drawCanvasLabel(
    text: String, x: Float, y: Float, color: Color,
    fontSizeSp: Float = 10.5f, align: Paint.Align = Paint.Align.LEFT, bold: Boolean = false,
    pillBackground: Color? = null
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        textSize = fontSizeSp.sp.toPx()
        textAlign = align
        typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
    }
    if (pillBackground != null) {
        val tw = paint.measureText(text)
        val fs = fontSizeSp.sp.toPx()
        val padH = 5.dp.toPx(); val padV = 3.dp.toPx()
        val left = when (align) {
            Paint.Align.LEFT -> x
            Paint.Align.RIGHT -> x - tw
            else -> x - tw / 2f
        } - padH
        drawRoundRect(
            color = pillBackground,
            topLeft = Offset(left, y - fs * 1.02f - padV),
            size = Size(tw + padH * 2, fs * 1.32f + padV * 2),
            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
        )
    }
    drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)
}

private fun formatNum(v: Double): String {
    if (!v.isFinite()) return ""
    val r = (v * 100.0).roundToInt() / 100.0
    return if (abs(r - r.roundToInt()) < 0.0001) r.roundToInt().toString() else r.toString()
}

/** 函数图像：坐标轴 + 采样曲线（按 progress 从左向右画出）+ 关键点 */
private fun DrawScope.drawLectureGraph(v: LectureVisual, progress: Float, p: GlassPalette) {
    val w = size.width; val h = size.height
    val padL = 26.dp.toPx(); val padR = 14.dp.toPx(); val padT = 14.dp.toPx(); val padB = 26.dp.toPx()
    val left = padL; val right = w - padR; val top = padT; val bottom = h - padB
    if (right - left < 20f || bottom - top < 20f) return
    val xMin = v.xMin; val xMax = v.xMax
    val samples = 160
    val ys = DoubleArray(samples + 1) { i ->
        val x = xMin + (xMax - xMin) * i / samples
        MathExpression.evaluate(v.expression, x)?.takeIf { it.isFinite() } ?: Double.NaN
    }
    val finite = ys.filter { !it.isNaN() }
    if (finite.isEmpty()) return
    var dataMin = finite.minOrNull() ?: -1.0
    var dataMax = finite.maxOrNull() ?: 1.0
    if (dataMax - dataMin < 1e-6) { dataMin -= 1.0; dataMax += 1.0 }
    val padY = (dataMax - dataMin) * 0.12
    val yMin = (v.yMin?.takeIf { it.isFinite() } ?: (dataMin - padY))
    val yMax = (v.yMax?.takeIf { it.isFinite() } ?: (dataMax + padY)).let { if (it <= yMin) yMin + 1.0 else it }
    fun px(x: Double): Float = left + ((x - xMin) / (xMax - xMin) * (right - left)).toFloat()
    fun py(y: Double): Float = bottom - ((y - yMin) / (yMax - yMin) * (bottom - top)).toFloat()
    val grid = p.muted.copy(alpha = 0.14f)
    for (i in 1..3) {
        val gx = left + (right - left) * i / 4f
        val gy = top + (bottom - top) * i / 4f
        drawLine(grid, Offset(gx, top), Offset(gx, bottom), 1.dp.toPx())
        drawLine(grid, Offset(left, gy), Offset(right, gy), 1.dp.toPx())
    }
    // 坐标轴（0 在范围内时画真实轴，否则贴边）
    val x0 = if (0.0 in xMin..xMax) px(0.0) else left
    val y0 = if (0.0 in yMin..yMax) py(0.0) else bottom
    val axis = p.muted.copy(alpha = 0.6f)
    drawLine(axis, Offset(left, y0), Offset(right, y0), 1.2.dp.toPx())
    drawLine(axis, Offset(x0, top), Offset(x0, bottom), 1.2.dp.toPx())
    drawCanvasLabel("x", right - 2.dp.toPx(), y0 + 15.dp.toPx(), p.muted, 10f, Paint.Align.RIGHT)
    drawCanvasLabel("y", x0 + 5.dp.toPx(), top + 11.dp.toPx(), p.muted, 10f)
    drawCanvasLabel(formatNum(xMin), left, h - 6.dp.toPx(), p.muted, 9.5f)
    drawCanvasLabel(formatNum(xMax), right, h - 6.dp.toPx(), p.muted, 9.5f, Paint.Align.RIGHT)

    val maxIndex = (samples * progress).toInt().coerceIn(1, samples)
    // 0.4.31：先画一条淡色完整曲线（未开讲也显示图形，不再出现"只有坐标轴没有曲线"）
    val fullPath = Path()
    var fullStarted = false
    for (i in 0..samples) {
        val yv = ys[i]
        if (yv.isNaN()) { fullStarted = false; continue }
        val yClamped = yv.coerceIn(yMin - (yMax - yMin), yMax + (yMax - yMin))
        val xPx = px(xMin + (xMax - xMin) * i / samples)
        val yPx = py(yClamped).coerceIn(top - 6.dp.toPx(), bottom + 6.dp.toPx())
        if (!fullStarted) { fullPath.moveTo(xPx, yPx); fullStarted = true } else fullPath.lineTo(xPx, yPx)
    }
    val previewing = progress <= 0.001f
    clipRect(left = left - 3.dp.toPx(), top = top - 3.dp.toPx(), right = right + 3.dp.toPx(), bottom = bottom + 3.dp.toPx()) {
        drawPath(
            fullPath,
            if (previewing) p.accent.copy(alpha = 0.9f) else p.accent.copy(alpha = 0.32f),
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
        )
    }

    val path = Path()
    var started = false
    for (i in 0..maxIndex) {
        val yv = ys[i]
        if (yv.isNaN()) { started = false; continue }
        val yClamped = yv.coerceIn(yMin - (yMax - yMin), yMax + (yMax - yMin))
        val xPx = px(xMin + (xMax - xMin) * i / samples)
        val yPx = py(yClamped).coerceIn(top - 6.dp.toPx(), bottom + 6.dp.toPx())
        if (!started) { path.moveTo(xPx, yPx); started = true } else path.lineTo(xPx, yPx)
    }
    clipRect(left = left - 3.dp.toPx(), top = top - 3.dp.toPx(), right = right + 3.dp.toPx(), bottom = bottom + 3.dp.toPx()) {
        if (!previewing) {
            // 0.4.28：先画一层柔和光晕再描主线，曲线更有「发光的粉笔线」质感
            drawPath(path, p.accent.copy(alpha = 0.16f), style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round))
            drawPath(path, p.accent, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round))
        }
        // 当前描点
        val lastY = ys[maxIndex]
        if (!lastY.isNaN() && !previewing) {
            val cx = px(xMin + (xMax - xMin) * maxIndex / samples)
            val cy = py(lastY.coerceIn(yMin, yMax))
            val tip = Offset(cx, cy)
            drawCircle(p.accent.copy(alpha = 0.20f), radius = 12.dp.toPx(), center = tip)
            drawCircle(p.accent.copy(alpha = 0.85f), radius = 4.dp.toPx(), center = tip)
            drawCircle(p.codeFill, radius = 1.6.dp.toPx(), center = tip)
        }
    }
    // 关键点（未开讲预览时全部显示；播放中后半段逐渐出现，避免一开始就参考答案）
    v.markers.forEachIndexed { idx, m ->
        val appearAt = 0.42f + idx * 0.07f
        if (!previewing && progress < appearAt) return@forEachIndexed
        if (!m.x.isFinite()) return@forEachIndexed
        val xv = m.x; if (xv !in xMin..xMax) return@forEachIndexed
        val yv = m.y ?: MathExpression.evaluate(v.expression, xv) ?: return@forEachIndexed
        if (!yv.isFinite() || yv !in yMin..yMax) return@forEachIndexed
        val cx = px(xv); val cy = py(yv)
        val alpha = if (previewing) 0.9f else ((progress - appearAt) / 0.12f).coerceIn(0f, 1f)
        drawCircle(p.text.copy(alpha = 0.9f * alpha), radius = 4.5.dp.toPx(), center = Offset(cx, cy))
        drawCircle(p.accent.copy(alpha = alpha), radius = 2.5.dp.toPx(), center = Offset(cx, cy))
        if (m.label.isNotBlank()) {
            val rightSide = cx > (left + right) / 2f
            val ly = if (cy - 11.dp.toPx() < top + 12.dp.toPx()) cy + 17.dp.toPx() else cy - 11.dp.toPx()
            drawCanvasLabel(MathPretty.pretty(m.label), cx + if (rightSide) -5.dp.toPx() else 5.dp.toPx(), ly,
                p.text.copy(alpha = alpha), 10f, if (rightSide) Paint.Align.RIGHT else Paint.Align.LEFT, true,
                pillBackground = p.scrim.copy(alpha = 0.62f * alpha))
        }
    }
}

/** 数轴：区间高亮 + 关键点 */
private fun DrawScope.drawLectureNumberLine(v: LectureVisual, progress: Float, p: GlassPalette) {
    val w = size.width; val h = size.height
    val left = 24.dp.toPx(); val right = w - 20.dp.toPx(); val cy = h * 0.56f
    if (right - left < 20f) return
    val xMin = v.xMin; val xMax = v.xMax
    fun px(x: Double): Float = left + ((x - xMin) / (xMax - xMin) * (right - left)).toFloat()
    val axis = p.muted.copy(alpha = 0.55f)
    drawLine(axis, Offset(left, cy), Offset(right, cy), 1.5.dp.toPx(), cap = StrokeCap.Round)
    // 右箭头
    val ah = 5.dp.toPx()
    drawLine(axis, Offset(right - ah, cy - ah), Offset(right, cy), 1.5.dp.toPx(), cap = StrokeCap.Round)
    drawLine(axis, Offset(right - ah, cy + ah), Offset(right, cy), 1.5.dp.toPx(), cap = StrokeCap.Round)
    // 区间高亮条
    v.ranges.forEachIndexed { i, r ->
        if (!r.from.isFinite() || !r.to.isFinite()) return@forEachIndexed
        val a = max(xMin, min(r.from, r.to)); val b = min(xMax, max(r.from, r.to))
        if (b <= a) return@forEachIndexed
        val sx = px(a); val ex = px(b)
        val end = sx + (ex - sx) * progress
        val barH = 10.dp.toPx()
        val barTop = cy - 18.dp.toPx() - (i % 2) * 14.dp.toPx()
        val color = if (i % 2 == 0) p.accent else Color(0xFF7FAE96)
        drawRoundRect(color = color.copy(alpha = 0.45f), topLeft = Offset(sx, barTop),
            size = Size(max(1f, end - sx), barH), cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()))
        if (r.label.isNotBlank() && progress > 0.25f && (ex - sx) > 28.dp.toPx()) {
            drawCanvasLabel(r.label, (sx + ex) / 2f, barTop - 4.dp.toPx(), p.muted, 10f, Paint.Align.CENTER)
        }
    }
    // 点
    v.markers.forEachIndexed { i, m ->
        if (!m.x.isFinite() || m.x !in xMin..xMax) return@forEachIndexed
        val appear = 0.34f + i * 0.08f
        if (progress < appear) return@forEachIndexed
        val x = px(m.x)
        drawLine(p.text.copy(alpha = 0.75f), Offset(x, cy - 5.dp.toPx()), Offset(x, cy + 5.dp.toPx()), 1.5.dp.toPx())
        drawCircle(p.accent, radius = 4.5.dp.toPx(), center = Offset(x, cy))
        drawCircle(p.codeFill, radius = 1.7.dp.toPx(), center = Offset(x, cy))
        if (m.label.isNotBlank()) {
            val ly = cy + 26.dp.toPx()
            val align = when { x < left + 16.dp.toPx() -> Paint.Align.LEFT; x > right - 16.dp.toPx() -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
            drawCanvasLabel(m.label, x, ly, p.text, 10.5f, align, true, pillBackground = p.scrim.copy(alpha = 0.62f))
        }
    }
    drawCanvasLabel(formatNum(xMin), left, h - 5.dp.toPx(), p.muted, 9f)
    drawCanvasLabel(formatNum(xMax), right, h - 5.dp.toPx(), p.muted, 9f, Paint.Align.RIGHT)
}

/** 几何：点 + 线段，按 progress 依次画出 */
private fun DrawScope.drawLectureGeometry(v: LectureVisual, progress: Float, p: GlassPalette) {
    val w = size.width; val h = size.height
    val left = 22.dp.toPx(); val right = w - 18.dp.toPx(); val top = 16.dp.toPx(); val bottom = h - 16.dp.toPx()
    val xs = v.points.map { it.x }; val ys = v.points.map { it.y }
    val minX = xs.minOrNull() ?: 0.0; val maxX = xs.maxOrNull() ?: 1.0
    val minY = ys.minOrNull() ?: 0.0; val maxY = ys.maxOrNull() ?: 1.0
    val spanX = max(1e-6, maxX - minX); val spanY = max(1e-6, maxY - minY)
    val scale = min((right - left) / spanX.toFloat(), (bottom - top) / spanY.toFloat())
    val ox = (left + right) / 2f; val oy = (top + bottom) / 2f
    val mx = (minX + maxX) / 2.0; val my = (minY + maxY) / 2.0
    fun pointOf(pn: LecturePoint): Offset = Offset(
        ox + ((pn.x - mx) * scale).toFloat(),
        oy - ((pn.y - my) * scale).toFloat()
    )
    val byId = v.points.associateBy { it.id }
    // 背景点阵
    val grid = p.muted.copy(alpha = 0.10f)
    for (i in 1..4) { drawLine(grid, Offset(left + (right-left)*i/5f, top), Offset(left + (right-left)*i/5f, bottom), 1.dp.toPx()); drawLine(grid, Offset(left, top + (bottom-top)*i/5f), Offset(right, top + (bottom-top)*i/5f), 1.dp.toPx()) }
    // 线段按总进度依次画出
    v.segments.forEachIndexed { i, seg ->
        val a = byId[seg.from] ?: return@forEachIndexed
        val b = byId[seg.to] ?: return@forEachIndexed
        val local = ((progress * v.segments.size) - i).coerceIn(0f, 1f)
        if (local <= 0f) return@forEachIndexed
        val oa = pointOf(a); val ob = pointOf(b)
        val eased = easeOutCubic(local)
        val end = Offset(oa.x + (ob.x - oa.x) * eased, oa.y + (ob.y - oa.y) * eased)
        drawLine(p.accent.copy(alpha = 0.16f), oa, end, 7.dp.toPx(), cap = StrokeCap.Round)
        drawLine(p.accent, oa, end, 2.4.dp.toPx(), cap = StrokeCap.Round)
    }
    // 点与标签
    v.points.forEachIndexed { i, pn ->
        val appear = 0.25f + i * 0.06f
        if (progress < appear) return@forEachIndexed
        val pop = easeOutCubic(((progress - appear) / 0.10f).coerceIn(0f, 1f))
        val o = pointOf(pn)
        val pr = 4.2.dp.toPx() * (0.7f + 0.3f * pop)
        drawCircle(p.accent.copy(alpha = 0.18f * pop), radius = 9.dp.toPx(), center = o)
        drawCircle(p.text.copy(alpha = 0.92f * pop), radius = pr, center = o)
        drawCircle(p.accent.copy(alpha = pop), radius = 2.4.dp.toPx(), center = o)
        val label = pn.label.ifBlank { pn.id }
        if (label.isNotBlank()) {
            // 0.3.0 真机：最右端点的标签默认向右画会被画布裁掉（「第二段末」只剩「第」）。
            // 靠近右边界时改为向右对齐、贴点左侧；顶部点也把基线压回画布内。
            val nearRight = o.x > w - 82.dp.toPx()
            drawCanvasLabel(
                label,
                o.x + if (nearRight) -6.dp.toPx() else 6.dp.toPx(),
                ((o.y - 7.dp.toPx()) - (1f - pop) * 6.dp.toPx()).coerceAtLeast(top + 11.dp.toPx()),
                p.text.copy(alpha = pop),
                11f,
                align = if (nearRight) Paint.Align.RIGHT else Paint.Align.LEFT,
                bold = true
            )
        }
    }
}

/** 条形/分数条：按 progress 长出来 */
private fun DrawScope.drawLectureBars(v: LectureVisual, progress: Float, p: GlassPalette) {
    val w = size.width; val h = size.height
    val bars: List<LectureBar> = v.bars.take(8)
    if (bars.isEmpty()) return
    val left = 20.dp.toPx(); val right = w - 16.dp.toPx(); val top = 24.dp.toPx(); val bottom = h - 30.dp.toPx()
    val maxValue = bars.maxOf { b -> max(abs(b.value), b.max?.takeIf { it > 0 } ?: abs(b.value)).coerceAtLeast(1e-3) }
    val slot = (right - left) / bars.size
    val barW = min(slot * 0.56f, 44.dp.toPx())
    val base = bottom
    drawLine(p.muted.copy(alpha = 0.45f), Offset(left, base), Offset(right, base), 1.2.dp.toPx())
    bars.forEachIndexed { i, b ->
        val cx = left + slot * i + slot / 2f
        val mag = abs(b.value)
        val fullH = (mag / maxValue * (base - top)).toFloat()
        val hh = fullH * progress.coerceIn(0f, 1f)
        val color = if (b.value >= 0) p.accent else Color(0xFF7FAE96)
        if (hh > 0.5f) {
            drawRoundRect(color = color.copy(alpha = 0.82f), topLeft = Offset(cx - barW / 2, base - hh),
                size = Size(barW, hh), cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()))
        }
        drawCanvasLabel(formatNum(b.value), cx, base - hh - 5.dp.toPx(), p.text, 10.5f, Paint.Align.CENTER, true)
        drawCanvasLabel(b.label.take(8), cx, h - 8.dp.toPx(), p.muted, 10f, Paint.Align.CENTER)
    }
}

/** 0.4.40：画布进度缓动（原在动画播放器里，播放器移除后随画布保留）。 */
private fun easeOutCubic(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    val inv = 1f - c
    return 1f - inv * inv * inv
}
