package com.tomato.clock.service.eyecare

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.eyecare.EyeCarePairingParser
import com.tomato.clock.domain.eyecare.EyeCareSystemGray
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 0.4.47 护眼灰度模式的前台感知 + 其他应用遮罩：
 *  - 仅监听 TYPE_WINDOW_STATE_CHANGED 获取前台包名（实时、无需 QUERY_ALL_PACKAGES，不读界面文字）；
 *  - 本应用在前台 → 不铺遮罩（本应用灰度由 MainActivity 的 ColorMatrix 完成，避免二次压暗）；
 *  - 其他应用在前台 → 用 SYSTEM_ALERT_WINDOW 的 TYPE_APPLICATION_OVERLAY 全屏半透明中性灰遮罩，
 *    FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE 保证不拦截任何点击与输入；
 *  - 系统限制普通应用无法改写其他应用的像素，因此其他应用侧采用「半透明灰层」模拟降饱和/降对比。
 */
class EyeCareAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var reduceContrast: Boolean = false

    @Volatile
    private var lastExternalPackage: String = ""

    private var imePackages: Set<String> = emptySet()

    private var overlayView: View? = null
    private var overlayContrast: Boolean? = null

    // 0.4.50：一键授权系统级灰度期间，自动在开发者选项/无线调试页导航并读取配对码
    private val handler = Handler(Looper.getMainLooper())
    private val setupScanRunnable = Runnable { scanSetupUi() }
    private var lastActionAt = 0L
    private var wirelessToggleAt = 0L
    private var pairEntryClickedAt = 0L
    private var setupScrollAttempts = 0
    private var backPressedForPairDialog = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> hideOverlay()
                Intent.ACTION_SCREEN_ON -> {
                    if (enabled && lastExternalPackage.isNotBlank() && lastExternalPackage != packageName) {
                        showOverlay(reduceContrast)
                    }
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        imePackages = runCatching {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.mapNotNull { it.packageName }.toSet()
        }.getOrDefault(emptySet())
        runCatching {
            registerReceiver(
                screenReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                }
            )
        }
        val container = applicationContext.appContainer
        scope.launch {
            container.settingsRepository.settings.collect { s ->
                enabled = s.eyeCareEnabled
                reduceContrast = s.eyeCareReduceContrast
                if (!enabled || container.eyeCareSetupManager.isRunning || isSystemGrayActive()) {
                    hideOverlay()
                } else if (lastExternalPackage.isNotBlank() && lastExternalPackage != packageName) {
                    showOverlay(reduceContrast)
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val rawPkg = event.packageName?.toString()?.trim().orEmpty()
        val setupManager = runCatching { applicationContext.appContainer.eyeCareSetupManager }.getOrNull()
        if (setupManager != null && setupManager.isRunning) {
            // 0.4.50：自动授权系统级灰度期间不铺遮罩，只关注系统设置页
            hideOverlay()
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            ) {
                if (rawPkg == "com.android.settings" || rawPkg == "com.android.systemui" ||
                    rawPkg.contains("settings", ignoreCase = true)
                ) {
                    scheduleSetupScan(250L)
                }
            }
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = rawPkg
        if (pkg.isEmpty()) return
        // 输入法弹窗不算切换应用，保持当前遮罩状态
        if (pkg in imePackages) return
        if (pkg == packageName) {
            // 0.4.49：区分「习刻自己的 Activity 回到前台」与「自己刚添加的遮罩窗口触发的窗口事件」。
            // 以前只要包名是自己就隐藏遮罩，导致每次添加遮罩立刻被自己的窗口事件删掉/抖动；
            // 现在只有真正的 Activity（className 以包名开头）回到前台才隐藏，遮罩自身事件直接忽略。
            val cls = event.className?.toString().orEmpty()
            if (cls.startsWith(packageName) || cls.contains("MainActivity")) {
                lastExternalPackage = ""
                hideOverlay()
            }
            return
        }
        lastExternalPackage = pkg
        if (!enabled || isSystemGrayActive()) {
            hideOverlay()
            return
        }
        showOverlay(reduceContrast)
    }

    private fun isSystemGrayActive(): Boolean =
        EyeCareSystemGray.isSystemGrayscaleOn(applicationContext)

    private fun showOverlay(reduceContrast: Boolean) {
        // 系统级真灰度生效时无需遮罩（否则会二次压暗），也不在自动授权期间显示
        if (isSystemGrayActive()) {
            hideOverlay()
            return
        }
        val setupManager = runCatching { applicationContext.appContainer.eyeCareSetupManager }.getOrNull()
        if (setupManager != null && setupManager.isRunning) {
            hideOverlay()
            return
        }
        if (!Settings.canDrawOverlays(applicationContext)) {
            hideOverlay()
            return
        }
        val wm = applicationContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val existing = overlayView
        if (existing != null) {
            if (overlayContrast != reduceContrast) {
                runCatching { wm.updateViewLayout(existing, overlayParams(reduceContrast)) }
                    .onFailure { hideOverlay() }
                    .onSuccess { overlayContrast = reduceContrast }
            }
            return
        }
        val view = View(applicationContext).apply {
            // 纯中性灰 + 窗口 alpha 控制轻重：整体不透明度始终 < 0.8，
            // 避免 Android 12+ 的「不可信触摸遮挡」把其他应用的点击全部拦截。
            setBackgroundColor(OVERLAY_COLOR)
            isClickable = false
            isFocusable = false
            isLongClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val params = overlayParams(reduceContrast)
        val added = runCatching { wm.addView(view, params) }
            .onFailure { android.util.Log.w("EyeCare", "add overlay failed: ${it.message}") }
            .isSuccess
        if (added) {
            overlayView = view
            overlayContrast = reduceContrast
        }
    }

    /**
     * 0.4.49：全屏纯视觉遮罩参数。
     * 关键点：
     *  - FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL：不拦截点击、按键与焦点；
     *  - 不透明度放到 LayoutParams.alpha（0.24 / 0.34，远低于系统 0.8 阈值），
     *    不再用背景色 alpha + 默认 alpha=1.0，否则系统会判定为遮挡窗口并可能拦截其他应用触摸；
     *  - 去掉 FLAG_LAYOUT_NO_LIMITS，避免覆盖手势导航区引发误触/无法操作。
     */
    private fun overlayParams(reduceContrast: Boolean): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = if (reduceContrast) 0.34f else 0.24f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

    private fun hideOverlay() {
        val view = overlayView ?: return
        val wm = applicationContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        runCatching { wm?.removeView(view) }
        overlayView = null
        overlayContrast = null
    }

    // ------------------------------------------------------------------
    // 0.4.50：一键授权系统级灰度的设置页自动化（仅 EyeCareSetupManager.isRunning 时运行）
    // ------------------------------------------------------------------

    private fun scheduleSetupScan(delayMs: Long = 250L) {
        handler.removeCallbacks(setupScanRunnable)
        handler.postDelayed(setupScanRunnable, delayMs)
    }

    private fun resetSetupScanGuards() {
        handler.removeCallbacks(setupScanRunnable)
        setupScrollAttempts = 0
        lastActionAt = 0L
        wirelessToggleAt = 0L
        pairEntryClickedAt = 0L
        backPressedForPairDialog = false
    }

    private fun scanSetupUi() {
        val manager = runCatching { applicationContext.appContainer.eyeCareSetupManager }.getOrNull() ?: return
        if (!manager.isRunning) {
            resetSetupScanGuards()
            return
        }
        val root = runCatching { rootInActiveWindow }.getOrNull()
        if (root == null) {
            scheduleSetupScan(450L)
            return
        }
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg != "com.android.settings" && pkg != "com.android.systemui" && !pkg.contains("settings", ignoreCase = true)) return
        val nodes = collectNodes(root)
        val texts = collectTexts(nodes)
        val allText = texts.joinToString("\n")
        val now = SystemClock.elapsedRealtime()

        if (manager.waitingPairInfo) {
            val info = EyeCarePairingParser.parsePairingDialog(texts)
            if (info != null) {
                manager.onPairingDetected(info.address, info.code)
                return
            }
            // 配对弹窗已打开但文本还没渲染完 → 等一会儿，不要误点别的入口
            if (texts.any { it == "配对码" || it.equals("Pairing code", ignoreCase = true) }) {
                scheduleSetupScan(350L)
                return
            }
        }

        if (manager.waitingConnectInfo) {
            if (manager.pairDialogShouldClose) {
                val stillDialog = EyeCarePairingParser.parsePairingDialog(texts) != null ||
                    texts.any { it == "配对码" || it.equals("Pairing code", ignoreCase = true) }
                if (stillDialog) {
                    if (!backPressedForPairDialog && now - lastActionAt > 400L) {
                        backPressedForPairDialog = true
                        lastActionAt = now
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        scheduleSetupScan(600L)
                    }
                    return
                }
            }
            EyeCarePairingParser.extractConnectAddress(texts)?.let { addr ->
                manager.onConnectDetected(addr)
                return
            }
            scheduleSetupScan(600L)
            return
        }

        if (!manager.waitingPairInfo) return

        // 1) 无线调试主页面
        if (EyeCarePairingParser.isWirelessDebuggingPage(texts)) {
            if (EyeCarePairingParser.isWlanUnavailable(texts)) {
                manager.failFromUi("无线调试需要连接 WLAN，请先连接 Wi-Fi 后重试")
                return
            }
            val switchNode = nodes.firstOrNull { n ->
                n.isCheckable && (
                    n.contentDescription?.toString().orEmpty().contains("无线调试") ||
                        n.text?.toString().orEmpty().contains("无线调试")
                    )
            } ?: nodes.firstOrNull { n ->
                n.isCheckable && n.className?.toString().orEmpty().contains("Switch")
            }
            if (switchNode == null) {
                scheduleSetupScan(500L)
                return
            }
            if (!switchNode.isChecked) {
                if (now - wirelessToggleAt > 1200L) {
                    wirelessToggleAt = now
                    lastActionAt = now
                    clickNode(switchNode)
                    scheduleSetupScan(800L)
                } else {
                    scheduleSetupScan(500L)
                }
                return
            }
            // 已开启无线调试：点击「输入配对码配对设备 / 使用配对码配对设备」
            val entry = nodes.firstOrNull { n ->
                val label = n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty()
                label.contains("配对码") && n.isEnabled
            }
            if (entry != null && now - pairEntryClickedAt > 3000L && now - lastActionAt > 500L) {
                pairEntryClickedAt = now
                lastActionAt = now
                clickNode(entry)
            }
            scheduleSetupScan(700L)
            return
        }

        // 2) 开发者选项列表页 → 找「无线调试」，找不到就向下滚动
        if (EyeCarePairingParser.isDeveloperOptionsPage(texts)) {
            val entry = nodes.firstOrNull { n ->
                n.text?.toString()?.trim() == "无线调试" ||
                    n.contentDescription?.toString().orEmpty().contains("无线调试")
            }
            if (entry != null) {
                if (now - lastActionAt > 600L) {
                    lastActionAt = now
                    clickNode(entry)
                    scheduleSetupScan(900L)
                } else {
                    scheduleSetupScan(400L)
                }
                return
            }
            if (now - lastActionAt > 450L) {
                if (setupScrollAttempts >= 12) {
                    manager.failFromUi("未找到无线调试入口：请确认开发者选项已开启")
                    return
                }
                val scrollable = nodes.firstOrNull { it.isScrollable }
                if (scrollable != null && scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    setupScrollAttempts++
                    lastActionAt = now
                    scheduleSetupScan(500L)
                } else {
                    scheduleSetupScan(600L)
                }
            }
            return
        }

        // 3) 其它系统确认弹窗：等用户点「同意 / 允许」，稍后再扫描
        if (allText.contains("配对码") || allText.contains("无线调试") || allText.contains("开发者选项")) {
            scheduleSetupScan(500L)
        }
    }

    private fun collectNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 30 || out.size >= 600) return
            out += node
            val count = node.childCount
            for (i in 0 until count) visit(node.getChild(i), depth + 1)
        }
        visit(root, 0)
        return out
    }

    private fun collectTexts(nodes: List<AccessibilityNodeInfo>): List<String> {
        val out = ArrayList<String>()
        for (n in nodes) {
            n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
            n.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
        }
        return out
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var steps = 0
        while (cur != null && steps < 6) {
            val current: AccessibilityNodeInfo = cur
            if (current.isClickable && current.isEnabled) {
                if (runCatching { current.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) {
                    return true
                }
            }
            cur = runCatching { current.parent }.getOrNull() ?: break
            steps++
        }
        return false
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        hideOverlay()
        resetSetupScanGuards()
        runCatching { unregisterReceiver(screenReceiver) }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** 遮罩底色：纯中性灰，不透明度由 LayoutParams.alpha 控制 */
        private const val OVERLAY_COLOR = 0xFF808080.toInt()
    }
}
