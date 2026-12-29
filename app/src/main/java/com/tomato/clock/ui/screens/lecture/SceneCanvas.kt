package com.tomato.clock.ui.screens.lecture

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.lecture.SceneLine
import com.tomato.clock.domain.lecture.ScenePoint
import com.tomato.clock.domain.lecture.SceneState
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 0.4.0 平面场景画布：画的是「对象」而不是图片。
 * 新加进来的对象按 [growth] 生长，[focus] 里的对象高亮 —— 讲解念到哪，画面亮到哪。
 */
@Composable
fun LectureSceneCanvas(
    state: SceneState,
    focus: List<String>,
    newIds: Set<String>,
    growth: Float,
    modifier: Modifier = Modifier,
    heightDp: Int = 208
) {
    val palette = rememberGlassPalette()
    // 0.4.28：焦点呼吸动画，让「念到哪、亮到哪」有柔和的呼吸感而不是死板的静态高亮
    val transition = rememberInfiniteTransition(label = "scene-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    Box(
        modifier = modifier.fillMaxWidth().height(heightDp.dp)
            .clip(RoundedCornerShape(16.dp)).background(palette.codeFill)
    ) {
        Canvas(Modifier.fillMaxWidth().height(heightDp.dp)) {
            drawScene(state, focus.toSet(), newIds, growth.coerceIn(0f, 1f), pulse, palette)
        }
    }
}

/** 缓出曲线：让新对象「先快后慢」地生长，观感比线性匀速柔和得多。 */
internal fun easeOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    val inv = 1f - x
    return 1f - inv * inv * inv
}

private fun DrawScope.drawScene(
    state: SceneState, focus: Set<String>, newIds: Set<String>, growth: Float, pulse: Float, p: GlassPalette
) {
    val g = easeOutCubic(growth)
    val visible = state.points.values.filter { !it.aux }
    if (visible.isEmpty()) return
    val w = size.width
    val h = size.height
    val padL = 24.dp.toPx(); val padR = 18.dp.toPx(); val padT = 18.dp.toPx(); val padB = 18.dp.toPx()
    val left = padL; val right = w - padR; val top = padT; val bottom = h - padB
    if (right - left < 20f || bottom - top < 20f) return

    var minX = visible.minOf { it.x }
    var maxX = visible.maxOf { it.x }
    var minY = visible.minOf { it.y }
    var maxY = visible.maxOf { it.y }
    if (maxX - minX < 1e-6) { minX -= 1.0; maxX += 1.0 }
    if (maxY - minY < 1e-6) { minY -= 1.0; maxY += 1.0 }
    val spanX = maxX - minX
    val spanY = maxY - minY
    val scale = min((right - left) / spanX.toFloat(), (bottom - top) / spanY.toFloat()) * 0.92f
    val cx = (minX + maxX) / 2.0
    val cy = (minY + maxY) / 2.0
    val ox = (left + right) / 2f
    val oy = (top + bottom) / 2f

    fun sx(x: Double): Float = ox + ((x - cx) * scale).toFloat()
    fun sy(y: Double): Float = oy - ((y - cy) * scale).toFloat()

    // 视口在场景坐标里的范围，用于把「直线」裁到画布内
    val vx0 = cx - (right - left) / 2.0 / scale
    val vx1 = cx + (right - left) / 2.0 / scale
    val vy0 = cy - (bottom - top) / 2.0 / scale
    val vy1 = cy + (bottom - top) / 2.0 / scale

    // 背景点阵
    val grid = p.muted.copy(alpha = 0.10f)
    for (i in 1..4) {
        drawLine(grid, Offset(left + (right - left) * i / 5f, top), Offset(left + (right - left) * i / 5f, bottom), 1.dp.toPx())
        drawLine(grid, Offset(left, top + (bottom - top) * i / 5f), Offset(right, top + (bottom - top) * i / 5f), 1.dp.toPx())
    }

    // 面：半透明渐变填充（立体截面、平面区域），焦点面更亮
    state.polygons.values.forEach { poly ->
        val pts = poly.points.mapNotNull { state.points[it] }.filter { !it.aux }
        if (pts.size < 3) return@forEach
        val isFocus = poly.id in focus
        val alpha = (if (isFocus) 0.34f else 0.20f) * (if (poly.id in newIds) g else 1f)
        val path = Path()
        val screenPts = pts.map { Offset(sx(it.x), sy(it.y)) }
        screenPts.forEachIndexed { i, off ->
            if (i == 0) path.moveTo(off.x, off.y) else path.lineTo(off.x, off.y)
        }
        path.close()
        if (isFocus) {
            val top = screenPts.minByOrNull { it.y } ?: screenPts[0]
            val bottom = screenPts.maxByOrNull { it.y } ?: screenPts[0]
            drawPath(
                path,
                Brush.linearGradient(
                    colors = listOf(p.accent.copy(alpha = alpha), p.accent.copy(alpha = alpha * 0.16f)),
                    start = top,
                    end = bottom
                )
            )
        } else {
            drawPath(path, p.accent.copy(alpha = alpha * 0.7f))
        }
        drawPath(
            path,
            color = p.accent.copy(alpha = (if (isFocus) 0.92f else 0.55f)),
            style = Stroke(width = if (isFocus) 2.2.dp.toPx() else 1.2.dp.toPx())
        )
    }

    // 圆
    state.circles.values.forEach { circle ->
        val c = state.points[circle.center] ?: return@forEach
        val grow = if (circle.id in newIds) g else 1f
        val r = (circle.radius * scale).toFloat() * grow
        if (r < 0.5f) return@forEach
        val isFocus = circle.id in focus
        val center = Offset(sx(c.x), sy(c.y))
        // 0.4.28：焦点圆加呼吸光晕与淡填充，讲解对象更醒目
        if (isFocus) {
            drawCircle(
                color = p.accent.copy(alpha = 0.10f + 0.12f * pulse),
                radius = r * (1.06f + 0.05f * pulse),
                center = center
            )
            drawCircle(
                color = p.accent.copy(alpha = 0.08f),
                radius = r,
                center = center
            )
        }
        drawCircle(
            color = p.accent.copy(alpha = if (isFocus) 0.95f else 0.7f),
            radius = r, center = center,
            style = Stroke(width = if (isFocus) 2.6.dp.toPx() else 1.8.dp.toPx())
        )
    }

    // 线：线段原样，直线/射线裁到视口
    state.lines.values.forEach { line ->
        val a = state.points[line.from] ?: return@forEach
        val b = state.points[line.to] ?: return@forEach
        val grow = if (line.id in newIds) g else 1f
        if (grow <= 0.01f) return@forEach
        val clipped = clipLine(a, b, line, vx0, vx1, vy0, vy1) ?: return@forEach
        val (ax, ay, bx, by) = clipped
        val start = Offset(sx(ax), sy(ay))
        val fullEnd = Offset(sx(bx), sy(by))
        val end = Offset(start.x + (fullEnd.x - start.x) * grow, start.y + (fullEnd.y - start.y) * grow)
        val isFocus = line.id in focus
        val width = if (isFocus) 3.dp.toPx() else 2.dp.toPx()
        val color = if (isFocus) p.accent else p.accent.copy(alpha = 0.82f)
        if (isFocus) {
            // 双层光晕随呼吸轻微扩散
            drawLine(
                p.accent.copy(alpha = 0.10f + 0.09f * pulse), start, end,
                width + (8.dp.toPx() * (0.85f + 0.3f * pulse)), cap = StrokeCap.Round
            )
            drawLine(p.accent.copy(alpha = 0.26f), start, end, width + 5.dp.toPx(), cap = StrokeCap.Round)
        }
        val effect = if (line.style == "dashed") PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 6.dp.toPx())) else null
        drawLine(color, start, end, width, cap = StrokeCap.Round, pathEffect = effect)
    }

    // 角标记
    state.angles.values.forEach { angle ->
        val v = state.points[angle.vertex] ?: return@forEach
        val a = state.points[angle.from] ?: return@forEach
        val b = state.points[angle.to] ?: return@forEach
        val isFocus = angle.id in focus
        val grow = if (angle.id in newIds) g else 1f
        if (grow <= 0.02f) return@forEach
        drawAngleMark(
            sx(v.x), sy(v.y), sx(a.x), sy(a.y), sx(b.x), sy(b.y),
            (if (isFocus) p.accent else p.accent.copy(alpha = 0.55f)).copy(alpha = (if (isFocus) 0.95f else 0.55f) * grow),
            angle.label, p, grow
        )
    }

    // 点与标签
    state.points.values.filter { !it.aux }.forEach { pt ->
        val grow = if (pt.id in newIds) g else 1f
        if (grow <= 0.02f) return@forEach
        val x = sx(pt.x)
        val y = sy(pt.y)
        val isFocus = pt.id in focus
        if (isFocus) {
            // 0.4.28：焦点点位的呼吸光晕（半径随 pulse 扩张），讲解到哪一眼就能跟上
            drawCircle(
                p.accent.copy(alpha = 0.10f + 0.14f * pulse),
                radius = (13f + 4f * pulse).dp.toPx(), center = Offset(x, y)
            )
            drawCircle(p.accent.copy(alpha = 0.22f * grow), radius = 10.dp.toPx(), center = Offset(x, y))
        }
        drawCircle(p.text.copy(alpha = 0.92f * grow), radius = (if (isFocus) 5.2f else 4.2f).dp.toPx(), center = Offset(x, y))
        drawCircle(
            (if (isFocus) p.accent else p.codeFill).copy(alpha = grow),
            radius = (if (isFocus) 3.0f else 1.8f).dp.toPx(), center = Offset(x, y)
        )
        val label = pt.label.ifBlank { pt.id }
        if (label.isNotBlank()) {
            val nearRight = x > w - 74.dp.toPx()
            // 新点时标签随生长轻微上浮淡入
            val slide = ((1f - grow) * 6.dp.toPx())
            drawTag(
                label, x + if (nearRight) -7.dp.toPx() else 7.dp.toPx(),
                (y - 8.dp.toPx() + slide).coerceAtLeast(top + 11.dp.toPx()),
                if (isFocus) p.accent else p.text, 11.5f,
                if (nearRight) Paint.Align.RIGHT else Paint.Align.LEFT,
                bold = true, background = if (isFocus) p.scrim.copy(alpha = 0.75f) else null,
                alpha = grow
            )
        }
    }
}

/** 把线段/直线/射线裁到视口，返回场景坐标的 (ax, ay, bx, by) */
private fun clipLine(
    a: ScenePoint, b: ScenePoint, line: SceneLine,
    vx0: Double, vx1: Double, vy0: Double, vy1: Double
): List<Double>? {
    if (line.kind == "segment") return listOf(a.x, a.y, b.x, b.y)
    var dx = b.x - a.x
    var dy = b.y - a.y
    val len = sqrt(dx * dx + dy * dy)
    if (len < 1e-9) return null
    dx /= len; dy /= len
    var t0 = Double.NEGATIVE_INFINITY
    var t1 = Double.POSITIVE_INFINITY
    fun clipEdge(p: Double, q: Double): Boolean {
        if (abs(p) < 1e-12) return q >= 0
        val r = q / p
        if (p < 0) {
            if (r > t1) return false
            if (r > t0) t0 = r
        } else {
            if (r < t0) return false
            if (r < t1) t1 = r
        }
        return true
    }
    // 参数化：点 = a + t * d，视口四条边
    if (!clipEdge(-dx, a.x - vx0)) return null
    if (!clipEdge(dx, vx1 - a.x)) return null
    if (!clipEdge(-dy, a.y - vy0)) return null
    if (!clipEdge(dy, vy1 - a.y)) return null
    if (line.kind == "ray") t0 = max(t0, 0.0)
    if (t0 > t1) return null
    if (!t0.isFinite() || !t1.isFinite()) return null
    return listOf(a.x + dx * t0, a.y + dy * t0, a.x + dx * t1, a.y + dy * t1)
}

private fun DrawScope.drawAngleMark(
    vx: Float, vy: Float, ax: Float, ay: Float, bx: Float, by: Float,
    color: Color, label: String, p: GlassPalette, grow: Float = 1f
) {
    val r = 20.dp.toPx() * (0.6f + 0.4f * grow)
    val a1 = kotlin.math.atan2((ay - vy).toDouble(), (ax - vx).toDouble())
    val a2 = kotlin.math.atan2((by - vy).toDouble(), (bx - vx).toDouble())
    var sweep = ((a2 - a1) * 180.0 / Math.PI).toFloat()
    if (sweep > 180f) sweep -= 360f
    if (sweep < -180f) sweep += 360f
    if (abs(sweep) < 1e-3f) return
    drawArc(
        color = color,
        startAngle = (a1 * 180.0 / Math.PI).toFloat(),
        sweepAngle = sweep * grow,
        useCenter = false,
        topLeft = Offset(vx - r, vy - r),
        size = Size(r * 2, r * 2),
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
    )
    if (label.isNotBlank()) {
        val mid = (a1 + Math.PI / 180.0 * sweep / 2).toFloat()
        val lx = vx + (r + 10.dp.toPx()) * kotlin.math.cos(mid)
        val ly = vy + (r + 10.dp.toPx()) * kotlin.math.sin(mid)
        drawTag(label, lx, ly, p.accent, 10f, Paint.Align.CENTER, bold = true, background = p.scrim.copy(alpha = 0.7f), alpha = grow)
    }
}

/** 画带英文/中文标签的小字，可选药丸底色（复用 0.3.0 的画布标签风格） */
internal fun DrawScope.drawTag(
    text: String, x: Float, y: Float, color: Color, sizeSp: Float,
    align: Paint.Align = Paint.Align.LEFT, bold: Boolean = false,
    background: Color? = null, alpha: Float = 1f
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.copy(alpha = color.alpha * alpha).toArgb()
        textSize = sizeSp.sp.toPx()
        textAlign = align
        typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
    }
    if (background != null) {
        val tw = paint.measureText(text)
        val fs = sizeSp.sp.toPx()
        val padH = 5.dp.toPx(); val padV = 3.dp.toPx()
        val left = when (align) {
            Paint.Align.LEFT -> x
            Paint.Align.RIGHT -> x - tw
            else -> x - tw / 2f
        } - padH
        drawRoundRect(
            color = background.copy(alpha = background.alpha * alpha),
            topLeft = Offset(left, y - fs * 1.02f - padV),
            size = Size(tw + padH * 2, fs * 1.32f + padV * 2),
            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
        )
    }
    drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)
}

/** 工具：场景是否存在可画的对象（播放器据此决定用场景画布还是老 visual） */
internal fun SceneState.hasVisibleObjects(): Boolean =
    points.values.any { !it.aux } || lines.isNotEmpty() || polygons.isNotEmpty() || circles.isNotEmpty()

