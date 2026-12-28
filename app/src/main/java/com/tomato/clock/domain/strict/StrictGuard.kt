package com.tomato.clock.domain.strict

/**
 * 0.4.3 严格模式「最高等级」的放行判定（纯函数，便于单测）。
 *
 * 原则：锁定时只有三类可以留在前台——习刻自己、系统界面（状态栏/权限弹窗/来电）、输入法。
 * 桌面、最近任务里的其他应用、系统设置一律拉回习刻；要真正离开，只能先在应用内关闭严格模式开关。
 */
object StrictGuard {

    /** 无论如何都放行的系统包（权限弹窗/状态栏/来电界面由 systemui 承载） */
    val SYSTEM_ALLOWED = setOf(
        "com.tomato.clock",
        "android",
        "com.android.systemui",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.emergency"
    )

    /** 当前是否该把这个前台应用拉回习刻 */
    fun shouldPullBack(
        locked: Boolean,
        foregroundPackage: String,
        imePackages: Set<String> = emptySet(),
        /** 应用内刚 launch 了系统文件选择器 / 拍照，短时间内放行承载选择器的系统界面 */
        externalPickerActive: Boolean = false,
        /** 0.4.9：白名单应用。严格模式只拦未加入白名单的应用，不是把所有第三方都拦掉。 */
        whitelistPackages: Set<String> = emptySet()
    ): Boolean {
        if (!locked) return false
        val pkg = foregroundPackage.trim()
        if (pkg.isEmpty()) return false
        if (pkg in SYSTEM_ALLOWED) return false
        if (pkg in imePackages) return false
        if (pkg in whitelistPackages) return false
        if (externalPickerActive && pkg in EXTERNAL_PICKER_PACKAGES) return false
        return true
    }

    /** 文件选择器的常见系统包（各厂商文件管理/相册），仅在应用内上传的放行窗口内生效。 */
    val EXTERNAL_PICKER_PACKAGES = setOf(
        "com.android.documentsui", "com.google.android.documentsui",
        "com.android.providers.media.module", "com.google.android.providers.media.module",
        "com.android.externalstorage", "com.android.fileexplorer", "com.miui.fileexplorer",
        "com.miui.gallery", "com.android.camera", "com.miui.camera"
    )

    /** 锁定时给用户看的一句话（卡片/弹窗共用） */
    fun lockNotice(pendingCount: Int): String =
        "已锁定：今日还剩 $pendingCount 条待办。白名单应用可正常使用；桌面、未加入白名单的应用和系统设置会被立即拉回。"
}
