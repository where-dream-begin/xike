package com.tomato.clock.domain.termux

/**
 * 024 §3.2 F0 三级命令白名单（唯一权威实现）。
 * classify 返回值：0=低风险自动执行，1=中风险确认，2=高风险确认，-1=硬黑名单直接拒绝。
 * 注入字符检测优先于一切分级；未命中低/中模式的命令一律判高（最小权限默认拒绝）。
 */
object RiskClassifier {
    const val LOW = 0
    const val MEDIUM = 1
    const val HIGH = 2
    const val REJECTED = -1

    private val INJECTION_TOKENS = listOf(";", "&&", "|", "`", "$(")
    private val EVAL_CALL = Regex("(?:^|[\\s;|&])(eval|exec|source)(?:\\s|$)")
    private val HARD_BLACKLIST = listOf(
        Regex("^rm\\s+-[rfs]*\\s+/(?:\\s|$)"),
        Regex("^rm\\s+-rf\\s+~"),
        Regex("^mkfs"),
        Regex("^dd\\s+of=/dev/")
    )

    private val LOW_AM_START = Regex("^am start\\s")
    private val LOW_AM_BROADCAST = Regex("^am broadcast\\s")
    private val OWN_ACTION = Regex("com\\.tomato\\.clock\\.[A-Za-z0-9_.]+")
    private val LOW_TOAST = Regex("^termux-toast\\s")
    private val LOW_READ = Regex("^(cat|head|tail|ls)\\s")
    private val PUBLIC_DIR = Regex("(?:^|\\s)(?:/sdcard/|/storage/|/mnt/sdcard/)")

    private val MID_WRITE_SDCARD = Regex("^(cp|mv|mkdir|echo|tee)\\s.*>\\s*/sdcard/")
    /** 文件编辑工具专用：base64 编码的纯文本写入 /sdcard 文件（无注入字符；路径禁 ..） */
    private val MID_EDIT_SDCARD = Regex("^base64 -d <<< '[A-Za-z0-9+/=]+' >>? (?!.*\\.\\.)/sdcard/[A-Za-z0-9_./\\-\\u4e00-\\u9fff]+$")
    private val MID_SETTINGS_GET = Regex("^settings get\\s")

    private val HIGH_FILE = Regex("^(rm|rmdir|dd|mkfs)\\s")
    private val HIGH_SU = Regex("^(sudo|su)\\s")
    private val HIGH_NET = Regex("^(curl|wget|nc|ftp|ssh)\\s")
    private val HIGH_SETTINGS = Regex("^settings (put|delete)\\s")
    private val HIGH_PM = Regex("^pm (install|uninstall|disable)\\s")

    /** 硬黑名单与注入检测（先于分级；任何调用方都不得绕过） */
    fun hasInjection(command: String): Boolean =
        INJECTION_TOKENS.any { command.contains(it) } || EVAL_CALL.containsMatchIn(command)

    fun classify(command: String): Int {
        val c = command.trim()
        if (hasInjection(c)) return REJECTED
        if (HARD_BLACKLIST.any { it.containsMatchIn(c) }) return REJECTED
        // 低风险：仅 am start / 自家 action 的 am broadcast / termux-toast / 外部公共目录只读
        if (LOW_AM_START.containsMatchIn(c)) return LOW
        if (LOW_AM_BROADCAST.containsMatchIn(c) && OWN_ACTION.containsMatchIn(c)) return LOW
        if (LOW_TOAST.containsMatchIn(c)) return LOW
        if (LOW_READ.containsMatchIn(c) && PUBLIC_DIR.containsMatchIn(c)) return LOW
        // 中风险：写 /sdcard/（echo/tee 重定向、cp/mv/mkdir 写入）/ settings get
        if (MID_WRITE_SDCARD.containsMatchIn(c)) return MEDIUM
        if (MID_EDIT_SDCARD.matches(c)) return MEDIUM
        if (MID_SETTINGS_GET.containsMatchIn(c)) return MEDIUM
        // 高风险显式命中：文件删除/磁盘/提权/网络/改系统设置/装卸应用
        if (HIGH_FILE.containsMatchIn(c)) return HIGH
        if (HIGH_SU.containsMatchIn(c)) return HIGH
        if (HIGH_NET.containsMatchIn(c)) return HIGH
        if (HIGH_SETTINGS.containsMatchIn(c)) return HIGH
        if (HIGH_PM.containsMatchIn(c)) return HIGH
        // 未匹配任何低/中模式 → 默认高（最小权限）
        return HIGH
    }

    /** 中/高风险确认卡上的危害清单（高风险必须逐条列明） */
    fun hazards(command: String): List<String> {
        val c = command.trim()
        val out = mutableListOf<String>()
        if (Regex("^(rm|rmdir)\\s").containsMatchIn(c)) out += "会删除文件或目录，删除后通常无法恢复"
        if (Regex("^(dd|mkfs)\\s").containsMatchIn(c)) out += "会直接写入或格式化磁盘，可能导致数据永久丢失"
        if (HIGH_SU.containsMatchIn(c)) out += "会以最高系统权限执行，可能修改受保护的系统文件"
        if (HIGH_NET.containsMatchIn(c)) out += "会发起网络请求，可能上传本地数据或下载未知内容"
        if (HIGH_SETTINGS.containsMatchIn(c)) out += "会修改系统设置，可能影响其他应用或系统行为"
        if (HIGH_PM.containsMatchIn(c)) out += "会安装、卸载或停用应用"
        if (out.isEmpty() && MID_SETTINGS_GET.containsMatchIn(c)) out += "会读取系统设置，可能暴露隐私配置"
        if (out.isEmpty() && MID_WRITE_SDCARD.containsMatchIn(c)) out += "会写入外部存储，可能覆盖已有文件"
        if (out.isEmpty() && MID_EDIT_SDCARD.matches(c)) out += "会写入或追加外部存储中的文件，请核对路径与内容"
        if (out.isEmpty() && classify(c) == HIGH) out += "该命令不在自动执行白名单内，可能修改系统或泄露数据"
        return out
    }
}
