package com.tomato.clock.domain.whitelist

import android.content.Context
import android.content.Intent

data class InstalledApp(val packageName: String, val label: String)

class AppCatalog(private val context: Context) {

    /** 已安装的可启动应用（依赖 008 T1 的 <queries> 声明；排除自身，去重，按 label 升序） */
    fun installedLaunchableApps(): List<InstalledApp> =
        normalizeApps(
            raw = context.packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            ).map { InstalledApp(it.activityInfo.packageName, it.activityInfo.loadLabel(context.packageManager).toString()) },
            selfPackage = context.packageName
        )

    fun launchIntentOf(packageName: String): Intent? =
        context.packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    companion object {
        /** 纯函数（单测覆盖）：去重（按包名）、排除本 App、label 升序 */
        fun normalizeApps(raw: List<InstalledApp>, selfPackage: String): List<InstalledApp> =
            raw.filter { it.packageName != selfPackage }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
    }
}
