package com.tomato.clock.domain.eyecare

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * 0.4.50：方案 A —— 通过 WRITE_SECURE_SETTINGS 写入系统级灰度（色彩校正 - 全色盲/灰度），
 * 对全设备（本应用 + 桌面 + 其他应用）生效，无需悬浮遮罩与 Compose 灰度滤镜。
 * 权限可通过 Termux 自动授权流程（EyeCareSetupManager）获取；无权限时由调用方降级到遮罩方案。
 */
object EyeCareSystemGray {

    const val PERMISSION = Manifest.permission.WRITE_SECURE_SETTINGS
    private const val KEY_ENABLED = "accessibility_display_daltonizer_enabled"
    private const val KEY_TYPE = "accessibility_display_daltonizer"
    /** AOSP Daltonizer：0 = Monochromacy（全色盲/灰度） */
    private const val COLOR_MONOCHROMATIC = 0
    private const val PREFS = "eye_care_system_gray"
    private const val PREF_SAVED = "saved"
    private const val PREF_ORIG_ENABLED = "orig_enabled"
    private const val PREF_ORIG_TYPE = "orig_type"

    fun hasPermission(context: Context): Boolean =
        runCatching {
            context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    fun isSystemGrayscaleOn(context: Context): Boolean = runCatching {
        Settings.Secure.getInt(context.contentResolver, KEY_ENABLED, 0) == 1 &&
            Settings.Secure.getInt(context.contentResolver, KEY_TYPE, 0) == COLOR_MONOCHROMATIC
    }.getOrDefault(false)

    /**
     * 开启/关闭系统级灰度。无权限或写入失败返回 false，不抛异常。
     * 首次开启前记录用户原有色彩校正配置，关闭时恢复，避免覆盖用户的系统设置。
     */
    fun setSystemGrayscale(context: Context, enabled: Boolean): Boolean {
        return try {
            val cr = context.contentResolver
            if (enabled) {
                if (!hasPermission(context)) return false
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (!prefs.getBoolean(PREF_SAVED, false)) {
                    prefs.edit()
                        .putBoolean(PREF_SAVED, true)
                        .putInt(PREF_ORIG_ENABLED, Settings.Secure.getInt(cr, KEY_ENABLED, 0))
                        .putInt(PREF_ORIG_TYPE, Settings.Secure.getInt(cr, KEY_TYPE, -1))
                        .apply()
                }
                val okType = Settings.Secure.putInt(cr, KEY_TYPE, COLOR_MONOCHROMATIC)
                val okEnabled = Settings.Secure.putInt(cr, KEY_ENABLED, 1)
                okType && okEnabled
            } else {
                if (!hasPermission(context)) return false
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val saved = prefs.getBoolean(PREF_SAVED, false)
                // 没由本应用改过系统色彩校正时不要动它，避免覆盖用户自己开的系统灰度/色盲模式
                if (!saved) return true
                val origEnabled = prefs.getInt(PREF_ORIG_ENABLED, 0)
                val origType = prefs.getInt(PREF_ORIG_TYPE, -1)
                val okEnabled = Settings.Secure.putInt(cr, KEY_ENABLED, origEnabled)
                if (origType >= 0) Settings.Secure.putInt(cr, KEY_TYPE, origType)
                prefs.edit().clear().apply()
                okEnabled
            }
        } catch (_: SecurityException) {
            false
        } catch (_: Throwable) {
            false
        }
    }
}
