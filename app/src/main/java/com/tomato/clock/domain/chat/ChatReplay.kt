package com.tomato.clock.domain.chat

import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.podcast.PodcastScript
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 0.4.7：AI 讲题 / 播客回到对话后的「再听一次」——消息 id 对应的轻量动作元数据。 */
object ChatReplayKind {
    const val LECTURE = "lecture"
    const val PODCAST = "podcast"
    const val NONE = ""
}

object ChatReplayCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encodeLecture(lesson: LectureLesson): String = json.encodeToString(lesson)
    fun decodeLecture(payload: String): LectureLesson? =
        runCatching { json.decodeFromString<LectureLesson>(payload) }.getOrNull()

    fun encodePodcast(script: PodcastScript): String = json.encodeToString(script)
    fun decodePodcast(payload: String): PodcastScript? =
        runCatching { json.decodeFromString<PodcastScript>(payload) }.getOrNull()

    fun buttonLabel(kind: String): String = when (kind) {
        ChatReplayKind.LECTURE -> "▶ 再听一次讲题"
        ChatReplayKind.PODCAST -> "▶ 再听一次播客"
        else -> ""
    }
}
