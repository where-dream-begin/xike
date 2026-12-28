package com.tomato.clock.domain.podcast

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.AiTaskProfile
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 0.4.6 学习播客：把当前 AI 对话 + 它所在的 space（todospace / subjectspace / 知识库）
 * 编成一男一女两位主持人自然对谈的播客；只依据传入素材，不让模型编造事实。
 */
class PodcastGenerator(private val aiClient: AiClient) {

    suspend fun generate(materialTitle: String, materialBlock: String, now: Long): AiResult<PodcastScript> {
        if (materialBlock.isBlank()) {
            return AiResult.Failure.Parse("没有可生成播客的对话或资料")
        }
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(SYSTEM_PROMPT)),
                ChatMessage(ChatRole.USER, ChatContent.Text(userPrompt(materialTitle, materialBlock)))
            ),
            jsonMode = true,
            temperature = 0.7,
            maxTokens = 4500,
            profile = AiTaskProfile.REASONING
        )
        return when (val r = aiClient.completeJsonObject(request)) {
            is AiResult.Success -> parseScript(r.data, now)
            is AiResult.Failure -> r
        }
    }

    private fun userPrompt(title: String, block: String): String =
        "主题：$title\n下面是当前 AI 对话与它所在空间的素材（对话历史 + 当前 scope 的待办与资料）：\n\n" +
            block.take(24_000)

    companion object {
        const val SYSTEM_PROMPT = "你是「习刻」的中文学习播客制作人。请依据用户提供的当前 AI 对话上下文与空间资料，" +
            "做一期 3–5 分钟的两人对谈学习播客：女主持「小习」负责开场、串联和总结；男主持「小刻」负责追问、举例和提醒易错点。" +
            "要像真实的双人播客聊天，不要一人念完另一个只附和：两位主持人都要给实质内容、彼此接话或温和追问；" +
            "女声用「女」、男声用「男」标记 speaker。开篇有 1 句钩子与导览，中间 3–5 章，先讲当前对话里最重要/最难的要点，" +
            "再讲资料中的核心概念与例子，最后收束成 2–3 个可执行学习动作。每章 6–16 句，全篇约 900–1500 字。" +
            "用自然、有温度的中文口语；不要编造资料里没有的数据、引用或结论；没有资料时只根据对话与待办标题给建议并明确说明。" +
            "lines[].text 是直接给 TTS 朗读的纯文本：不能出现 Markdown、井号、星号、列表符号、公式 LaTeX、链接或表情，也不要在 text 里写 speaker 名字。" +
            "只输出一个合法 JSON 对象，不要输出解释或 Markdown 围栏。格式：" +
            "{\"title\":\"播客标题（≤24字）\",\"summary\":\"两句话节目简介（≤90字）\"," +
            "\"chapters\":[{\"title\":\"本章标题（≤18字）\",\"lines\":[{\"speaker\":\"女\",\"text\":\"...\"},{\"speaker\":\"男\",\"text\":\"...\"}]}]}"

        /** 纯函数：把模型 JSON 清洗成可用播客（兼容旧版 chapters[].text 独白）。 */
        fun parseScript(root: JsonObject, now: Long): AiResult<PodcastScript> {
            return try {
                val title = root["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().take(48).ifBlank { "今日学习播客" }
                val summary = root["summary"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().take(180)
                val chapters = root["chapters"]?.jsonArray.orEmpty().mapIndexedNotNull { i, el ->
                    val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
                    val lines = parseDialogue(o)
                    val fallbackText = o["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val dialogue = if (lines.isNotEmpty()) lines else plainTextToLines(fallbackText)
                    val chars = dialogue.sumOf { it.text.length }
                    if (dialogue.isEmpty() || chars < 20) return@mapIndexedNotNull null
                    val name = o["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    PodcastChapter(
                        title = name.ifBlank { "第 ${i + 1} 段" }.take(36),
                        text = dialogue.joinToString("\n") { line -> "${line.speaker.hostName}：${line.text}" }.take(2400),
                        lines = dialogue
                    )
                }.take(6)
                if (chapters.isEmpty() || chapters.sumOf { it.dialogue().sumOf { line -> line.text.length } } < 60) {
                    AiResult.Failure.Parse(root.toString().take(500))
                } else {
                    AiResult.Success(PodcastScript(title, summary, chapters, now))
                }
            } catch (e: Exception) {
                AiResult.Failure.Parse(root.toString().take(500))
            }
        }

        private fun parseDialogue(o: JsonObject): List<PodcastLine> {
            val arr = (o["lines"] as? JsonArray) ?: (o["dialogue"] as? JsonArray) ?: return emptyList()
            val out = ArrayList<PodcastLine>()
            for (el in arr) {
                when (el) {
                    is JsonObject -> {
                        val text = listOf("text", "line", "content", "say")
                            .firstNotNullOfOrNull { k -> el[k]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } }
                            ?: continue
                        val speakerRaw = listOf("speaker", "role", "voice", "who")
                            .firstNotNullOfOrNull { k -> el[k]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } }
                            ?: "女"
                        val speaker = PodcastSpeakerRole.parse(speakerRaw) ?: PodcastSpeakerRole.FEMALE
                        out += PodcastLine(speaker, text.take(700))
                    }
                    is JsonPrimitive -> out += parsePrefixedLine(el.contentOrNull.orEmpty())
                    else -> Unit
                }
                if (out.size >= 20) break
            }
            return out.filter { it.text.isNotBlank() }.let { list -> trimToChars(list, 2000) }
        }

        private fun plainTextToLines(text: String): List<PodcastLine> {
            if (text.isBlank()) return emptyList()
            val rows = text.lines().map { parsePrefixedLine(it) }.filter { it.text.isNotBlank() }
            if (rows.size > 1) return trimToChars(rows.take(20), 2000)
            return listOf(PodcastLine(PodcastSpeakerRole.FEMALE, text.take(2000)))
        }

        private val SPEAKER_PREFIX = Regex("^\\s*(女声?|男声?|小习|小刻|主持人\\s*[ABab]|[ABab]|female|male)\\s*[:：]\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)

        private fun parsePrefixedLine(raw: String): PodcastLine {
            val m = SPEAKER_PREFIX.find(raw.trim())
            if (m != null) {
                val role = PodcastSpeakerRole.parse(m.groupValues[1]) ?: PodcastSpeakerRole.FEMALE
                return PodcastLine(role, m.groupValues[2].trim())
            }
            return PodcastLine(PodcastSpeakerRole.FEMALE, raw.trim())
        }

        private fun trimToChars(input: List<PodcastLine>, maxChars: Int): List<PodcastLine> {
            val out = ArrayList<PodcastLine>()
            var used = 0
            for (line in input) {
                val remain = maxChars - used
                if (remain <= 0) break
                val t = line.text.take(remain)
                if (t.isNotBlank()) { out += line.copy(text = t); used += t.length }
            }
            return out
        }
    }
}
