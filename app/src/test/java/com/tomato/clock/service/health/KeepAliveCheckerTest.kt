package com.tomato.clock.service.health

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeepAliveCheckerTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun item(id: String): KeepAliveItem =
        KeepAliveChecker(context).check().first { it.id == id }

    @Test
    fun notificationsGrantedOnApi33() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifications = item("notifications")
        assertTrue(notifications.satisfied)
        assertEquals(KeepAliveAction.NONE, notifications.action)
    }

    @Test
    fun notificationsDeniedOnApi33() {
        // Robolectric 默认不授予 POST_NOTIFICATIONS
        val notifications = item("notifications")
        assertFalse(notifications.satisfied)
        assertEquals(KeepAliveAction.REQUEST_NOTIFICATIONS, notifications.action)
    }

    @Test
    fun exactAlarmDeniedOnApi34() {
        // Robolectric SDK 34 下 canScheduleExactAlarms 默认 false → 降级引导
        val exact = item("exact_alarm")
        assertFalse(exact.satisfied)
        assertEquals(KeepAliveAction.OPEN_EXACT_ALARM_SETTINGS, exact.action)
    }

    @Test
    fun autostartOnStockRom() {
        // Robolectric 厂商为 robolectric（非国产名单）→ 视为已通过
        val autostart = item("autostart")
        assertTrue(autostart.satisfied)
        assertEquals(KeepAliveAction.NONE, autostart.action)
    }

    @Test
    fun check_returnsFourItems() {
        val items = KeepAliveChecker(context).check()
        assertEquals(4, items.size)
        assertEquals(listOf("notifications", "exact_alarm", "battery", "autostart"), items.map { it.id })
    }
}
