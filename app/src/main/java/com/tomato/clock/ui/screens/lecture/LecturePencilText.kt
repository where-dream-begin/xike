package com.tomato.clock.ui.screens.lecture

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.tomato.clock.domain.lecture.LatexHtml
import com.tomato.clock.domain.lecture.LectureMark
import com.tomato.clock.domain.lecture.MathPretty
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.atan2
import kotlin.random.Random

/** 老师铅笔/红笔批注的统一颜色（暖橘红，像真实批改笔迹） */
internal val PencilPen = Color(0xFFD97745)
internal val PencilPenSoft = Color(0xFFE59A6B)
private val PencilTip = Color(0xFFB85A2A)

/**
 * 0.4.53：在单行字幕/文字稿里找到 mark.text 对应的位置。
 * 先按原文/MathPretty 美化后的文本精确匹配，再忽略空格匹配一次。
 */
internal fun findMarkRange(text: String, mark: LectureMark): IntRange? {
    if (text.isEmpty() || mark.text.isBlank()) return null
    val candidates = (LatexHtml.markCandidates(mark.text) + mark.text.trim()).distinct()
    for (c in candidates) {
        if (c.isEmpty()) continue
        val idx = text.indexOf(c, ignoreCase = true)
        if (idx >= 0) return idx until (idx + c.length)
    }
    // 忽略空格/全角空格的宽松匹配
    val compactText = StringBuilder()
    val map = ArrayList<Int>(text.length)
    for (i in text.indices) {
        val ch = text[i]
        if (!ch.isWhitespace()) {
            compactText.append(ch.lowercaseChar())
            map.add(i)
        }
    }
    val hay = compactText.toString()
    for (c in candidates) {
        val needle = c.filter { !it.isWhitespace() }.lowercase()
        if (needle.isEmpty()) continue
        val at = hay.indexOf(needle)
        if (at >= 0) {
            val start = map[at]
            val end = map[at + needle.length - 1]
            return start..end
        }
    }
    return null
}

/** 手写落笔节奏：起笔略快、中段稳、收笔放缓 */
private val HandDrawEasing = CubicBezierEasing(0.32f, 0.02f, 0.26f, 1f)

/**
 * 0.4.53：带手写批注的文字。
 * 支持波浪线（wavy）、下划线（underline）、双下划线（double）、方框（box）、圈出（circle）、荧光笔（highlight）；
 * 0.4.54：笔迹加入随机抖动、轻微倾斜、收笔出头与双线叠画，更像真人随手用铅笔/红笔圈画；
 * 0.4.58：批注改为「边讲边画」——按路径逐步描出来（像笔尖正在走），带移动笔尖亮点、
 *         主笔/复描/圈第二圈依次落笔，荧光笔从左往右扫，旁批在笔画完成后才出现。
 */
@Composable
internal fun PencilText(
    text: String,
    marks: List<LectureMark>,
    color: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    pen: Color = PencilPen,
    /** false 用于已讲完的历史行：直接显示完整笔迹，不重播绘制动画 */
    animateMarks: Boolean = true
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val active = remember(text, marks) {
        marks.mapIndexedNotNull { idx, m ->
            val from = findMarkRange(text, m) ?: return@mapIndexedNotNull null
            val connector = isConnectorMark(m.style)
            val to = if (connector) findMarkRange(text, m.copy(text = m.to)) else null
            // 0.4.70：连线/箭头必须有可定位的终点，且起终点不能是同一段
            if (connector && (m.to.isBlank() || to == null || to == from)) return@mapIndexedNotNull null
            ActivePencilMark(idx, m, from, to)
        }
    }
    // 每条批注一份进度动画；key 只与批注顺序/内容有关，文字逐字增长时不会重播旧批注
    val animations = remember { mutableMapOf<String, Animatable<Float, *>>() }
    if (animateMarks) {
        // 回退/重播时移除已不在当前文字里的旧批注动画，保证再次念到时重新落笔
        animations.keys.retainAll(active.map { it.key }.toSet())
        active.forEachIndexed { pos, item ->
            val anim = animations.getOrPut(item.key) { Animatable(0f) }
            LaunchedEffect(item.key) {
                // 同一时刻冒出多条批注时轻微错开，像老师一条一条圈
                val delayMs = if (active.size > 1) minOf(pos, 2) * 110L else 0L
                if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
                anim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = markDrawDuration(item.mark.style, item.range.last - item.range.first + 1),
                        easing = HandDrawEasing
                    )
                )
            }
        }
    } else if (active.isEmpty()) {
        animations.clear()
    }

    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        onTextLayout = { layout = it },
        modifier = modifier.fillMaxWidth().drawWithContent {
            drawContent()
            val l = layout ?: return@drawWithContent
            active.forEach { item ->
                val progress = if (animateMarks) animations[item.key]?.value ?: 0f else 1f
                if (progress > 0f) {
                    drawPencilMark(
                        layout = l,
                        range = item.range,
                        style = item.mark.style,
                        pen = pen,
                        seedText = item.mark.text,
                        progress = progress,
                        showTip = animateMarks && progress < 1f,
                        toRange = item.toRange
                    )
                }
            }
        }
    )
}

private data class ActivePencilMark(
    val index: Int,
    val mark: LectureMark,
    val range: IntRange,
    /** 0.4.70：连线/箭头（style=line/arrow）的终点片段范围 */
    val toRange: IntRange? = null
) {
    val key: String get() = "$index|${mark.style}|${mark.text}|${mark.to}|${mark.note}"
}

/** 0.4.70：连线 / 箭头批注工具 */
internal fun isConnectorMark(style: String): Boolean = style == "line" || style == "arrow"

/** 0.4.70：批注落笔速度整体放慢（约 1.7 倍），展示更流畅自然，不再「一瞬间就画完」 */
private fun markDrawDuration(style: String, charCount: Int): Int = when (style) {
    "wavy" -> (660 + charCount * 34).coerceIn(700, 1650)
    "box" -> (1050 + charCount * 40).coerceIn(1100, 2000)
    "circle" -> (1020 + charCount * 38).coerceIn(1060, 1860)
    "highlight" -> (720 + charCount * 30).coerceIn(760, 1560)
    "double" -> (900 + charCount * 34).coerceIn(900, 1740)
    "line" -> 900
    "arrow" -> 1180
    else -> (620 + charCount * 30).coerceIn(660, 1500)
}

private fun DrawScope.drawPencilMark(
    layout: TextLayoutResult,
    range: IntRange,
    style: String,
    pen: Color,
    seedText: String,
    progress: Float,
    showTip: Boolean,
    toRange: IntRange? = null
) {
    val len = layout.layoutInput.text.length
    if (range.first < 0 || range.last >= len) return
    // 0.4.70：连线 / 箭头——从起点文字框边缘连到终点文字框边缘，箭头在最后 28% 进度补上
    if (isConnectorMark(style) && toRange != null) {
        if (toRange.first < 0 || toRange.last >= len) return
        drawConnectorMark(layout, range, toRange, style == "arrow", pen, progress, showTip)
        return
    }
    // 按行聚合包围盒（跨行批注逐行画）
    val boxes = LinkedHashMap<Int, Rect>()
    var offset = range.first
    while (offset <= range.last) {
        val line = layout.getLineForOffset(offset)
        val box = layout.getBoundingBox(offset)
        val cur = boxes[line]
        boxes[line] = if (cur == null) box else Rect(
            left = min(cur.left, box.left),
            top = min(cur.top, box.top),
            right = max(cur.right, box.right),
            bottom = max(cur.bottom, box.bottom)
        )
        offset++
    }
    val baseSeed = range.first * 31 + range.last * 17 + style.hashCode() * 7 + seedText.hashCode()
    val lineCount = boxes.size
    boxes.values.forEachIndexed { lineIdx, b ->
        // 固定种子：同一批注每帧笔迹一致，不会闪烁；不同批注笔迹各不相同
        val rand = Random(baseSeed + lineIdx * 9973)
        // 同一支笔在纸上的轻重略有变化
        val ink = pen.copy(alpha = 0.88f + rand.nextFloat() * 0.10f)
        val stroke = 1.55.dp.toPx() * (0.9f + rand.nextFloat() * 0.28f)
        // 跨行时按行依次落笔（上一行画完大部分再画下一行）
        val p = if (lineCount <= 1) progress else {
            val start = lineIdx.toFloat() / lineCount * 0.72f
            val span = 1f / lineCount + 0.14f
            ((progress - start) / span).coerceIn(0f, 1f)
        }
        if (p <= 0f) return@forEachIndexed
        when (style) {
            "highlight" -> drawHandHighlighter(b.left, b.right, b.top, b.bottom, pen, rand, p, showTip)
            "underline" -> drawHandUnderline(b.left, b.right, b.bottom, ink, stroke, rand, double = false, progress = p, showTip = showTip)
            "double" -> drawHandUnderline(b.left, b.right, b.bottom, ink, stroke, rand, double = true, progress = p, showTip = showTip)
            "box" -> drawHandBox(b.left, b.right, b.top, b.bottom, ink, stroke, rand, p, showTip)
            "circle" -> drawHandCircle(b.left, b.right, b.top, b.bottom, ink, stroke, rand, p, showTip)
            else -> drawHandWavy(b.left, b.right, b.bottom, ink, stroke, rand, p, showTip)
        }
    }
}

/** 沿路径画到 progress 位置（0..1），并在笔尖处画一个正在移动的亮点 */
private fun DrawScope.drawPartialStroke(
    path: Path,
    color: Color,
    width: Float,
    progress: Float,
    showTip: Boolean
) {
    val p = progress.coerceIn(0f, 1f)
    if (p <= 0f) return
    val style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    if (p >= 1f) {
        drawPath(path = path, color = color, style = style)
        return
    }
    val measure = PathMeasure()
    measure.setPath(path, false)
    val total = measure.length
    if (total <= 0.5f) {
        drawPath(path = path, color = color, style = style)
        return
    }
    val dst = Path()
    val ok = measure.getSegment(0f, total * p, dst, true)
    if (ok) {
        drawPath(path = dst, color = color, style = style)
    } else if (p > 0.35f) {
        drawPath(path = path, color = color, style = style)
    }
    if (showTip && p > 0.015f && p < 0.985f) {
        val pos = measure.getPosition(total * p)
        // 笔尖：柔光晕 + 实心笔尖，突出「正在画」
        drawCircle(color = color.copy(alpha = 0.18f), radius = width * 3.4f, center = pos)
        drawCircle(color = PencilTip, radius = width * 1.25f, center = pos)
        drawCircle(color = Color.White.copy(alpha = 0.55f), radius = width * 0.42f, center = pos)
    }
}

/** 0.4.70：某段文字的包围盒（跨行取并集） */
private fun DrawScope.rangeRect(layout: TextLayoutResult, range: IntRange): Rect? {
    var out: Rect? = null
    var offset = range.first
    while (offset <= range.last) {
        val line = layout.getLineForOffset(offset)
        val box = layout.getBoundingBox(offset)
        val cur = out
        out = if (cur == null) box else if (cur.top == box.top) {
            Rect(min(cur.left, box.left), min(cur.top, box.top), max(cur.right, box.right), max(cur.bottom, box.bottom))
        } else {
            Rect(min(cur.left, box.left), min(cur.top, box.top), max(cur.right, box.right), max(cur.bottom, box.bottom))
        }
        offset++
        // 跳过同一行余下部分，避免长段逐字循环
        if (line == layout.getLineForOffset(offset.coerceAtMost(range.last))) {
            val lineEnd = layout.getLineEnd(line).coerceAtMost(range.last + 1)
            if (lineEnd > offset) offset = lineEnd
        }
    }
    return out
}

/** 矩形边界上朝向 [toward] 的交点：连线从文字边缘出发，不压住文字 */
private fun edgePoint(rect: Rect, toward: Offset): Offset {
    val cx = rect.center.x
    val cy = rect.center.y
    val dx = toward.x - cx
    val dy = toward.y - cy
    if (abs(dx) < 0.01f && abs(dy) < 0.01f) return Offset(cx, cy)
    val hw = rect.width / 2f
    val hh = rect.height / 2f
    val tx = if (abs(dx) > 0.01f) hw / abs(dx) else Float.MAX_VALUE
    val ty = if (abs(dy) > 0.01f) hh / abs(dy) else Float.MAX_VALUE
    val t = min(tx, ty)
    return Offset(cx + dx * t, cy + dy * t)
}

/** 0.4.70：手绘连线 / 箭头（从起点文字边缘指向终点文字边缘） */
private fun DrawScope.drawConnectorMark(
    layout: TextLayoutResult,
    fromRange: IntRange,
    toRange: IntRange,
    arrow: Boolean,
    pen: Color,
    progress: Float,
    showTip: Boolean
) {
    val fromRect = rangeRect(layout, fromRange) ?: return
    val toRect = rangeRect(layout, toRange) ?: return
    val start = edgePoint(fromRect, toRect.center)
    val end = edgePoint(toRect, fromRect.center)
    val dx = end.x - start.x
    val dy = end.y - start.y
    val dist = hypot(dx, dy)
    if (dist < 1f) return
    val rand = Random(fromRange.first * 131 + toRange.first * 17 + if (arrow) 7 else 3)
    val stroke = 1.7.dp.toPx()
    val ink = pen.copy(alpha = 0.90f)
    // 轻微弧度：像老师随手一拉的连线
    val nx = -dy / dist
    val ny = dx / dist
    val bend = (rand.nextFloat() - 0.5f) * dist.coerceAtMost(36.dp.toPx()) * 0.10f
    val cx = (start.x + end.x) / 2f + nx * bend
    val cy = (start.y + end.y) / 2f + ny * bend
    val line = Path().apply {
        moveTo(start.x, start.y)
        quadraticTo(cx, cy, end.x, end.y)
    }
    val lineP = if (arrow) (progress / 0.74f).coerceIn(0f, 1f) else progress.coerceIn(0f, 1f)
    drawPartialStroke(line, ink, stroke, lineP, showTip && (!arrow || progress < 0.74f))
    if (!arrow || progress <= 0.74f) return
    // 箭头：在终点补两撇，方向沿末段切线
    val headP = ((progress - 0.74f) / 0.26f).coerceIn(0f, 1f)
    val tangent = Offset(end.x - cx, end.y - cy)
    val baseAngle = kotlin.math.atan2(tangent.y.toDouble(), tangent.x.toDouble())
    val len = 8.5.dp.toPx()
    val wing = 0.52
    val p1 = Offset(
        end.x - (len * cos(baseAngle - wing)).toFloat(),
        end.y - (len * sin(baseAngle - wing)).toFloat()
    )
    val p2 = Offset(
        end.x - (len * cos(baseAngle + wing)).toFloat(),
        end.y - (len * sin(baseAngle + wing)).toFloat()
    )
    val head = Path().apply {
        moveTo(p1.x, p1.y); lineTo(end.x, end.y); lineTo(p2.x, p2.y)
    }
    drawPartialStroke(head, ink, stroke, headP, showTip)
    if (headP >= 1f) drawCircle(color = ink, radius = stroke * 0.7f, center = end)
}

/** 手绘波浪线：波距、振幅、基线都随机漂移；主笔先走，末段用轻笔回描 */
private fun DrawScope.drawHandWavy(
    left: Float,
    right: Float,
    bottom: Float,
    color: Color,
    stroke: Float,
    rand: Random,
    progress: Float,
    showTip: Boolean
) {
    if (right <= left) return
    val baseY = bottom + 2.dp.toPx() + (rand.nextFloat() - 0.5f) * 1.2.dp.toPx()
    val startX = left - (0.5f + rand.nextFloat() * 1.5f).dp.toPx()
    val endX = right + (0.8f + rand.nextFloat() * 2f).dp.toPx()
    val baseAmp = (1.7f + rand.nextFloat() * 0.5f).dp.toPx()
    val main = Path()
    var x = startX
    var up = rand.nextBoolean()
    var drift = 0f
    main.moveTo(startX, baseY + (rand.nextFloat() - 0.5f) * 0.8f)
    while (x < endX) {
        val seg = (4.2f + rand.nextFloat() * 3.8f).dp.toPx()
        val next = min(x + seg, endX)
        val amp = baseAmp * (0.65f + rand.nextFloat() * 0.75f)
        drift = (drift * 0.55f + (rand.nextFloat() - 0.5f) * 1.1.dp.toPx()).coerceIn(-1.1.dp.toPx(), 1.1.dp.toPx())
        val cy = baseY + drift + if (up) -amp else amp
        main.quadraticTo((x + next) / 2f, cy, next, baseY + drift * 0.45f)
        x = next
        up = !up
    }
    val echo = Path().apply {
        moveTo(startX + 1.dp.toPx(), baseY + 1.dp.toPx())
        var ex = startX + 1.dp.toPx()
        var up2 = rand.nextBoolean()
        while (ex < endX - 1.dp.toPx()) {
            val next = min(ex + (5f + rand.nextFloat() * 4f).dp.toPx(), endX)
            val cy = baseY + 1.dp.toPx() + if (up2) -baseAmp * 0.7f else baseAmp * 0.7f
            quadraticTo((ex + next) / 2f, cy, next, baseY + 1.dp.toPx())
            ex = next
            up2 = !up2
        }
    }
    val mainP = (progress / 0.72f).coerceIn(0f, 1f)
    val echoP = ((progress - 0.60f) / 0.40f).coerceIn(0f, 1f)
    drawPartialStroke(main, color, stroke, mainP, showTip && echoP <= 0f)
    if (echoP > 0f) {
        drawPartialStroke(echo, color.copy(alpha = color.alpha * 0.32f), stroke * 0.65f, echoP, showTip)
    }
}

/** 手绘下划线 / 双下划线：一边描一边轻微抖动，收笔出头；双线先画第一条再补第二条 */
private fun DrawScope.drawHandUnderline(
    left: Float,
    right: Float,
    bottom: Float,
    color: Color,
    stroke: Float,
    rand: Random,
    double: Boolean,
    progress: Float,
    showTip: Boolean
) {
    val pad = 1.2.dp.toPx()
    val tilt = (rand.nextFloat() - 0.5f) * 1.6.dp.toPx()
    fun buildLine(yOffset: Float): Path {
        val p = Path()
        val startX = left - pad - rand.nextFloat() * 1.5.dp.toPx()
        val endX = right + pad + rand.nextFloat() * 2.0.dp.toPx()
        val baseY = bottom + yOffset
        var x = startX
        var y = baseY - tilt * 0.5f + (rand.nextFloat() - 0.5f) * 0.6.dp.toPx()
        p.moveTo(x, y)
        while (x < endX) {
            val next = min(x + (6f + rand.nextFloat() * 5f).dp.toPx(), endX)
            val t = ((x - left) / max(1f, right - left)).coerceIn(0f, 1f)
            val targetY = baseY + tilt * (t - 0.5f) + (rand.nextFloat() - 0.5f) * 0.55.dp.toPx()
            y = y * 0.35f + targetY * 0.65f
            p.lineTo(next, y)
            x = next
        }
        return p
    }
    if (double) {
        val first = buildLine(1.5.dp.toPx())
        val second = buildLine(4.3.dp.toPx() + (rand.nextFloat() - 0.5f) * 0.7.dp.toPx())
        val p1 = (progress / 0.54f).coerceIn(0f, 1f)
        val p2 = ((progress - 0.44f) / 0.56f).coerceIn(0f, 1f)
        drawPartialStroke(first, color, stroke, p1, showTip && p2 <= 0f)
        if (p2 > 0f) drawPartialStroke(second, color.copy(alpha = color.alpha * 0.82f), stroke * 0.82f, p2, showTip)
    } else {
        val main = buildLine(1.5.dp.toPx())
        val echo = buildLine(2.3.dp.toPx())
        val p1 = (progress / 0.78f).coerceIn(0f, 1f)
        val p2 = ((progress - 0.64f) / 0.36f).coerceIn(0f, 1f)
        drawPartialStroke(main, color, stroke, p1, showTip && p2 <= 0f)
        if (p2 > 0f) drawPartialStroke(echo, color.copy(alpha = color.alpha * 0.25f), stroke * 0.55f, p2, showTip)
    }
}

/** 手绘方框：四边抖动、拐角出头；主框描完大半后再复描一圈 */
private fun DrawScope.drawHandBox(
    left: Float,
    right: Float,
    top: Float,
    bottom: Float,
    color: Color,
    stroke: Float,
    rand: Random,
    progress: Float,
    showTip: Boolean
) {
    val padX = 3.dp.toPx()
    val padY = 1.8.dp.toPx()
    val l = left - padX
    val r = right + padX
    val t = top - padY
    val b = bottom + padY
    val amp = 1.25.dp.toPx()
    val tilt = (rand.nextFloat() - 0.5f) * 1.2.dp.toPx()
    val segLen = 12.dp.toPx()

    fun buildBox(r0: Random): Path {
        val p = Path()
        // 起笔在左上角外侧一点，四边都略微出头
        p.moveTo(l - 1.2.dp.toPx(), t + 1.5.dp.toPx() - tilt * 0.5f)
        wobbleLine(p, l, t - tilt * 0.5f, r, t + tilt * 0.5f, r0, amp, segLen)
        p.lineTo(r + 1.2.dp.toPx() + r0.nextFloat() * 1.2.dp.toPx(), t + 1.8.dp.toPx() + tilt * 0.5f)
        wobbleLine(p, r, t + tilt * 0.5f, r, b - tilt * 0.5f, r0, amp, segLen)
        p.lineTo(r - 1.0.dp.toPx() - r0.nextFloat() * 1.2.dp.toPx(), b + 1.4.dp.toPx() - tilt * 0.5f)
        wobbleLine(p, r, b - tilt * 0.5f, l, b + tilt * 0.5f, r0, amp, segLen)
        p.lineTo(l - 1.4.dp.toPx(), b - 1.0.dp.toPx() + tilt * 0.5f)
        wobbleLine(p, l, b + tilt * 0.5f, l, t - 0.8.dp.toPx(), r0, amp, segLen)
        return p
    }
    val main = buildBox(rand)
    val echo = buildBox(Random(rand.nextInt() + 17))
    val p1 = (progress / 0.68f).coerceIn(0f, 1f)
    val p2 = ((progress - 0.55f) / 0.45f).coerceIn(0f, 1f)
    drawPartialStroke(main, color, stroke, p1, showTip && p2 <= 0f)
    if (p2 > 0f) drawPartialStroke(echo, color.copy(alpha = color.alpha * 0.4f), stroke * 0.68f, p2, showTip)
}

/** 手绘圈：第一圈绕过头再停，第二圈偏移复圈，像老师边讲边圈出来 */
private fun DrawScope.drawHandCircle(
    left: Float,
    right: Float,
    top: Float,
    bottom: Float,
    color: Color,
    stroke: Float,
    rand: Random,
    progress: Float,
    showTip: Boolean
) {
    val cx = (left + right) / 2f
    val cy = (top + bottom) / 2f
    val rx = (right - left) / 2f + 4.5.dp.toPx()
    val ry = (bottom - top) / 2f + 3.2.dp.toPx()

    fun buildCircle(cx0: Float, cy0: Float, rx0: Float, ry0: Float, r0: Random): Path {
        val p = Path()
        val start = -0.45f + r0.nextFloat() * 0.45f
        val sweep = (Math.PI * 2.0 * (1.05 + r0.nextFloat() * 0.06)).toFloat()
        val steps = 36
        val rot = (r0.nextFloat() - 0.5f) * 0.12f
        for (i in 0..steps) {
            val frac = i.toFloat() / steps
            val ang = start + sweep * frac
            val wobble = 1f + (r0.nextFloat() - 0.5f) * 0.07f
            val ex = cos(ang) * rx0 * wobble
            val ey = sin(ang) * ry0 * wobble
            val px = cx0 + ex * cos(rot) - ey * sin(rot) + (r0.nextFloat() - 0.5f) * 0.6.dp.toPx()
            val py = cy0 + ex * sin(rot) + ey * cos(rot) + (r0.nextFloat() - 0.5f) * 0.6.dp.toPx()
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        return p
    }
    val main = buildCircle(cx, cy, rx, ry, rand)
    val echo = buildCircle(cx + 0.4.dp.toPx(), cy - 0.3.dp.toPx(), rx + 0.8.dp.toPx(), ry + 0.6.dp.toPx(), Random(rand.nextInt() + 53))
    val p1 = (progress / 0.72f).coerceIn(0f, 1f)
    val p2 = ((progress - 0.58f) / 0.42f).coerceIn(0f, 1f)
    drawPartialStroke(main, color, stroke, p1, showTip && p2 <= 0f)
    if (p2 > 0f) drawPartialStroke(echo, color.copy(alpha = color.alpha * 0.5f), stroke * 0.72f, p2, showTip)
}

/** 荧光笔：从左往右斜着扫，边缘不齐，两次叠涂；像真的拿荧光笔划过去 */
private fun DrawScope.drawHandHighlighter(
    left: Float,
    right: Float,
    top: Float,
    bottom: Float,
    pen: Color,
    rand: Random,
    progress: Float,
    showTip: Boolean
) {
    val padX = 2.5.dp.toPx()
    val tilt = (rand.nextFloat() - 0.5f) * 1.8.dp.toPx()

    fun buildFill(yPad: Float, startOffset: Float, endOffset: Float, r0: Random): Path {
        val l = left - padX + startOffset
        val r = right + padX + endOffset
        val t = top + yPad - tilt * 0.5f + (r0.nextFloat() - 0.5f) * 0.8.dp.toPx()
        val b = bottom - yPad * 0.45f + tilt * 0.5f + (r0.nextFloat() - 0.5f) * 0.8.dp.toPx()
        return Path().apply {
            moveTo(l + (r0.nextFloat() - 0.5f) * 1.4.dp.toPx(), t)
            lineTo(r + (r0.nextFloat() - 0.5f) * 1.4.dp.toPx(), t + tilt)
            lineTo(r - (r0.nextFloat()) * 1.4.dp.toPx(), b + tilt)
            lineTo(l + (r0.nextFloat() - 0.5f) * 1.4.dp.toPx(), b)
            close()
        }
    }
    fun swipe(path: Path, alpha: Float, frac: Float) {
        if (frac <= 0f) return
        val bounds = path.getBounds()
        val clipLeft = bounds.left
        val clipTop = bounds.top - 3f
        val clipBottom = bounds.bottom + 3f
        val revealRight = bounds.left + bounds.width * frac
        clipRect(left = clipLeft, top = clipTop, right = revealRight, bottom = clipBottom) {
            drawPath(path = path, color = pen.copy(alpha = alpha))
        }
        if (showTip && frac > 0.015f && frac < 0.985f) {
            val pos = Offset(revealRight, (bounds.top + bounds.bottom) / 2f)
            drawCircle(color = pen.copy(alpha = 0.25f), radius = 9.dp.toPx(), center = pos)
            drawCircle(color = pen.copy(alpha = 0.75f), radius = 3.2.dp.toPx(), center = pos)
            drawCircle(color = Color.White.copy(alpha = 0.5f), radius = 1.2.dp.toPx(), center = pos)
        }
    }
    val pass1 = buildFill(1.2.dp.toPx(), -1.dp.toPx(), 1.2.dp.toPx(), rand)
    val pass2 = buildFill(2.1.dp.toPx(), 1.2.dp.toPx(), -0.8.dp.toPx(), Random(rand.nextInt() + 29))
    val p1 = (progress / 0.68f).coerceIn(0f, 1f)
    val p2 = ((progress - 0.52f) / 0.48f).coerceIn(0f, 1f)
    swipe(pass1, 0.15f, p1)
    if (p2 > 0f) swipe(pass2, 0.11f, p2)
}

/** 在 path 当前点 (x1,y1) 到 (x2,y2) 之间加带垂直抖动的分段折线 */
private fun wobbleLine(
    path: Path,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    rand: Random,
    amp: Float,
    segmentLen: Float
) {
    val dx = x2 - x1
    val dy = y2 - y1
    val len = hypot(dx, dy)
    if (len < 0.5f) return
    val nx = -dy / len
    val ny = dx / len
    val segments = max(2, (len / segmentLen.coerceAtLeast(1f)).toInt())
    for (i in 1..segments) {
        val t = i.toFloat() / segments
        val jitter = if (i == segments) 0f else (rand.nextFloat() - 0.5f) * 2f * amp
        path.lineTo(x1 + dx * t + nx * jitter, y1 + dy * t + ny * jitter)
    }
}
