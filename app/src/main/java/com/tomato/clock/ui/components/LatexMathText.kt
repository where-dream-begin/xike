package com.tomato.clock.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebViewClient
import com.tomato.clock.domain.lecture.LatexHtml
import com.tomato.clock.domain.lecture.LectureMark
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 0.4.32：基于本地 KaTeX（assets/katex）的完整 LaTeX 公式排版组件。
 *
 * - 离线运行，不请求网络（blockNetworkLoads=true），字体与脚本随包内置
 * - 自动高度：页面渲染完成后通过 JS Bridge 上报内容高度，容器随之伸缩
 * - 不拦截触摸事件，父级滚动列表可正常滑动
 * - 公式/文本混合内容（Markdown-lite）整段一次渲染
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LatexMathText(
    text: String,
    modifier: Modifier = Modifier,
    dark: Boolean = rememberGlassPalette().isDark,
    fontSize: TextUnit = 15.sp,
    lineHeight: TextUnit = 24.sp,
    marks: List<LectureMark> = emptyList(),
    activeMarkCount: Int = marks.size
) {
    val density = LocalDensity.current
    val scale = density.fontScale
    val html = remember(text, dark, fontSize, lineHeight, scale, marks) {
        LatexHtml.page(
            text = text,
            dark = dark,
            fontSizePx = fontSize.value * scale,
            lineHeightPx = lineHeight.value * scale,
            marks = marks
        )
    }
    var heightDp by remember { mutableStateOf(0) }
    var webRef by remember { mutableStateOf<WebView?>(null) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val activeRef = remember { androidx.compose.runtime.mutableIntStateOf(activeMarkCount) }
    activeRef.intValue = activeMarkCount
    // 批注随讲解逐条出现：不重载页面，只通知页面显示前 N 条
    LaunchedEffect(activeMarkCount, html) {
        webRef?.evaluateJavascript(
            "window.__xikeSetMarks&&window.__xikeSetMarks($activeMarkCount)",
            null
        )
    }

    Box(modifier.fillMaxWidth().height(if (heightDp > 0) heightDp.dp else 46.dp)) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = if (heightDp > 0) 1f else 0f },
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(AndroidColor.TRANSPARENT)
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = true
                    settings.domStorageEnabled = false
                    @Suppress("DEPRECATION")
                    settings.blockNetworkLoads = true
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    isFocusable = false
                    setOnTouchListener { _, _ -> true }
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            view?.evaluateJavascript(
                                "window.__xikeSetMarks&&window.__xikeSetMarks(${activeRef.intValue})",
                                null
                            )
                        }
                    }
                    addJavascriptInterface(
                        LatexBridge(handler) { h -> if (h > 0) heightDp = h },
                        "LatexBridge"
                    )
                    tag = html
                    loadDataWithBaseURL("file:///android_asset/katex/", html, "text/html", "utf-8", null)
                    webRef = this
                }
            },
            update = { wv ->
                if (wv.tag != html) {
                    wv.tag = html
                    wv.loadDataWithBaseURL("file:///android_asset/katex/", html, "text/html", "utf-8", null)
                }
            }
        )
    }
    DisposableEffect(Unit) {
        onDispose {
            webRef?.destroy()
            webRef = null
        }
    }
}

/** JS Bridge：页面渲染完成后把内容高度（CSS px ≈ dp）回传给 Compose。 */
class LatexBridge internal constructor(
    private val handler: Handler,
    private val onHeight: (Int) -> Unit
) {
    @JavascriptInterface
    fun setHeight(px: Int) {
        handler.post { onHeight(px) }
    }
}
