package com.tomato.clock.domain.termux

import android.content.Context
import android.content.Intent
import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.service.reminder.TermuxReminderReceiver
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64

/** 024 §3.3 AI 命令规划结果；actualRisk = max(declaredRisk, 本地分级)（硬黑名单时恒 -1） */
data class PlannedCommand(
    val command: String,
    val declaredRisk: Int,
    val reason: String,
    val actualRisk: Int,
    /** "command"=运行 shell；"edit"=编辑 /sdcard 文件（command 为 base64 安全写入命令） */
    val kind: String = "command",
    val editPath: String = "",
    val editContent: String = "",
    val append: Boolean = false
)

/** 024 §3.2 F0 原文（F3 Prompt 必须原文引用本表；与 spec 逐字一致） */
val F0_SPEC_TEXT: String = listOf(
    "低风险-自动执行（0）：",
    "  ^am start\\s                 打开应用（仅 start，不含 force-stop/root）",
    "  ^am broadcast\\s             仅白名单 action（com.tomato.clock.* 自家 action）",
    "  ^termux-toast\\s             通知提示",
    "  ^(cat|head|tail|ls)\\s       仅只读，且路径限定 /sdcard/Documents/ 等外部公共目录",
    "中风险-确认后执行（1）：",
    "  ^(cp|mv|mkdir|echo|tee)\\s.*>\\s*/sdcard/    写非沙盒目录/本地配置",
    "  ^settings get\\s             读系统设置",
    "高风险-讲明危害后确认（2）：",
    "  ^(rm|rmdir|dd|mkfs)\\s、^sudo\\s、^su\\s",
    "  ^(curl|wget|nc|ftp|ssh)\\s  网络请求（AI API 由应用内 AiClient 完成，不经 Termux）",
    "  ^settings (put|delete)\\s、^pm (install|uninstall|disable)\\s   改系统/应用状态",
    "  其余一切未匹配命令（默认拒绝）",
    "硬黑名单-永不执行（status=rejected，不弹确认）：",
    "  ^rm\\s+-[rfs]*\\s+/(\\s|$)、^rm\\s+-rf\\s+~、^mkfs、^dd\\s+of=/dev/",
    "  命令中含 分号 ;、&&、| 管道、反引号 `、\\$(  任一 → 判注入拼接，直接拒绝",
    "  eval / exec / source 的任意调用"
).joinToString("\n")

/** 024 §3.3 F3：自然语言 → Termux 命令；失败回退本地意图模板 */
class TermuxAiAdvisor(
    private val aiClient: AiClient,
    /** 本地「打开<应用名>」模板：应用名 → 可被 am start -n 接受的 package/activity */
    private val resolveAppComponent: (String) -> String? = { null }
) {

    suspend fun plan(userIntent: String): AiResult<PlannedCommand> {
        var lastFailure: AiResult.Failure = AiResult.Failure.Disabled
        if (aiClient.isConfigured()) {
            val request = ChatRequest(
                messages = listOf(
                    ChatMessage(ChatRole.SYSTEM, ChatContent.Text(SYSTEM_PROMPT)),
                    ChatMessage(ChatRole.USER, ChatContent.Text(userIntent))
                ),
                jsonMode = true
            )
            when (val r = aiClient.completeJsonObject(request)) {
                is AiResult.Success -> {
                    val parsed = parsePlanned(r.data)
                    if (parsed != null) return AiResult.Success(parsed)
                    lastFailure = AiResult.Failure.Parse(r.data.toString().take(500))
                }
                is AiResult.Failure -> lastFailure = r
            }
        }
        val local = localPlan(userIntent)
        if (local != null) return AiResult.Success(local)
        return lastFailure
    }

    /** 解析 AI JSON：普通 shell 命令 / 文件编辑两种 plan */
    internal fun parsePlanned(o: JsonObject): PlannedCommand? {
        val tool = (o["tool"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
        if (tool == "edit" || (o["command"] == null && o["path"] != null)) return parseEditPlan(o)
        var command = (o["command"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (command.isEmpty() || RiskClassifier.hasInjection(command)) return null
        // 提醒广播必须显式指定组件：Android 8+ 对 manifest receiver 的隐式广播有限制（实测仅 action 不投递）
        if (command.contains(TermuxReminderReceiver.ACTION) && !command.contains(" -n ")) {
            command = command.replaceFirst("am broadcast", "am broadcast -n $TERMUX_REMINDER_COMPONENT")
        }
        val declared = (o["declaredRisk"] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
            ?: return null
        if (declared !in 0..2) return null
        val reason = (o["reason"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val classified = RiskClassifier.classify(command)
        val actual = if (classified < 0) RiskClassifier.REJECTED else maxOf(declared, classified)
        return PlannedCommand(command = command, declaredRisk = declared, reason = reason, actualRisk = actual)
    }

    /** 文件编辑 plan → 生成 base64 安全写入命令：只允许 /sdcard/ 下的无空格文本路径，禁 ..；中风险确认 */
    internal fun parseEditPlan(o: JsonObject): PlannedCommand? {
        val rawPath = (o["path"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (rawPath.isEmpty() || rawPath.length > 240 || ".." in rawPath) return null
        if (!EDIT_PATH.matches(rawPath) || rawPath.endsWith("/")) return null
        val content = (o["content"] as? JsonPrimitive)?.contentOrNull ?: return null
        if (content.length > MAX_EDIT_CHARS) return null
        val mode = (o["mode"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
        val append = (o["append"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: (mode == "append")
        val b64 = Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8))
        val command = "base64 -d <<< '$b64' ${if (append) ">>" else ">"} $rawPath"
        val cls = RiskClassifier.classify(command)
        if (cls < 0) return null
        val reason = (o["reason"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            .ifEmpty { "编辑文件 " + rawPath.substringAfterLast('/') }
        return PlannedCommand(
            command = command, declaredRisk = RiskClassifier.MEDIUM, reason = reason,
            actualRisk = maxOf(RiskClassifier.MEDIUM, cls),
            kind = "edit", editPath = rawPath, editContent = content, append = append
        )
    }

    /** 本地意图模板（仅「打开<应用名>」与「提醒<文本>」）；不匹配返回 null */
    fun localPlan(userIntent: String): PlannedCommand? {
        val text = userIntent.trim()
        val open = Regex("^打开\\s*(.+)$").find(text)
        if (open != null) {
            val app = open.groupValues[1].trim().trim('。', '.', '！', '!', ' ')
            if (app.isEmpty()) return null
            val component = resolveAppComponent(app) ?: return null
            val command = "am start -n $component"
            val cls = RiskClassifier.classify(command)
            return PlannedCommand(command, 0, "本地模板：打开「$app」", if (cls < 0) RiskClassifier.REJECTED else maxOf(0, cls))
        }
        val remind = Regex("^提醒\\s*(.+)$").find(text)
        if (remind != null) {
            var safe = remind.groupValues[1].trim()
            for (b in listOf(";", "&", "|", "`", "$", "(", ")", "\"", "'", "\\", "\n", "\r")) {
                safe = safe.replace(b, " ")
            }
            safe = safe.trim().take(80)
            if (safe.isEmpty()) return null
            // 不再用 termux-toast：Termux:API 在 Android 15 上常被冻结，termux-api 客户端会一直挂起；
            // 改走 F0 允许的自家 action 广播，由本应用直接发通知。
            val command = reminderBroadcastCommand(safe)
            val cls = RiskClassifier.classify(command)
            return PlannedCommand(command, 0, "本地模板：应用内提醒「$safe」", if (cls < 0) RiskClassifier.REJECTED else maxOf(0, cls))
        }
        return null
    }

    companion object {
        const val TERMUX_REMINDER_COMPONENT = "com.tomato.clock/.service.reminder.TermuxReminderReceiver"

        /** 提醒类任务走本应用广播 receiver（manifests exported），不依赖 Termux:API；显式 -n 避免隐式广播限制 */
        fun reminderBroadcastCommand(text: String): String {
            val safe = text.replace("'", " ").replace("\n", " ").replace("\r", " ").trim().take(80)
            return "am broadcast -n $TERMUX_REMINDER_COMPONENT -a ${TermuxReminderReceiver.ACTION} --es ${TermuxReminderReceiver.EXTRA_TEXT} '$safe'"
        }

        private val EDIT_PATH = Regex("^/sdcard/(?:[A-Za-z0-9_.\\-\\u4e00-\\u9fff]+/)*[A-Za-z0-9_.\\-\\u4e00-\\u9fff]+$")
        private const val MAX_EDIT_CHARS = 20_000

        val SYSTEM_PROMPT: String = listOf(
            "你是「习刻」智能管家的 Termux 命令规划器。根据用户意图只输出一个 JSON 对象，禁止其他文字：",
            "{\"command\":\"单条 bash 命令\",\"declaredRisk\":0,\"reason\":\"中文一句话理由\"}",
            "",
            "约束：",
            "- 只能输出单条命令，禁止分号 ;、&&、管道 |、反引号、\\$(、eval/exec/source。",
            "- declaredRisk ∈ 0..2。实际风险取 max(declaredRisk, 本地分级器判定)，不得刻意压低。",
            "- 无法用安全命令完成时 command 输出空字符串。",
            "- 提醒/通知类任务（如「提醒我喝水」）：不要使用 termux-toast / termux-notification（Termux:API 在 Android 15 常挂起）。",
            "  请用 `am broadcast -n $TERMUX_REMINDER_COMPONENT -a com.tomato.clock.action.TERMUX_REMINDER --es text '不超过40字的提醒内容'`（declaredRisk=0），由习刻应用直接发通知。",
            "",
            "文件编辑模式（用户要创建/修改/追加文本文件时改用，只输出 JSON）：",
            "{\"tool\":\"edit\",\"path\":\"/sdcard/Documents/note.md\",\"content\":\"完整 UTF-8 文件内容\",\"append\":false,\"reason\":\"中文一句话理由\"}",
            "- path 必须是 /sdcard/ 下绝对文件路径，不得含空格、引号或 ..；无扩展名时补 .md；",
            "- append=false 覆盖，append=true 追加；content 直接给文本全文/追加段，不要自己拼 echo/重定向；",
            "- 文件编辑由应用转为 base64 安全写入命令，经中风险确认后执行，仍受 F0 约束。",
            "",
            "F0 三级命令白名单（权威原文，必须逐条遵守）：",
            F0_SPEC_TEXT
        ).joinToString("\n")
    }
}

/** 024 §3.3 本地「打开<应用名>」应用解析：经 <queries> 的 LAUNCHER intent 可见应用 */
class InstalledAppResolver(private val context: Context) {
    fun resolve(appName: String): String? {
        val target = appName.trim()
        if (target.isEmpty()) return null
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = pm.queryIntentActivities(intent, 0)
        val labeled = matches.mapNotNull { ri ->
            val label = runCatching { ri.loadLabel(pm).toString().trim() }.getOrNull() ?: return@mapNotNull null
            val ai = ri.activityInfo ?: return@mapNotNull null
            Triple(label, ai.packageName, ai.name)
        }
        val hit = labeled.firstOrNull { it.first.equals(target, ignoreCase = true) }
            ?: labeled.firstOrNull { it.first.contains(target, ignoreCase = true) }
            ?: return null
        return "${hit.second}/${hit.third}"
    }
}
