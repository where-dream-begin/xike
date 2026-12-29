package com.tomato.clock.service.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.28：手机厂商识别与自启动组件映射（纯逻辑，不依赖真机）。 */
class VendorDetectorTest {

    @Test
    fun detectsMajorChineseOemsAndSubBrands() {
        assertEquals(PhoneVendor.XIAOMI, VendorDetector.detect("Xiaomi", "Redmi"))
        assertEquals(PhoneVendor.XIAOMI, VendorDetector.detect("Xiaomi", "POCO"))
        assertEquals(PhoneVendor.HUAWEI, VendorDetector.detect("HUAWEI", "HUAWEI"))
        assertEquals(PhoneVendor.HONOR, VendorDetector.detect("HONOR", "HONOR"))
        assertEquals(PhoneVendor.OPPO, VendorDetector.detect("OPPO", "OPPO"))
        assertEquals(PhoneVendor.OPPO, VendorDetector.detect("OnePlus", "OnePlus"))
        assertEquals(PhoneVendor.OPPO, VendorDetector.detect("realme", "realme"))
        assertEquals(PhoneVendor.VIVO, VendorDetector.detect("vivo", "vivo"))
        assertEquals(PhoneVendor.VIVO, VendorDetector.detect("vivo", "iQOO"))
        assertEquals(PhoneVendor.MEIZU, VendorDetector.detect("Meizu", "Meizu"))
        assertEquals(PhoneVendor.SAMSUNG, VendorDetector.detect("samsung", "samsung"))
        assertEquals(PhoneVendor.OTHER, VendorDetector.detect("Google", "google"))
    }

    @Test
    fun vendorComponentsExistForOemsThatNeedAutostartConfirm() {
        val needConfirm = PhoneVendor.entries.filter { VendorDetector.requiresAutostartConfirm(it) }
        assertTrue(needConfirm.contains(PhoneVendor.XIAOMI))
        assertTrue(needConfirm.contains(PhoneVendor.OPPO))
        assertTrue(needConfirm.contains(PhoneVendor.VIVO))
        needConfirm.forEach { vendor ->
            assertTrue("$vendor 应至少有一个自启动设置组件", VendorDetector.autostartComponents(vendor).isNotEmpty())
        }
        // 原生 Android / 三星以电池策略为主，不再强制判未通过
        assertFalse(VendorDetector.requiresAutostartConfirm(PhoneVendor.OTHER))
        assertFalse(VendorDetector.requiresAutostartConfirm(PhoneVendor.SAMSUNG))
        assertTrue(VendorDetector.autostartComponents(PhoneVendor.OTHER).isEmpty())
    }

    @Test
    fun vendorSpecificBatterySettingsAndHintsExist() {
        // 0.4.37：国产 ROM 都应有自家电池/后台设置页；原生与 Android 用系统白名单兜底
        assertTrue(VendorDetector.batterySettingsComponents(PhoneVendor.XIAOMI).isNotEmpty())
        assertTrue(VendorDetector.batterySettingsComponents(PhoneVendor.HUAWEI).isNotEmpty())
        assertTrue(VendorDetector.batterySettingsComponents(PhoneVendor.HONOR).isNotEmpty())
        assertTrue(VendorDetector.batterySettingsComponents(PhoneVendor.OPPO).isNotEmpty())
        assertTrue(VendorDetector.batterySettingsComponents(PhoneVendor.VIVO).isNotEmpty())
        assertTrue(VendorDetector.batterySettingsComponents(PhoneVendor.SAMSUNG).isNotEmpty())
        assertTrue(VendorDetector.batterySettingsComponents(PhoneVendor.OTHER).isEmpty())
        PhoneVendor.entries.forEach { vendor ->
            assertTrue("$vendor 应提供后台保活指引", VendorDetector.backgroundHint(vendor).isNotBlank())
        }
        assertTrue(VendorDetector.backgroundHint(PhoneVendor.XIAOMI).contains("省电策略"))
        assertTrue(VendorDetector.backgroundHint(PhoneVendor.OPPO).contains("耗电管理"))
        assertTrue(VendorDetector.backgroundHint(PhoneVendor.VIVO).contains("后台耗电"))
    }
}
