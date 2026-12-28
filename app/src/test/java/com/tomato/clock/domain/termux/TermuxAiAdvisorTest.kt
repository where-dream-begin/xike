package com.tomato.clock.domain.termux

import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.FakeAiClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** 024 T6/F3：AI 命令规划校验 + 本地意图模板回退 */
class TermuxAiAdvisorTest {

    private fun json(command: String, declared: Any, reason: String = "理由"): AiResult<kotlinx.serialization.json.JsonObject> =
        AiResult.Success(buildJsonObject {
            put("command", command)
            when (declared) {
                is Int -> put("declaredRisk", declared)
                is String -> put("declaredRisk", declared)
                else -> put("declaredRisk", declared.toString())
            }
            put("reason", reason)
        })

    @Test fun aiPlanUsesActualRiskAndJsonMode() = runBlocking {
        val ai = FakeAiClient()
        ai.nextJsonObject = json("am start -n com.tencent.mm/.ui.LauncherUI", 0)
        val advisor = TermuxAiAdvisor(ai)
        val r = advisor.plan("打开微信") as AiResult.Success
        assertEquals("am start -n com.tencent.mm/.ui.LauncherUI", r.data.command)
        assertEquals(0, r.data.actualRisk)
        assertEquals(0, r.data.declaredRisk)
        assertTrue(ai.lastRequest!!.jsonMode)
        val sys = (ai.lastRequest!!.messages.first().content as ChatContent.Text).text
        assertTrue(sys.contains("低风险-自动执行（0）"))
        assertTrue(sys.contains("硬黑名单-永不执行"))
        assertTrue(sys.contains("其余一切未匹配命令（默认拒绝）"))
    }

    @Test fun aiDeclaredRiskDowngradeIsOverridden() = runBlocking {
        val ai = FakeAiClient()
        ai.nextJsonObject = json("rm -rf /sdcard/old", 0)
        val r = TermuxAiAdvisor(ai).plan("删掉旧文件") as AiResult.Success
        assertEquals(2, r.data.actualRisk)
        assertEquals(0, r.data.declaredRisk)
    }

    @Test fun aiInjectionCommandIsInvalid() = runBlocking {
        val ai = FakeAiClient()
        ai.nextJsonObject = json("am start -n a/b; reboot", 0)
        val r = TermuxAiAdvisor(ai).plan("随便做点事")
        assertTrue(r is AiResult.Failure)
    }

    @Test fun aiDeclaredRiskOutOfRangeIsInvalid() = runBlocking {
        val ai = FakeAiClient()
        ai.nextJsonObject = json("ls /sdcard/Documents", 9)
        val r = TermuxAiAdvisor(ai).plan("随便做点事")
        assertTrue(r is AiResult.Failure)
    }

    @Test fun aiEmptyCommandIsInvalid() = runBlocking {
        val ai = FakeAiClient()
        ai.nextJsonObject = json("", 0)
        val r = TermuxAiAdvisor(ai).plan("随便做点事")
        assertTrue(r is AiResult.Failure)
    }

    @Test fun aiNotConfiguredFallsBackToLocalReminderTemplate() = runBlocking {
        val ai = FakeAiClient().apply { configured = false }
        val r = TermuxAiAdvisor(ai).plan("提醒我喝水") as AiResult.Success
        assertEquals("am broadcast -n com.tomato.clock/.service.reminder.TermuxReminderReceiver -a com.tomato.clock.action.TERMUX_REMINDER --es text '我喝水'", r.data.command)
        assertEquals(0, r.data.actualRisk)
        assertEquals(0, ai.requestCount)
    }

    @Test fun aiNotConfiguredFallsBackToLocalOpenTemplate() = runBlocking {
        val ai = FakeAiClient().apply { configured = false }
        val advisor = TermuxAiAdvisor(ai) { name -> if (name == "微信") "com.tencent.mm/.ui.LauncherUI" else null }
        val r = advisor.plan("打开微信") as AiResult.Success
        assertEquals("am start -n com.tencent.mm/.ui.LauncherUI", r.data.command)
        assertEquals(0, r.data.actualRisk)
    }

    @Test fun aiFailureFallsBackToLocalTemplate() = runBlocking {
        val ai = FakeAiClient()
        ai.nextJsonObject = null // -> Disabled
        val r = TermuxAiAdvisor(ai).plan("提醒交作业") as AiResult.Success
        assertTrue(r.data.command.contains("com.tomato.clock.action.TERMUX_REMINDER"))
    }

    @Test fun aiReminderBroadcastWithoutComponentIsNormalized() = runBlocking {
        val ai = FakeAiClient()
        ai.nextJsonObject = json("am broadcast -a com.tomato.clock.action.TERMUX_REMINDER --es text '喝水'", 0)
        val r = TermuxAiAdvisor(ai).plan("提醒喝水") as AiResult.Success
        assertTrue(r.data.command.contains("-n com.tomato.clock/.service.reminder.TermuxReminderReceiver"))
        assertEquals(0, r.data.actualRisk)
    }

    @Test fun unknownIntentWithoutAiFails() = runBlocking {
        val ai = FakeAiClient().apply { configured = false }
        val r = TermuxAiAdvisor(ai).plan("帮我查天气")
        assertTrue(r is AiResult.Failure.Disabled)
    }

    @Test fun localOpenUnknownAppFails() = runBlocking {
        val ai = FakeAiClient().apply { configured = false }
        val r = TermuxAiAdvisor(ai) { null }.plan("打开不存在的应用")
        assertTrue(r is AiResult.Failure)
    }

    @Test fun localReminderSanitizesShellMetacharacters() = runBlocking {
        val ai = FakeAiClient().apply { configured = false }
        val r = TermuxAiAdvisor(ai).plan("提醒 喝水; reboot") as AiResult.Success
        assertFalse(r.data.command.contains(";"))
        assertEquals(RiskClassifier.LOW, RiskClassifier.classify(r.data.command))
        assertNotNull(r.data.reason)
    }

    private fun editJson(path: String, content: String, append: Boolean = false): AiResult<kotlinx.serialization.json.JsonObject> =
        AiResult.Success(buildJsonObject {
            put("tool", "edit")
            put("path", path)
            put("content", content)
            put("append", append)
            put("reason", "写笔记")
        })

    @Test fun aiEditPlanBuildsBase64SafeWriteCommand() = runBlocking {
        val ai = FakeAiClient()
        ai.nextJsonObject = editJson("/sdcard/Documents/note.md", "你好，world")
        val r = TermuxAiAdvisor(ai).plan("把你好写进 note.md") as AiResult.Success
        val p = r.data
        assertEquals("edit", p.kind)
        assertEquals("/sdcard/Documents/note.md", p.editPath)
        assertEquals("你好，world", p.editContent)
        assertFalse(p.append)
        assertTrue(p.command.startsWith("base64 -d <<< '"))
        assertTrue(p.command.endsWith(" > /sdcard/Documents/note.md"))
        assertEquals(RiskClassifier.MEDIUM, RiskClassifier.classify(p.command))
        assertEquals(RiskClassifier.MEDIUM, p.actualRisk)
        val b64 = Base64.getEncoder().encodeToString("你好，world".toByteArray(Charsets.UTF_8))
        assertTrue(p.command.contains(b64))
    }

    @Test fun aiEditPlanAppendUsesDoubleRedirect() = runBlocking {
        val ai = FakeAiClient()
        ai.nextJsonObject = editJson("/sdcard/Documents/log.txt", "more", append = true)
        val r = TermuxAiAdvisor(ai).plan("追加 log.txt") as AiResult.Success
        assertTrue(r.data.append)
        assertTrue(r.data.command.endsWith(" >> /sdcard/Documents/log.txt"))
        assertEquals(RiskClassifier.MEDIUM, r.data.actualRisk)
    }

    @Test fun aiEditPlanRejectsUnsafePaths() = runBlocking {
        for (bad in listOf("/sdcard/Documents/../secret.md", "/data/data/com.termux/files/home/x.md", "/sdcard/a b.md", "/sdcard/")) {
            val ai = FakeAiClient()
            ai.nextJsonObject = editJson(bad, "x")
            val r = TermuxAiAdvisor(ai).plan("写入文件")
            assertTrue("path=$bad should fail", r is AiResult.Failure)
        }
    }
}
