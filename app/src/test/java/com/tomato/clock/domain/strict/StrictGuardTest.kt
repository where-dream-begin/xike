package com.tomato.clock.domain.strict

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrictGuardTest {

    private val ime = setOf("com.sohu.inputmethod.sogou", "com.baidu.input")

    @Test
    fun unlockedNeverPullsBack() {
        assertFalse(StrictGuard.shouldPullBack(false, "com.miui.home", ime))
        assertFalse(StrictGuard.shouldPullBack(false, "com.tencent.mm", ime))
    }

    @Test
    fun launcherAndOtherAppsAreBlockedWhileLocked() {
        assertTrue(StrictGuard.shouldPullBack(true, "com.miui.home", ime))
        assertTrue(StrictGuard.shouldPullBack(true, "com.tencent.mm", ime))
        assertTrue(StrictGuard.shouldPullBack(true, "com.android.settings", ime))
    }

    @Test
    fun ownAppAndSystemSurfacesAreAllowed() {
        assertFalse(StrictGuard.shouldPullBack(true, "com.tomato.clock", ime))
        assertFalse(StrictGuard.shouldPullBack(true, "com.android.systemui", ime))
        assertFalse(StrictGuard.shouldPullBack(true, "com.android.permissioncontroller", ime))
        assertFalse(StrictGuard.shouldPullBack(true, "com.google.android.permissioncontroller", ime))
    }

    @Test
    fun inputMethodsAreAllowed() {
        assertFalse(StrictGuard.shouldPullBack(true, "com.baidu.input", ime))
        assertTrue(StrictGuard.shouldPullBack(true, "com.baidu.input", emptySet()))
    }

    @Test
    fun emptyPackageIsIgnored() {
        assertFalse(StrictGuard.shouldPullBack(true, "", ime))
        assertFalse(StrictGuard.shouldPullBack(true, "   ", ime))
    }

    @Test
    fun noticeMentionsRemainingCount() {
        assertTrue(StrictGuard.lockNotice(3).contains("3"))
    }

    @Test
    fun filePickerIsAllowedOnlyDuringUploadWindow() {
        assertTrue(StrictGuard.shouldPullBack(true, "com.android.documentsui", ime))
        assertFalse(StrictGuard.shouldPullBack(true, "com.android.documentsui", ime, externalPickerActive = true))
        assertFalse(StrictGuard.shouldPullBack(true, "com.google.android.providers.media.module", ime, externalPickerActive = true))
        // 其他聊天/桌面应用不会因上传窗口被放行
        assertTrue(StrictGuard.shouldPullBack(true, "com.tencent.mm", ime, externalPickerActive = true))
    }

    @Test
    fun whitelistAppsAreAllowedAndOtherAppsStillBlocked() {
        val allowed = setOf("com.tencent.mm", "cn.keep")
        assertFalse(StrictGuard.shouldPullBack(true, "com.tencent.mm", ime, whitelistPackages = allowed))
        assertFalse(StrictGuard.shouldPullBack(true, "cn.keep", ime, whitelistPackages = allowed))
        assertTrue(StrictGuard.shouldPullBack(true, "com.miui.home", ime, whitelistPackages = allowed))
        assertTrue(StrictGuard.shouldPullBack(true, "com.android.settings", ime, whitelistPackages = allowed))
    }

    @Test
    fun whitelistPackageWindowIsScopedAndExpires() {
        try {
            StrictExternalFlow.end()
            StrictExternalFlow.beginForPackage("com.tencent.mm", now = 1_000L)
            assertTrue(StrictExternalFlow.hasAllowance(1_100L))
            assertTrue(StrictExternalFlow.isPackageAllowed("com.tencent.mm", 1_100L))
            assertFalse(StrictExternalFlow.isPackageAllowed("com.miui.home", 1_100L))
            assertFalse(StrictExternalFlow.isActive(1_100L))
            assertFalse(StrictExternalFlow.hasAllowance(1_000L + 10 * 60_000L))
            StrictExternalFlow.end()
            assertFalse(StrictExternalFlow.hasAllowance(1_100L))
        } finally { StrictExternalFlow.end() }
    }

    @Test
    fun externalFlowWindowExpiresAndCanBeClosed() {
        try {
            StrictExternalFlow.end()
            StrictExternalFlow.begin(now = 1_000L)
            assertTrue(StrictExternalFlow.isActive(1_100L))
            assertFalse(StrictExternalFlow.isActive(1_000L + 10 * 60_000L))
            StrictExternalFlow.end()
            assertFalse(StrictExternalFlow.isActive(1_100L))
        } finally { StrictExternalFlow.end() }
    }
}
