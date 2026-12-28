package com.tomato.clock.service.strict

import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences

/**
 * 0.4.3 严格模式锁定期间自动开「勿扰」。
 *
 * 需要用户在系统里授予「勿扰权限」（`ACCESS_NOTIFICATION_POLICY`）；没授权时本类全部静默降级，
 * 不影响锁定本身。开启前的免打扰档位会持久化，解锁后原样还原，避免把手机永远留在静音。
 */
object StrictDnd {

    private const val PREFS = "strict_dnd"
    private const val KEY_SAVED_FILTER = "saved_filter"
    private const val NOT_SAVED = -1

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasAccess(context: Context): Boolean = runCatching {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.isNotificationPolicyAccessGranted
    }.getOrDefault(false)

    /** 开勿扰：先记住原档位，再切到「完全静音」。返回是否真正生效 */
    fun enable(context: Context): Boolean {
        if (!hasAccess(context)) return false
        return runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val saved = prefs(context).getInt(KEY_SAVED_FILTER, NOT_SAVED)
            if (saved == NOT_SAVED) {
                prefs(context).edit().putInt(KEY_SAVED_FILTER, nm.currentInterruptionFilter).apply()
            }
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
            true
        }.getOrDefault(false)
    }

    /** 还原到开启前的档位；没有记录（我们没改过勿扰）就什么都不做，避免覆盖用户自己的静音设置 */
    fun restore(context: Context) {
        if (!hasAccess(context)) return
        runCatching {
            val p = prefs(context)
            val saved = p.getInt(KEY_SAVED_FILTER, NOT_SAVED)
            if (saved == NOT_SAVED) return@runCatching
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.setInterruptionFilter(saved)
            p.edit().remove(KEY_SAVED_FILTER).apply()
        }
    }

    /** 解锁后若上次进程被杀导致还停在勿扰，启动时兜底还原 */
    fun restoreIfLeftOver(context: Context) {
        restore(context)
    }
}
