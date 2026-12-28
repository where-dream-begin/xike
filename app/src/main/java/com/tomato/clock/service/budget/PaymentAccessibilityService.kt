package com.tomato.clock.service.budget

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.budget.PaymentCaptureParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 0.4.2 自动记账通道二：无障碍读取当前窗口文本。
 *
 * 通知被用户关掉（或支付宝/微信不在通知栏提示）时，付款结果页仍然能被读到。
 * 服务配置里用 android:packageNames 限定只监听支付宝与微信两个包，其他应用不读。
 * 读到的文字只在内存里解析，不落库也不上传。
 */
class PaymentAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastText: String = ""
    private var lastAt: Long = 0

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (PaymentCaptureParser.channelOf(pkg) == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return

        val text = collectText(rootInActiveWindow)
        if (text.isBlank()) return
        val now = System.currentTimeMillis()
        // 同一屏内容 3 秒内不重复解析（内容变化的回调非常密集）
        if (text == lastText && now - lastAt < 3_000L) return
        lastText = text
        lastAt = now

        val capture = PaymentCaptureParser.parse(pkg, text) ?: return
        val recorder = applicationContext.appContainer.budgetAutoRecorder
        scope.launch { recorder.record(capture) }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** 广度优先收集窗口内文本，限制节点数与深度，避免卡住支付界面 */
    private fun collectText(root: AccessibilityNodeInfo?): String {
        root ?: return ""
        val sb = StringBuilder()
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val (node, depth) = queue.removeFirst()
            visited++
            node.text?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
            node.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
            if (depth < MAX_DEPTH) {
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it to depth + 1) }
                }
            }
            if (sb.length > MAX_CHARS) break
        }
        return sb.toString()
    }

    private companion object {
        const val MAX_NODES = 160
        const val MAX_DEPTH = 12
        const val MAX_CHARS = 2_000
    }
}
