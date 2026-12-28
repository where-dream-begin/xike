package com.tomato.clock.domain.termux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 024 T6：F0 三级白名单逐条覆盖（低/中/高/默认拒绝/硬黑名单/注入） */
class RiskClassifierTest {

    @Test fun lowAmStartIsAuto() {
        assertEquals(RiskClassifier.LOW, RiskClassifier.classify("am start -n com.tencent.mm/.ui.LauncherUI"))
        assertEquals(RiskClassifier.LOW, RiskClassifier.classify("am start -a android.intent.action.VIEW -d https://example.com"))
    }

    @Test fun lowAmBroadcastOnlyOwnAction() {
        assertEquals(RiskClassifier.LOW, RiskClassifier.classify("am broadcast -a com.tomato.clock.action.WIDGET_REFRESH"))
        assertEquals(RiskClassifier.LOW, RiskClassifier.classify("am broadcast -a com.tomato.clock.action.TERMUX_REMINDER --es text '喝水'"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("am broadcast -a android.intent.action.SCREEN_ON"))
    }

    @Test fun lowTermuxToast() {
        assertEquals(RiskClassifier.LOW, RiskClassifier.classify("termux-toast '喝水'"))
    }

    @Test fun lowReadOnlyInPublicDir() {
        assertEquals(RiskClassifier.LOW, RiskClassifier.classify("ls /sdcard/Documents"))
        assertEquals(RiskClassifier.LOW, RiskClassifier.classify("cat /storage/emulated/0/Download/a.txt"))
        assertEquals(RiskClassifier.LOW, RiskClassifier.classify("head /mnt/sdcard/notes.txt"))
    }

    @Test fun readOnlyOutsidePublicDirDefaultsHigh() {
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("cat /data/data/com.termux/files/home/.bashrc"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("ls /data"))
    }

    @Test fun mediumEchoWriteSdcard() {
        assertEquals(RiskClassifier.MEDIUM, RiskClassifier.classify("echo hello > /sdcard/note.txt"))
        assertEquals(RiskClassifier.MEDIUM, RiskClassifier.classify("echo hi > /sdcard/Documents/a.txt"))
    }

    @Test fun mediumSettingsGet() {
        assertEquals(RiskClassifier.MEDIUM, RiskClassifier.classify("settings get system screen_brightness"))
    }

    @Test fun highFileAndPrivilegeCommands() {
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("rm -f /sdcard/note.txt"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("rmdir /sdcard/empty"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("sudo reboot"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("su -c id"))
    }

    @Test fun highNetworkCommands() {
        for (c in listOf("curl https://example.com", "wget https://example.com/a", "nc 1.2.3.4 80", "ftp host", "ssh host")) {
            assertEquals(c, RiskClassifier.HIGH, RiskClassifier.classify(c))
        }
    }

    @Test fun highSettingsAndPackageManager() {
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("settings put system screen_brightness 100"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("settings delete secure enabled_accessibility_services"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("pm install /sdcard/a.apk"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("pm uninstall com.tencent.mm"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("pm disable com.tencent.mm"))
    }

    @Test fun unknownCommandsDefaultHigh() {
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("am force-stop com.tencent.mm"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("python3 script.py"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("echo hi"))
    }

    @Test fun injectionSemicolonRejected() {
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("ls /sdcard/Documents; reboot"))
    }

    @Test fun injectionAmpersandAmpersandRejected() {
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("am start -n a/b && reboot"))
    }

    @Test fun injectionPipeRejected() {
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("ls /sdcard/Documents | cat"))
    }

    @Test fun injectionBacktickRejected() {
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("termux-toast \"`id`\""))
    }

    @Test fun injectionCommandSubstitutionRejected() {
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("termux-toast \"\$(id)\""))
    }

    @Test fun evalExecSourceRejected() {
        for (c in listOf("eval ls", "exec ls", "source script.sh")) {
            assertEquals(c, RiskClassifier.REJECTED, RiskClassifier.classify(c))
        }
    }

    @Test fun hardBlacklistRmRootAndHome() {
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("rm -rf /"))
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("rm -rf / " ))
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("rm -rf ~"))
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("rm -rf ~/"))
    }

    @Test fun hardBlacklistMkfsAndDd() {
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("mkfs.ext4 /dev/block/sda1"))
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("dd of=/dev/block/sda"))
        // 规范硬黑名单只匹配 dd 开头的 of=/dev/；其余 dd 落高风险确认（不自动执行）
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("dd if=/dev/zero of=/dev/block/sda"))
    }

    @Test fun injectionCheckWinsOverLowRule() {
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("am start -n x/y; reboot"))
        assertTrue(RiskClassifier.hasInjection("ls /sdcard/a | cat"))
        assertFalse(RiskClassifier.hasInjection("ls /sdcard/a"))
    }

    @Test fun blankDefaultsHighAndWhitespaceTrimmed() {
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("   "))
        assertEquals(RiskClassifier.LOW, RiskClassifier.classify("  am start -n a/b  "))
    }

    @Test fun hazardsForHighAndMedium() {
        assertTrue(RiskClassifier.hazards("rm -rf /sdcard/a").any { it.contains("删除") })
        assertTrue(RiskClassifier.hazards("curl https://x").any { it.contains("网络") })
        assertTrue(RiskClassifier.hazards("echo hi > /sdcard/a").any { it.contains("写入") })
        assertTrue(RiskClassifier.hazards("settings get system x").any { it.contains("系统设置") })
        assertTrue(RiskClassifier.hazards("python x.py").isNotEmpty())
    }

    @Test fun base64FileEditIsMediumButTraversalOrExtrasAreNot() {
        val b = java.util.Base64.getEncoder().encodeToString("hello".toByteArray())
        val write = "base64 -d <<< '$b' > /sdcard/Documents/note.md"
        val append = "base64 -d <<< '$b' >> /sdcard/Documents/note.md"
        assertEquals(RiskClassifier.MEDIUM, RiskClassifier.classify(write))
        assertEquals(RiskClassifier.MEDIUM, RiskClassifier.classify(append))
        assertTrue(RiskClassifier.hazards(write).any { it.contains("文件") })
        // 路径穿越 / 额外参数 / 注入都不能被当成中风险文件编辑
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("base64 -d <<< '$b' > /sdcard/../x"))
        assertEquals(RiskClassifier.HIGH, RiskClassifier.classify("base64 -d <<< '$b' > /sdcard/note.md --check"))
        assertEquals(RiskClassifier.REJECTED, RiskClassifier.classify("base64 -d <<< '$b' > /sdcard/note.md; reboot"))
    }
}
