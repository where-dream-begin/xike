package com.tomato.clock.domain.eyecare

/**
 * 0.4.50：从系统「无线调试 / 配对码」页面文本里提取配对信息（纯函数，便于单测）。
 */
object EyeCarePairingParser {

    private val IP_PORT = Regex("""(?:\d{1,3}\.){3}\d{1,3}:\d{2,5}""")
    private val PAIR_CODE_LABEL = Regex("""(?:配对码|pairing code)[^\d]{0,16}(\d{6})""", RegexOption.IGNORE_CASE)
    private val STANDALONE_CODE = Regex("""^\d{6}$""")

    data class PairingInfo(val address: String, val code: String)

    /** 提取 IP:端口（首个匹配）。 */
    fun extractAddress(texts: List<String>): String? {
        val joined = texts.joinToString("\n")
        return IP_PORT.find(joined)?.value
    }

    /**
     * 提取配对码：优先「配对码/配对端口」标签后的 6 位数字，其次独立成行的 6 位数字。
     * 不匹配 IP 中的数字段与 4–5 位端口号。
     */
    fun extractPairingCode(texts: List<String>): String? {
        val joined = texts.joinToString("\n")
        PAIR_CODE_LABEL.find(joined)?.groupValues?.getOrNull(1)?.let { return it }
        return texts.firstOrNull { STANDALONE_CODE.matches(it.trim()) }?.trim()
    }

    /** 页面是否是「输入配对码」弹窗（同时出现 6 位配对码和 IP:端口）。 */
    fun parsePairingDialog(texts: List<String>): PairingInfo? {
        val code = extractPairingCode(texts) ?: return null
        val address = extractAddress(texts) ?: return null
        return PairingInfo(address, code)
    }

    /** 无线调试主页面是否提示无 WLAN / 地址不可用。 */
    fun isWlanUnavailable(texts: List<String>): Boolean {
        val joined = texts.joinToString("\n")
        return joined.contains("WLAN 已断开") ||
            joined.contains("WLAN已断开") ||
            joined.contains("WLAN 未连接") ||
            joined.contains("Wi-Fi 已断开") ||
            joined.contains("WiFi 已断开") ||
            joined.contains("不可用（WLAN") ||
            joined.contains("IP 地址和端口") && joined.contains("不可用")
    }

    /** 是否处于无线调试主页面（有「IP 地址和端口」或「已配对的设备」）。 */
    fun isWirelessDebuggingPage(texts: List<String>): Boolean {
        val joined = texts.joinToString("\n")
        return joined.contains("IP 地址和端口") ||
            joined.contains("已配对的设备") ||
            joined.contains("设备名称") && joined.contains("无线调试")
    }

    /** 是否处于开发者选项列表页（还没进入无线调试）。 */
    fun isDeveloperOptionsPage(texts: List<String>): Boolean {
        val joined = texts.joinToString("\n")
        return (joined.contains("开发者选项") || joined.contains("USB 调试") || joined.contains("USB调试")) &&
            !isWirelessDebuggingPage(texts)
    }

    /** 主页面提取连接地址（仅在非配对弹窗时有效）。 */
    fun extractConnectAddress(texts: List<String>): String? {
        if (parsePairingDialog(texts) != null) return null
        if (!isWirelessDebuggingPage(texts)) return null
        return extractAddress(texts)
    }
}
