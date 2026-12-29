package com.tomato.clock.service.eyecare

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import com.tomato.clock.di.appContainer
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
                if (!enabled) {
                    hideOverlay()
                } else if (lastExternalPackage.isNotBlank() && lastExternalPackage != packageName) {
                    showOverlay(reduceContrast)
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()?.trim().orEmpty()
        if (pkg.isEmpty()) return
        // 输入法弹窗不算切换应用，保持当前遮罩状态
        if (pkg in imePackages) return
        lastExternalPackage = pkg
        if (!enabled) {
            hideOverlay()
            return
        }
        if (pkg == packageName) {
            hideOverlay()
            return
        }
        showOverlay(reduceContrast)
    }

    private fun showOverlay(reduceContrast: Boolean) {
        if (!Settings.canDrawOverlays(applicationContext)) {
            hideOverlay()
            return
        }
        val existing = overlayView
        if (existing != null) {
            if (overlayContrast != reduceContrast) {
                existing.setBackgroundColor(overlayColor(reduceContrast))
                overlayContrast = reduceContrast
            }
            return
        }
        val wm = applicationContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val view = View(applicationContext).apply {
            setBackgroundColor(overlayColor(reduceContrast))
            isClickable = false
            isFocusable = false
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val added = runCatching { wm.addView(view, params) }.isSuccess
        if (added) {
            overlayView = view
            overlayContrast = reduceContrast
        }
    }

    /** 半透明中性灰：alpha 压低亮度并弱化色彩感知；降低对比度档再略加重。 */
    private fun overlayColor(reduceContrast: Boolean): Int =
        Color.argb(if (reduceContrast) 0x58 else 0x3C, 0x80, 0x80, 0x80)

    private fun hideOverlay() {
        val view = overlayView ?: return
        val wm = applicationContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        runCatching { wm?.removeView(view) }
        overlayView = null
        overlayContrast = null
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        hideOverlay()
        runCatching { unregisterReceiver(screenReceiver) }
        scope.cancel()
        super.onDestroy()
    }
}
