package com.tomato.clock.service.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/**
 * 悬浮胶囊（需求 #11/#16）：TYPE_APPLICATION_OVERLAY 小窗，显示 FOCUS 剩余时间，可拖拽，点击回 App。
 * 生命周期由 FocusForegroundService 驱动：show(endAt) / hide()。
 * 降级（000 §9.4）：未授权 SYSTEM_ALERT_WINDOW 时调用方不得调用 show()。
 */
class FocusCapsule(private val context: Context) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var view: TextView? = null
    private var endAtMillis: Long = 0
    private val tickRunnable = object : Runnable {
        override fun run() {
            val v = view ?: return
            val remaining = endAtMillis - System.currentTimeMillis()
            v.text = if (remaining <= 0) "00:00"
            else "%02d:%02d".format(remaining / 60000, (remaining / 1000) % 60)
            handler.postDelayed(this, 1000)
        }
    }

    fun isShowing(): Boolean = view != null

    @SuppressLint("ClickableViewAccessibility")
    fun show(endAtMillis: Long) {
        if (view != null) hide()
        this.endAtMillis = endAtMillis
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24; y = 200
        }
        val tv = TextView(context).apply {
            text = "--:--"
            textSize = 14f
            setTextColor(Color.WHITE)
            val bg = GradientDrawable()
            bg.setColor(0xCCB3341C.toInt())
            bg.cornerRadius = 32f
            background = bg
            setPadding(28, 14, 28, 14)
        }
        // 拖拽 + 点击（位移 < 触摸 slop 视为点击）
        var downX = 0f; var downY = 0f; var startWindowX = 0; var startWindowY = 0
        var moved = false
        tv.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startWindowX = params.x; startWindowY = params.y; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt(); val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) moved = true
                    if (moved) {
                        params.x = startWindowX + dx; params.y = startWindowY + dy
                        windowManager.updateViewLayout(v, params)
                    }
                    moved
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) openApp()
                    false
                }
                else -> false
            }
        }
        // 0.4.18：悬浮窗权限可能在检查与 addView 之间被撤回/被 OEM 拒绝，失败不能让前台服务崩溃
        val added = runCatching { windowManager.addView(tv, params) }.isSuccess
        if (!added) {
            view = null
            return
        }
        view = tv
        tickRunnable.run()
    }

    fun hide() {
        handler.removeCallbacks(tickRunnable)
        view?.let { runCatching { windowManager.removeView(it) } }
        view = null
    }

    private fun openApp() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        intent?.addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
