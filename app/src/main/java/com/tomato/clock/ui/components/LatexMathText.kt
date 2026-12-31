package com.tomato.clock.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
 * - 0.4.60：`allowHorizontalScroll=true` 时（重点公式框）按公式自然宽度排版并上报宽度，
 *   超出容器宽度就放进横向滚动容器，可左右滑动看完整公式，同时保留父级纵向滚动。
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
    activeMarkCount: Int = marks.size,
    allowHorizontalScroll: Boolean = false,
    /** 0.4.64：scrollX 混合模式——文本段落按容器宽折行，只有超宽公式撑开自然宽度供左右滑动 */
    wrapText: Boolean = false,
    onHorizontalOverflow: (Boolean) -> Unit = {},
    /** 0.4.73：覆盖墨色（如当前讲解行用强调色），null 用主题墨色 */
    inkColor: String? = null
) {
    val density = LocalDensity.current
    val scale = density.fontScale
    var webRef by remember { mutableStateOf<WebView?>(null) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val activeRef = remember { mutableIntStateOf(activeMarkCount) }
    activeRef.intValue = activeMarkCount
    val overflowCb by rememberUpdatedState(onHorizontalOverflow)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val maxW = maxWidth
        val html = remember(text, dark, fontSize, lineHeight, scale, marks, allowHorizontalScroll, wrapText, maxW, inkColor) {
            LatexHtml.page(
                text = text,
                dark = dark,
                fontSizePx = fontSize.value * scale,
                lineHeightPx = lineHeight.value * scale,
                marks = marks,
                scrollX = allowHorizontalScroll,
                wrapWidthPx = if (wrapText) maxW.value else 0f,
                inkOverride = inkColor
            )
        }
        // 0.4.64：切换内容时高度清零，不再沿用旧公式/旧步骤的容器高度（避免白闪与连续跳变）
        var heightDp by remember(html) { mutableStateOf(0) }
        // 按 html 重置自然宽度，避免切换步骤时沿用上一条超长公式的宽度
        var widthPx by remember(html) { mutableStateOf(0) }
        // 批注随讲解逐条出现：不重载页面，只通知页面显示前 N 条
        LaunchedEffect(activeMarkCount, html) {
            webRef?.evaluateJavascript(
                "window.__xikeSetMarks&&window.__xikeSetMarks($activeMarkCount)",
                null
            )
        }

        val naturalW = if (allowHorizontalScroll && widthPx > 0) widthPx.coerceAtMost(12000).dp else null
        val desiredW = if (naturalW != null) maxOf(maxW, naturalW) else maxW
        val overflow = naturalW != null && naturalW > maxW + 0.5.dp
        // 0.4.65：横向滚动偏移按 html 重建——上一条公式滑到中段后，下一条公式从头显示
        val scrollState = remember(html) { ScrollState(0) }
        LaunchedEffect(overflow) { overflowCb(overflow) }
        Box(
            Modifier.fillMaxWidth().then(
                if (allowHorizontalScroll) {
                    Modifier.horizontalScroll(scrollState, enabled = overflow)
                } else {
                    Modifier
                }
            )
        ) {
            // 0.4.70：公式框默认高度 46dp → 76dp，测量完成前/公式行高较大时不再被裁切遮挡
            Box(Modifier.width(desiredW).height(if (heightDp > 0) heightDp.dp else 76.dp)) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = if (heightDp > 0) 1f else 0f },
                    factory = { ctx ->
                        // 0.4.66：从共享池取 WebView（复用实例只重挂 KaTeX 页面），不再每段公式新建一个
                        LatexWebViewPool.acquire(ctx).apply {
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
                                LatexBridge(
                                    handler,
                                    onHeight = { h -> if (h > 0) heightDp = h },
                                    onWidth = { w -> if (w > 0) widthPx = w }
                                ),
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
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            // 0.4.66：归还共享池而不是 destroy——滚动重建/页面切换时复用，不再反复冷启动白屏
            webRef?.let { LatexWebViewPool.release(it) }
            webRef = null
        }
    }
}

/**
 * 0.4.66：LaTeX 公式 WebView 共享池（上限 4 个）。
 * - 用 [MutableContextWrapper] 创建，复用时重绑当前 context，避免跨 Activity 泄漏；
 * - acquire 时先从旧父级摘除；release 时脱离父级、context 退回 application 再入池，超上限才 destroy；
 * - 复用实例的 webViewClient / JS Bridge 在每次 factory 里重新注册，回调始终指向当前组合。
 */
private object LatexWebViewPool {
    private const val MAX_POOL = 4
    private val pool = ArrayDeque<WebView>()

    fun acquire(context: android.content.Context): WebView {
        val reused = synchronized(pool) { pool.removeFirstOrNull() }
        if (reused != null) {
            (reused.parent as? android.view.ViewGroup)?.removeView(reused)
            (reused.context as? android.content.MutableContextWrapper)?.baseContext = context
            return reused
        }
        return WebView(android.content.MutableContextWrapper(context)).apply {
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
            // 触摸交给外层 Compose：纵向给父列表，横向给 horizontalScroll，WebView 自己不抢手势
            setOnTouchListener { _, _ -> true }
        }
    }

    fun release(wv: WebView) {
        (wv.parent as? android.view.ViewGroup)?.removeView(wv)
        (wv.context as? android.content.MutableContextWrapper)?.baseContext = wv.context.applicationContext
        synchronized(pool) {
            if (pool.size < MAX_POOL) pool.addLast(wv) else wv.destroy()
        }
    }
}

/** JS Bridge：页面渲染完成后把内容高度/自然宽度（CSS px ≈ dp）回传给 Compose。 */
class LatexBridge internal constructor(
    private val handler: Handler,
    private val onHeight: (Int) -> Unit,
    private val onWidth: (Int) -> Unit = {}
) {
    @JavascriptInterface
    fun setHeight(px: Int) {
        handler.post { onHeight(px) }
    }

    @JavascriptInterface
    fun setWidth(px: Int) {
        handler.post { onWidth(px) }
    }
}
