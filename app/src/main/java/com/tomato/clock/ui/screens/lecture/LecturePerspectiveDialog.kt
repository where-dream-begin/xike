package com.tomato.clock.ui.screens.lecture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tomato.clock.domain.lecture.PerspectiveCorners
import com.tomato.clock.domain.lecture.PerspectiveCrop
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlin.math.abs

/**
 * 0.4.26：四角透视矫正。手机斜拍试卷时矩形裁剪无法消除透视与纸张弯折，
 * 这里让用户把四个角拖到题面四角，再用本地矩阵做透视拉正（无 GMS 依赖，离线可用）。
 */
@Composable
fun LecturePerspectiveDialog(
    bitmap: Bitmap,
    initial: PerspectiveCorners,
    onConfirm: (PerspectiveCorners) -> Unit,
    onDismiss: () -> Unit
) {
    val p = rememberGlassPalette()
    var corners by remember(bitmap, initial) { mutableStateOf(initial) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    val fitted = remember(bitmap.width, bitmap.height, containerSize) {
        if (containerSize.width <= 0 || containerSize.height <= 0) {
            Rect.Zero
        } else {
            val bw = bitmap.width.toFloat()
            val bh = bitmap.height.toFloat()
            val scale = minOf(containerSize.width / bw, containerSize.height / bh)
            val w = bw * scale
            val h = bh * scale
            val left = (containerSize.width - w) / 2f
            val top = (containerSize.height - h) / 2f
            Rect(left, top, left + w, top + h)
        }
    }
    val usable = PerspectiveCrop.isUsable(corners)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        GlassSurface(
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.9f),
            shape = RoundedCornerShape(28.dp),
            strong = true,
            elevated = true
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("四角透视矫正", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text(
                    "把四个圆点拖到题面纸张的四个角（顺序：左上 → 右上 → 右下 → 左下），确认后会自动拉正透视与倾斜。",
                    fontSize = 12.sp, lineHeight = 17.sp, color = p.muted
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF111111))
                        .onSizeChanged { containerSize = it }
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "透视矫正题目图片",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(fitted) {
                                if (fitted.width <= 0f || fitted.height <= 0f) return@pointerInput
                                val touch = 32.dp.toPx()
                                var active = -1
                                fun px(index: Int): Offset {
                                    val n = corners.toPoints()
                                    return Offset(
                                        fitted.left + n[index * 2] * fitted.width,
                                        fitted.top + n[index * 2 + 1] * fitted.height
                                    )
                                }
                                fun hit(pos: Offset): Int {
                                    var best = -1
                                    var bestDist = Float.MAX_VALUE
                                    for (i in 0 until 4) {
                                        val pt = px(i)
                                        val d = abs(pos.x - pt.x) + abs(pos.y - pt.y)
                                        if (d < touch && d < bestDist) {
                                            best = i
                                            bestDist = d
                                        }
                                    }
                                    return best
                                }
                                detectDragGestures(
                                    onDragStart = { pos -> active = hit(pos) },
                                    onDragEnd = { active = -1 },
                                    onDragCancel = { active = -1 },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val index = active
                                        if (index < 0) return@detectDragGestures
                                        corners = PerspectiveCrop.drag(
                                            corners, index,
                                            dragAmount.x / fitted.width,
                                            dragAmount.y / fitted.height
                                        )
                                    }
                                )
                            }
                    ) {
                        if (fitted.width <= 0f || fitted.height <= 0f) return@Canvas
                        val n = corners.toPoints()
                        fun point(index: Int) = Offset(
                            fitted.left + n[index * 2] * fitted.width,
                            fitted.top + n[index * 2 + 1] * fitted.height
                        )
                        val path = Path().apply {
                            moveTo(point(0).x, point(0).y)
                            lineTo(point(1).x, point(1).y)
                            lineTo(point(2).x, point(2).y)
                            lineTo(point(3).x, point(3).y)
                            close()
                        }
                        drawPath(path, Color.White.copy(alpha = 0.12f))
                        drawPath(path, Color.White.copy(alpha = 0.92f), style = Stroke(width = 2.dp.toPx()))
                        val handle = 7.dp.toPx()
                        for (i in 0 until 4) {
                            val pt = point(i)
                            drawCircle(Color.White, radius = handle, center = pt)
                            drawCircle(Color(0xFF2F6BFF), radius = handle * 0.55f, center = pt)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (!usable) {
                    Text(
                        "四角当前形状不可用（过小或交叉），请把四个点拖成一个正常的凸四边形。",
                        fontSize = 11.sp, lineHeight = 16.sp, color = p.accent
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassPrimaryButton(
                        text = "确认矫正",
                        enabled = usable,
                        onClick = { onConfirm(corners) }
                    )
                    GlassPillButton(
                        text = "重置",
                        onClick = { corners = initial }
                    )
                    GlassPillButton(text = "取消", onClick = onDismiss)
                }
            }
        }
    }
}

/**
 * 0.4.26：按四角做透视变换（Matrix.setPolyToPoly 四点）+ 输出尺寸限制，
 * 纯本地实现，不依赖 Google Play Services。
 */
internal fun warpPerspective(
    source: Bitmap,
    corners: PerspectiveCorners,
    maxSide: Int = 2048
): Bitmap? {
    if (source.isRecycled || !PerspectiveCrop.isUsable(corners)) return null
    val (outW, outH) = PerspectiveCrop.outputSize(corners, source.width, source.height, maxSide)
    val n = corners.toPoints()
    val srcPts = floatArrayOf(
        n[0] * source.width, n[1] * source.height,
        n[2] * source.width, n[3] * source.height,
        n[4] * source.width, n[5] * source.height,
        n[6] * source.width, n[7] * source.height
    )
    val dstPts = floatArrayOf(
        0f, 0f,
        outW.toFloat() - 1f, 0f,
        outW.toFloat() - 1f, outH.toFloat() - 1f,
        0f, outH.toFloat() - 1f
    )
    val matrix = Matrix()
    if (!matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)) return null
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    return out
}
