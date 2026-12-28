package com.tomato.clock.service.strict

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import com.tomato.clock.MainActivity
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.strict.StrictGuard
import com.tomato.clock.domain.strict.StrictExternalFlow
import com.tomato.clock.domain.strict.StrictModeGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 0.4.3 严格模式「最高等级」的执行者：只要锁定期间前台切到非白名单应用（桌面、其他 App、
 * 系统设置），立刻把习刻拉回前台。
 *
 * 与 0.4.2 的屏幕固定互补：锁定（LockTask）能挡返回键/Home，但用户仍可从最近任务、通知、
 * 桌面图标跳走；由本服务兜住这些出口。用户要真正离开，只能先在应用内关闭严格模式开关。
 */
class StrictGuardAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var locked: Boolean = false

    /** 白名单是用户明确允许的应用；由同一 Room 数据流维护，随时增删立即生效。 */
    @Volatile
    private var allowedPackages: Set<String> = emptySet()

    private var imePackages: Set<String> = emptySet()

    override fun onServiceConnected() {
        super.onServiceConnected()
        imePackages = runCatching {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.mapNotNull { it.packageName }.toSet()
        }.getOrDefault(emptySet())
        val container = applicationContext.appContainer
        scope.launch {
            combine(
                container.settingsRepository.settings,
                container.pomodoroContainer.todoRepository.observeTodos(),
                container.budgetContainer.whitelistRepository.observeAll()
            ) { settings, todos, whitelist ->
                val now = System.currentTimeMillis()
                Triple(
                    settings.strictModeEnabled && !StrictModeGate.isUnlocked(todos, now),
                    whitelist.mapNotNull { it.packageName?.trim()?.takeIf(String::isNotEmpty) }.toSet(),
                    now
                )
            }.collect { (isLocked, packages, _) ->
                locked = isLocked
                allowedPackages = packages
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!locked) return
        val pkg = event.packageName?.toString() ?: return
        val allowed = allowedPackages + listOfNotNull(pkg.takeIf { StrictExternalFlow.isPackageAllowed(it) })
        if (!StrictGuard.shouldPullBack(true, pkg, imePackages, StrictExternalFlow.isActive(), allowed)) return
        android.util.Log.d("StrictGuard", "pull back from $pkg")
        pullBack()
    }

    private fun pullBack() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        runCatching { startActivity(intent) }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
