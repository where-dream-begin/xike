package com.tomato.clock.ui.screens.lecture

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import com.tomato.clock.domain.lecture.voice.EdgeTtsVoice
import com.tomato.clock.domain.lecture.voice.LectureVoice
import com.tomato.clock.domain.lecture.voice.VoiceClip
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 0.4.0 讲解员：优先用微软免费云 TTS（带词级时间戳），连续失败后自动降级到系统 TTS。
 * 上层播放器只管「念这一句、给我进度」，不用关心底层是哪套引擎。
 */
class LectureNarrator(context: Context) {

    private val appContext = context.applicationContext
    private val system = LectureTts(appContext)
    private val cloud: LectureVoice = EdgeTtsVoice(appContext.cacheDir)
    private val handler = Handler(Looper.getMainLooper())

    private var player: MediaPlayer? = null
    private var failures = 0

    var onSystemReady: ((Boolean) -> Unit)? = null
    var onSystemDone: ((String) -> Unit)? = null

    init {
        system.onReady = { ok -> onSystemReady?.invoke(ok) }
        system.onDone = { id -> onSystemDone?.invoke(id) }
        system.onError = { id -> onSystemDone?.invoke(id) }
    }

    val cloudAvailable: Boolean get() = failures < 2

    val voiceLabel: String get() = if (cloudAvailable) cloud.label else "系统 TTS"

    /** 合成一句；失败返回 null（播放器改用系统 TTS），连续两次失败就不再尝试云端 */
    suspend fun clip(say: String): VoiceClip? {
        if (!cloudAvailable) return null
        val result = withTimeoutOrNull(15_000L) { cloud.synthesize(say) }
        if (result == null) failures += 1 else failures = 0
        return result
    }

    fun playClip(clip: VoiceClip, onDone: () -> Unit): Boolean {
        stopPlayer()
        return try {
            val mp = MediaPlayer()
            mp.setDataSource(clip.file.absolutePath)
            mp.prepare()
            mp.setOnCompletionListener {
                handler.post { onDone() }
            }
            mp.start()
            player = mp
            true
        } catch (_: Throwable) {
            stopPlayer()
            false
        }
    }

    fun positionMs(): Long = runCatching { player?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)

    fun durationMs(): Long = runCatching { player?.duration?.toLong() ?: 0L }.getOrDefault(0L)

    fun isPlaying(): Boolean = runCatching { player?.isPlaying == true }.getOrDefault(false)

    fun systemSpeak(uid: String, text: String): Boolean = system.speak(uid, text)

    fun stop() {
        stopPlayer()
        system.stop()
    }

    fun release() {
        stopPlayer()
        runCatching { cloud.close() }
        system.shutdown()
    }

    private fun stopPlayer() {
        val mp = player
        player = null
        if (mp != null) {
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
    }
}
