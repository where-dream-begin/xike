package com.tomato.clock.domain.lecture.voice

import java.io.File

/** 一段合成好的语音：mp3 文件 + 词级时间点（用于字幕卡拉 OK 与画面切换） */
data class VoiceClip(
    val file: File,
    val boundaries: List<VoiceBoundary> = emptyList(),
    val durationMs: Long = 0L
)

data class VoiceBoundary(val startMs: Long, val endMs: Long, val text: String)

/**
 * 语音层可替换接口：默认走微软免费云 TTS（带词级时间戳），失败/离线时播放器自动降级到系统 TTS。
 */
interface LectureVoice {
    val label: String

    /** 合成一句；返回 null 表示本次不可用（调用方应降级），不抛异常 */
    suspend fun synthesize(text: String): VoiceClip?

    fun close() {}
}
