package com.tomato.clock.domain.strict

/**
 * 严格模式下的「文件选择 / 拍照」临时放行窗口。
 * 只由应用内的上传入口在 launch 系统选择器前调用 begin()，返回时 end()；
 * 不会放宽普通桌面/聊天应用。窗口有 10 分钟上限，避免异常退出后一直放行。
 */
object StrictExternalFlow {
    private const val WINDOW_MS = 10 * 60_000L
    @Volatile private var allowUntil = 0L
    @Volatile private var allowedPackage: String? = null
    @Volatile private var packageUntil = 0L

    /** 文件选择器 / 相机等系统界面临时放行（只适用于系统选择器包名，不是任意应用）。 */
    fun begin(now: Long = System.currentTimeMillis()) {
        allowUntil = maxOf(allowUntil, now + WINDOW_MS)
    }

    /**
     * 严格模式下从白名单点开指定应用：暂停屏幕固定并给这个包名一个短时放行窗口，
     * 其它桌面/聊天应用仍会被无障碍守护拉回。返回习刻后调用 [endPackage]。
     */
    fun beginForPackage(packageName: String, now: Long = System.currentTimeMillis()) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        allowedPackage = pkg
        packageUntil = now + WINDOW_MS
    }

    fun endPackage() {
        allowedPackage = null
        packageUntil = 0L
    }

    fun isPackageAllowed(packageName: String, now: Long = System.currentTimeMillis()): Boolean =
        now > 0L && now < packageUntil && packageName.trim() == allowedPackage

    fun end() {
        allowUntil = 0L
        endPackage()
    }

    fun isActive(now: Long = System.currentTimeMillis()): Boolean = now > 0L && now < allowUntil

    /** 当前是否有任一种临时放行（系统选择器或指定白名单应用），用于决定是否触发 ON_STOP 拉回。 */
    fun hasAllowance(now: Long = System.currentTimeMillis()): Boolean =
        isActive(now) || (now > 0L && now < packageUntil && !allowedPackage.isNullOrEmpty())
}
