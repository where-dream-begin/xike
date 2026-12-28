package com.tomato.clock.service.health

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.data.db.SleepLogEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 健康分析生成（2026-12-27）：把 Health Connect 快照（睡眠/步数/心率/消耗）+ 近 7 天睡眠记录
 * 交给 AI 生成 Markdown 分析；AI 不可用则本地规则生成同结构结论。
 */
class HealthAnalysisGenerator(private val aiClient: AiClient) {

    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
    private val clockFmt = SimpleDateFormat("HH:mm", Locale.CHINA)

    suspend fun generate(snapshot: HealthSnapshot, recentSleeps: List<SleepLogEntity>, now: Long): String {
        val local = buildLocal(snapshot, recentSleeps)
        if (!aiClient.isConfigured()) return local
        val facts = buildString {
            append("【今日】")
            append(snapshot.steps?.let { "步数 $it 步；" } ?: "步数无数据；")
            append(snapshot.caloriesKcal?.let { "活动消耗 ${String.format(Locale.CHINA, "%.0f", it)} 千卡；" } ?: "活动消耗无数据；")
            append(snapshot.heartAverage?.let { "心率 平均 $it / 最高 ${snapshot.heartMax} / 最近 ${snapshot.heartLatest} bpm；" } ?: "心率无数据；")
            append("\n【最近一晚睡眠】")
            pastNightText(snapshot)?.let { append(it) } ?: append("无自动记录的睡眠")
            append("\n【近 7 天睡眠记录】")
            if (recentSleeps.isEmpty()) append("无")
            else recentSleeps.take(7).forEach { log ->
                val wake = log.wakeAt
                if (wake != null) {
                    val hours = (wake - log.sleepAt) / 3_600_000.0
                    append("\n- ${dayFmt.format(Date(log.sleepAt))} ")
                    append(String.format(Locale.CHINA, "%.1f 小时（%s→%s，评分 %d/5）",
                        hours, clockFmt.format(Date(log.sleepAt)), clockFmt.format(Date(wake)), log.quality))
                }
            }
        }
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(
                    ChatRole.SYSTEM,
                    ChatContent.Text("你是习刻的健康分析助手，只依据给定数据给出可执行建议，不编造数据。")
                ),
                ChatMessage(
                    ChatRole.USER,
                    ChatContent.Text(
                        """
                        今天的健康数据如下（来自 Health Connect）：
                        $facts

                        请用简洁中文 Markdown 输出健康分析：先一句总体评价，再分「睡眠」「活动」「心率」「今天的建议」四小节，
                        每节不超过两句，最后用引用格式给一条最值得改进的建议。不要输出代码围栏。
                        """.trimIndent()
                    )
                )
            ),
            temperature = 0.4,
            maxTokens = 1100
        )
        return when (val r = aiClient.complete(request)) {
            is AiResult.Success -> r.data.content.ifBlank { local }
            is AiResult.Failure -> local
        }
    }

    private fun pastNightText(snapshot: HealthSnapshot): String? {
        val sleepAt = snapshot.sleepAt ?: return null
        val wakeAt = snapshot.wakeAt ?: return null
        val hours = (wakeAt - sleepAt) / 3_600_000.0
        return String.format(Locale.CHINA, "%.1f 小时（%s→%s）",
            hours, clockFmt.format(Date(sleepAt)), clockFmt.format(Date(wakeAt)))
    }

    private fun buildLocal(snapshot: HealthSnapshot, recentSleeps: List<SleepLogEntity>): String {
        val sb = StringBuilder("## 今日健康\n")
        val sleepMin = snapshot.sleepMinutes()
        val sleepVerdict = when {
            sleepMin == null -> "还没拿到自动睡眠数据，可在设置里确认 Health Connect 授权。"
            sleepMin < 6 * 60 -> "睡眠偏短，今天别连续硬撑，午后安排一段短休。"
            sleepMin > 9 * 60 -> "睡眠偏长，注意固定起床时间，白天多晒太阳。"
            else -> "睡眠时长处在健康区间，节律较稳。"
        }
        sb.append(sleepVerdict).append("\n\n")
        sb.append("**睡眠**：").append(pastNightText(snapshot) ?: "无自动记录").append("\n\n")
        sb.append("**活动**：").append(
            snapshot.steps?.let { "$it 步" } ?: "暂无数据"
        )
        snapshot.caloriesKcal?.let {
            sb.append("，活动消耗 ").append(String.format(Locale.CHINA, "%.0f", it)).append(" 千卡")
        }
        sb.append("\n\n")
        sb.append("**心率**：").append(
            snapshot.heartAverage?.let { "平均 $it bpm（最高 ${snapshot.heartMax}）" } ?: "暂无数据"
        ).append("\n\n")
        val avgWeek = recentSleeps.filter { it.wakeAt != null }.take(7)
            .map { (it.wakeAt!! - it.sleepAt) / 60_000.0 }
        val advice = when {
            sleepMin == null -> "先在设置页完成 Health Connect 授权，习刻才能自动分析。"
            sleepMin < 6 * 60 -> "今晚提前 30 分钟入睡，睡前远离强光。"
            (snapshot.steps ?: 0) < 3000 -> "今天步数偏少，晚饭后散步 15 分钟即可改善。"
            else -> "保持现在的作息与活动量，让节律继续稳定。"
        }
        sb.append("**今天的建议**：")
        if (avgWeek.isNotEmpty()) {
            sb.append(String.format(Locale.CHINA, "近 7 天平均睡 %.1f 小时", avgWeek.average() / 60.0))
            sb.append("；按这个节律安排专注强度。\n\n")
        } else {
            sb.append("按今天的睡眠安排专注强度。\n\n")
        }
        sb.append("> 最值得改进：").append(advice)
        return sb.toString()
    }
}
