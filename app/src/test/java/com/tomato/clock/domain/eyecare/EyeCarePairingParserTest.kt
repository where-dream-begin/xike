package com.tomato.clock.domain.eyecare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.50：系统无线调试配对码/连接地址解析单测。 */
class EyeCarePairingParserTest {

    @Test
    fun parsesHyperOsPairingDialog() {
        val texts = listOf(
            "无线调试",
            "配对码",
            "482913",
            "IP 地址和端口",
            "192.168.1.23:43567",
            "取消"
        )
        val info = EyeCarePairingParser.parsePairingDialog(texts)
        assertEquals(EyeCarePairingParser.PairingInfo("192.168.1.23:43567", "482913"), info)
    }

    @Test
    fun parsesAospStylePairingDialog() {
        val texts = listOf("Pair with device", "Pairing code", "123456", "IP address & Port", "10.0.0.5:37891")
        val info = EyeCarePairingParser.parsePairingDialog(texts)
        assertEquals("10.0.0.5:37891", info?.address)
        assertEquals("123456", info?.code)
    }

    @Test
    fun ignoresPortWhenLookingForPairingCode() {
        val texts = listOf("IP 地址和端口", "192.168.1.23:43567")
        assertNull(EyeCarePairingParser.parsePairingDialog(texts))
    }

    @Test
    fun detectsWirelessPageAndConnectAddress() {
        val texts = listOf(
            "无线调试",
            "设备名称",
            "Xiaomi 17 Max",
            "IP 地址和端口",
            "192.168.1.23:38521",
            "输入配对码配对设备",
            "已配对的设备"
        )
        assertTrue(EyeCarePairingParser.isWirelessDebuggingPage(texts))
        assertFalse(EyeCarePairingParser.isWlanUnavailable(texts))
        assertEquals("192.168.1.23:38521", EyeCarePairingParser.extractConnectAddress(texts))
    }

    @Test
    fun detectsWlanUnavailable() {
        val texts = listOf("无线调试", "IP 地址和端口", "不可用（WLAN 已断开连接）")
        assertTrue(EyeCarePairingParser.isWlanUnavailable(texts))
        assertNull(EyeCarePairingParser.extractConnectAddress(texts))
    }

    @Test
    fun detectsDeveloperOptionsPage() {
        val texts = listOf("开发者选项", "USB 调试", "无线调试")
        assertTrue(EyeCarePairingParser.isDeveloperOptionsPage(texts))
        assertFalse(EyeCarePairingParser.isWirelessDebuggingPage(texts))
    }
}
