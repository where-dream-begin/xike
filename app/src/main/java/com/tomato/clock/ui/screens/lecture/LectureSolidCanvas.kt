package com.tomato.clock.ui.screens.lecture

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.domain.lecture.SceneState
import com.tomato.clock.ui.theme.GlassPalette
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/**
 * 0.4.0 立体几何画布：原生 Compose 三维投影（透视 + 画家算法），支持拖动旋转与双指缩放。
 *
 * 为什么不用 WebView + WebGL：实测部分机型的 WebView 无法把 WebGL/动态画布合成到应用窗口，
 * 页面在画、屏幕却是空白。原生 Canvas 既没有这个坑，也省掉了 WebView 的启动开销。
 */
@Composable
fun LectureSolidCanvas(
    state: SceneState,
    focus: List<String>,
    modifier: Modifier = Modifier,
    heightDp: Int = 248
) {
    val p = rememberGlassPalette()
    var rotX by remember(state) { mutableFloatStateOf(-0.34f) }
    var rotY by remember(state) { mutableFloatStateOf(0.68f) }
    var zoom by remember(state) { mutableFloatStateOf(1f) }
    Box(
        modifier.fillMaxWidth().height(heightDp.dp)
            .clip(RoundedCornerShape(16.dp)).background(p.codeFill)
    ) {
        Canvas(
            Modifier.fillMaxWidth().height(heightDp.dp).pointerInput(state) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    rotY += pan.x * 0.010f
                    rotX = (rotX + pan.y * 0.010f).coerceIn(-1.35f, 1.35f)
                    zoom = (zoom * gestureZoom).coerceIn(0.55f, 2.6f)
                }
            }
        ) {
            drawSolid(state, focus.toSet(), rotX, rotY, zoom, p)
        }
    }
}

private class P3(val x: Float, val y: Float, val z: Float)

private fun DrawScope.drawSolid(
    state: SceneState, focus: Set<String>, rotX: Float, rotY: Float, zoom: Float, p: GlassPalette
) {
    val pts = state.points.values.filter { !it.aux }
    if (pts.isEmpty()) return
    val w = size.width
    val h = size.height
    var minX = pts.minOf { it.x }
    var maxX = pts.maxOf { it.x }
    var minY = pts.minOf { it.y }
    var maxY = pts.maxOf { it.y }
    var minZ = pts.minOf { it.z }
    var maxZ = pts.maxOf { it.z }
    val span = max(max(maxX - minX, maxY - minY), maxZ - minZ).coerceAtLeast(0.001)
    val cxw = (minX + maxX) / 2
    val cyw = (minY + maxY) / 2
    val czw = (minZ + maxZ) / 2
    val radius = max(hypot(hypot(maxX - minX, maxY - minY), maxZ - minZ) / 2.0, 0.5)
    val fov = 21.0 * PI / 180.0
    val focal = (h / 2.0) / tan(fov)
    // 1.45 倍留白：给顶点标签和拖动时的视差留出边距，否则图形会被裁掉
    val dist = radius / tan(fov) * 1.45 / zoom

    val cy1 = cos(rotY.toDouble())
    val sy1 = sin(rotY.toDouble())
    val cx1 = cos(rotX.toDouble())
    val sx1 = sin(rotX.toDouble())
    val ox = w / 2.0
    val oy = h / 2.0

    fun project(x: Double, y: Double, z: Double): P3 {
        val px = x - cxw
        val py = y - cyw
        val pz = z - czw
        val x1 = px * cy1 + pz * sy1
        val z1 = -px * sy1 + pz * cy1
        val y2 = py * cx1 - z1 * sx1
        val z2 = py * sx1 + z1 * cx1
        val zc = (z2 + dist).coerceAtLeast(0.15)
        val k = focal / zc
        return P3((ox + x1 * k).toFloat(), (oy - y2 * k).toFloat(), zc.toFloat())
    }

    val projected = HashMap<String, P3>(pts.size)
    pts.forEach { projected[it.id] = project(it.x, it.y, it.z) }

    // 1) 面：远的先画
    val faces = state.polygons.values.mapNotNull { poly ->
        val vs = poly.points.mapNotNull { projected[it] }
        if (vs.size < 3) null else poly.id to vs
    }.sortedByDescending { it.second.map { it.z }.average() }

    faces.forEach { (id, vs) ->
        val hi = id in focus
        val path = Path()
        vs.forEachIndexed { i, v -> if (i == 0) path.moveTo(v.x, v.y) else path.lineTo(v.x, v.y) }
        path.close()
        drawPath(path, (if (hi) p.accentHi() else p.accent).copy(alpha = if (hi) 0.34f else 0.14f))
        drawPath(
            path,
            color = (if (hi) p.accentHi() else p.accent).copy(alpha = if (hi) 0.85f else 0.42f),
            style = Stroke(width = if (hi) 1.6.dp.toPx() else 1.dp.toPx())
        )
    }

    // 2) 棱
    state.lines.values.forEach { line ->
        val a = projected[line.from] ?: return@forEach
        val b = projected[line.to] ?: return@forEach
        val hi = (line.from + line.to) in focus || (line.to + line.from) in focus
        val color = if (hi) p.accentHi() else p.accent.copy(alpha = 0.82f)
        val effect = if (line.style == "dashed") PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx())) else null
        drawLine(
            color, Offset(a.x, a.y), Offset(b.x, b.y),
            strokeWidth = if (hi) 2.6.dp.toPx() else 1.7.dp.toPx(),
            cap = StrokeCap.Round, pathEffect = effect
        )
    }

    // 3) 顶点与标签：远的先画、画得稍小
    val baseR = (span * 2.0).coerceIn(2.4, 5.0).dp.toPx()
    pts.sortedByDescending { projected[it.id]?.z ?: 0f }.forEach { point ->
        val pr = projected[point.id] ?: return@forEach
        val hi = point.id in focus
        val depth = (dist / pr.z).coerceIn(0.55, 1.15).toFloat()
        val r = (if (hi) baseR * 1.7f else baseR) * depth
        if (hi) drawCircle(p.accentHi().copy(alpha = 0.22f), radius = r + 5.dp.toPx(), center = Offset(pr.x, pr.y))
        drawCircle(p.text.copy(alpha = 0.95f), radius = r, center = Offset(pr.x, pr.y))
        val label = point.label.ifBlank { point.id }
        if (label.isNotBlank()) {
            drawSolidLabel(
                label, pr.x + r + 3.dp.toPx(), pr.y - r - 3.dp.toPx(),
                if (hi) p.accentHi() else p.text,
                ((span * 6.0).coerceIn(11.0, 16.0)).sp.toPx()
            )
        }
    }
}

private fun DrawScope.drawSolidLabel(text: String, x: Float, y: Float, color: Color, sizePx: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        textSize = sizePx
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)
}

/** 高亮色：统一用暖金色，和 2D 场景画布的高亮区分开 */
private fun GlassPalette.accentHi(): Color = Color(0xFFF2C66D)
