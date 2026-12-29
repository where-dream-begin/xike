package com.tomato.clock.ui.screens.lecture

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tomato.clock.domain.lecture.CropBox
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.theme.rememberGlassPalette

/** 0.4.17：裁剪框拖拽模式——四角 / 四边 / 整体移动 */
internal enum class CropDrag { MOVE, LEFT, TOP, RIGHT, BOTTOM, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

/** 0.4.17：按拖拽方向更新归一化裁剪框（纯函数，可单测）。 */
internal fun applyCropDrag(box: CropBox, drag: CropDrag, dx: Float, dy: Float): CropBox {
    val min = CropBox.MIN_SPAN
    var l = box.left
    var t = box.top
    var r = box.right
    var b = box.bottom
    when (drag) {
        CropDrag.MOVE -> {
            val w = box.width
            val h = box.height
            l = (l + dx).coerceIn(0f, 1f - w)
            t = (t + dy).coerceIn(0f, 1f - h)
            r = l + w
            b = t + h
        }
        CropDrag.LEFT, CropDrag.TOP_LEFT, CropDrag.BOTTOM_LEFT -> l = (l + dx).coerceIn(0f, r - min)
        CropDrag.RIGHT, CropDrag.TOP_RIGHT, CropDrag.BOTTOM_RIGHT -> r = (r + dx).coerceIn(l + min, 1f)
        else -> Unit
    }
    when (drag) {
        CropDrag.TOP, CropDrag.TOP_LEFT, CropDrag.TOP_RIGHT -> t = (t + dy).coerceIn(0f, b - min)
        CropDrag.BOTTOM, CropDrag.BOTTOM_LEFT, CropDrag.BOTTOM_RIGHT -> b = (b + dy).coerceIn(t + min, 1f)
        else -> Unit
    }
    return CropBox(l, t, r, b).clamped()
}

/**
 * 0.4.17：题目图片预裁框。打开时已自动框住题目内容，可拖动四角 / 四边微调，
 * 也可「自动识别」回到自动框或「整图」取消裁剪。确认后由上层按归一化框裁剪编码。
 */
@Composable
fun LectureCropDialog(
    bitmap: Bitmap,
    autoBox: CropBox,
    onConfirm: (CropBox) -> Unit,
    onUseFull: () -> Unit,
    onDismiss: () -> Unit,
    /** 0.4.26：切到四角透视矫正（斜拍试卷时比矩形裁剪更准）；null = 不提供入口 */
    onPerspective: (() -> Unit)? = null
) {
    val p = rememberGlassPalette()
    var box by remember(bitmap, autoBox) { mutableStateOf(autoBox.clamped()) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    // 图片按 ContentScale.Fit 显示在容器里的实际矩形，裁剪框与手势都基于它换算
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

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        GlassSurface(
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.9f).imePadding(),
            shape = RoundedCornerShape(28.dp),
            strong = true,
            elevated = true
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("裁剪题目区域", fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text(
                    "已自动框出题目区域，可拖动四角或边缘微调；只会把框里的内容交给 AI 读题，手写/边栏杂项可裁掉。",
                    fontSize = 11.5.sp, lineHeight = 18.sp, color = p.muted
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
                        contentDescription = "待裁剪题目图片",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(fitted) {
                                if (fitted.width <= 0f) return@pointerInput
                                val touch = 28.dp.toPx()
                                var drag: CropDrag? = null
                                fun cropRectPx(): Rect {
                                    val b = box
                                    return Rect(
                                        fitted.left + b.left * fitted.width,
                                        fitted.top + b.top * fitted.height,
                                        fitted.left + b.right * fitted.width,
                                        fitted.top + b.bottom * fitted.height
                                    )
                                }
                                fun hit(pos: Offset): CropDrag? {
                                    val r = cropRectPx()
                                    val nearL = (pos.x - r.left).let { kotlin.math.abs(it) } < touch
                                    val nearR = (pos.x - r.right).let { kotlin.math.abs(it) } < touch
                                    val nearT = (pos.y - r.top).let { kotlin.math.abs(it) } < touch
                                    val nearB = (pos.y - r.bottom).let { kotlin.math.abs(it) } < touch
                                    val inX = pos.x in (r.left - touch)..(r.right + touch)
                                    val inY = pos.y in (r.top - touch)..(r.bottom + touch)
                                    return when {
                                        nearL && nearT && inX && inY -> CropDrag.TOP_LEFT
                                        nearR && nearT && inX && inY -> CropDrag.TOP_RIGHT
                                        nearL && nearB && inX && inY -> CropDrag.BOTTOM_LEFT
                                        nearR && nearB && inX && inY -> CropDrag.BOTTOM_RIGHT
                                        nearL && pos.y in r.top..r.bottom -> CropDrag.LEFT
                                        nearR && pos.y in r.top..r.bottom -> CropDrag.RIGHT
                                        nearT && pos.x in r.left..r.right -> CropDrag.TOP
                                        nearB && pos.x in r.left..r.right -> CropDrag.BOTTOM
                                        pos.x in r.left..r.right && pos.y in r.top..r.bottom -> CropDrag.MOVE
                                        else -> null
                                    }
                                }
                                detectDragGestures(
                                    onDragStart = { pos -> drag = hit(pos) },
                                    onDragEnd = { drag = null },
                                    onDragCancel = { drag = null },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val mode = drag ?: return@detectDragGestures
                                        box = applyCropDrag(
                                            box, mode,
                                            dragAmount.x / fitted.width,
                                            dragAmount.y / fitted.height
                                        )
                                    }
                                )
                            }
                    ) {
                        if (fitted.width <= 0f || fitted.height <= 0f) return@Canvas
                        val crop = Rect(
                            fitted.left + box.left * fitted.width,
                            fitted.top + box.top * fitted.height,
                            fitted.left + box.right * fitted.width,
                            fitted.top + box.bottom * fitted.height
                        )
                        // 框外压暗
                        val mask = Color.Black.copy(alpha = 0.58f)
                        drawRect(mask, Offset(fitted.left, fitted.top), Size(fitted.width, (crop.top - fitted.top).coerceAtLeast(0f)))
                        drawRect(mask, Offset(fitted.left, crop.bottom), Size(fitted.width, (fitted.bottom - crop.bottom).coerceAtLeast(0f)))
                        drawRect(mask, Offset(fitted.left, crop.top), Size((crop.left - fitted.left).coerceAtLeast(0f), crop.height.coerceAtLeast(0f)))
                        drawRect(mask, Offset(crop.right, crop.top), Size((fitted.right - crop.right).coerceAtLeast(0f), crop.height.coerceAtLeast(0f)))
                        // 边框与九宫格线
                        val line = Color.White.copy(alpha = 0.92f)
                        val thin = line.copy(alpha = 0.35f)
                        drawRect(line, crop.topLeft, crop.size, style = Stroke(width = 2.dp.toPx()))
                        for (i in 1..2) {
                            val gx = crop.left + crop.width * i / 3f
                            val gy = crop.top + crop.height * i / 3f
                            drawLine(thin, Offset(gx, crop.top), Offset(gx, crop.bottom), 1.dp.toPx())
                            drawLine(thin, Offset(crop.left, gy), Offset(crop.right, gy), 1.dp.toPx())
                        }
                        // 四角拖拽手柄
                        val handle = 6.dp.toPx()
                        listOf(crop.topLeft, crop.topRight, crop.bottomLeft, crop.bottomRight).forEach { pt ->
                            drawCircle(Color.White, radius = handle, center = pt)
                            drawCircle(Color(0xFF2F6BFF), radius = handle * 0.6f, center = pt)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassPillButton(text = "自动识别", onClick = { box = autoBox.clamped() })
                    GlassPillButton(text = "整图", onClick = { box = CropBox.FULL })
                    // 0.4.26：斜拍/书页弯折时改用四角透视矫正
                    if (onPerspective != null) {
                        GlassPillButton(text = "四角透视", onClick = onPerspective)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassPillButton(text = "用整张图", onClick = onUseFull, modifier = Modifier.weight(1f))
                    GlassPrimaryButton(
                        text = "确认裁剪",
                        onClick = { onConfirm(box.clamped()) },
                        modifier = Modifier.weight(1f).height(44.dp)
                    )
                }
            }
        }
    }
}
