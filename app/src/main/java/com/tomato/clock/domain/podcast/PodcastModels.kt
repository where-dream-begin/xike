package com.tomato.clock.domain.podcast

import kotlinx.serialization.Serializable

/** 0.4.6：播客改为双主持人对话——女声与男声分工（闲聊引入 / 追问 / 总结）。 */
@Serializable
enum class PodcastSpeakerRole(val label: String, val hostName: String) {
    FEMALE("女声", "小习"),
    MALE("男声", "小刻");

    companion object {
        fun parse(raw: String): PodcastSpeakerRole? {
            val s = raw.trim().lowercase()
            if (s.isEmpty()) return null
            return when {
                s == "a" || s == "f" || s.contains("女") || s.contains("female") ||
                    s.contains("小习") || s.contains("host_a") || s.contains("hosta") ||
                    (s.startsWith("主持人") && s.endsWith("a")) -> FEMALE
                s == "b" || s == "m" || s.contains("男") || s.contains("male") ||
                    s.contains("小刻") || s.contains("host_b") || s.contains("hostb") ||
                    (s.startsWith("主持人") && s.endsWith("b")) -> MALE
                else -> null
            }
        }
    }
}

@Serializable
data class PodcastLine(val speaker: PodcastSpeakerRole, val text: String)

@Serializable
data class PodcastChapter(
    val title: String,
    val text: String,
    /** 对话式章节：按句轮流给男女声 TTS；旧版只有 text 时视为女声独白，保证向后兼容 */
    val lines: List<PodcastLine> = emptyList()
) {
    fun dialogue(): List<PodcastLine> = lines.ifEmpty { listOf(PodcastLine(PodcastSpeakerRole.FEMALE, text)) }
}

@Serializable
data class PodcastScript(
    val title: String,
    val summary: String = "",
    val chapters: List<PodcastChapter> = emptyList(),
    val generatedAt: Long = 0L
) {
    val totalChars: Int get() = chapters.sumOf { ch -> ch.dialogue().sumOf { it.text.length } }
    val estimatedMinutes: Int get() = (totalChars / 220).coerceAtLeast(1)
    val isDialogue: Boolean get() = chapters.any { it.lines.size > 1 }
}

/** 进程内保留最近一期播客，切换页面后回来还在（进程被杀后清空，不写数据库）。 */
object PodcastDraftStore {
    @Volatile var last: PodcastScript? = null
    @Volatile var lastSourceLabel: String = ""
    @Volatile var lastTodoId: Long? = null
    /** 0.4.6：当前草稿属于哪个对话空间（防止从别的待办/学科进入时误显示旧播客） */
    @Volatile var lastScopeKey: String = ""
}
