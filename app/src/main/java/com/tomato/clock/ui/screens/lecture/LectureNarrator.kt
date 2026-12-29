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
    /** 0.4.30：已合成的语音片段缓存（按台词），支持后台预取下一句，消除句间加载延迟 */
    private val clipCache = java.util.concurrent.ConcurrentHashMap<String, VoiceClip>()

    var onSystemReady: ((Boolean) -> Unit)? = null
    var onSystemDone: ((String) -> Unit)? = null

    /** 0.4.27：朗读倍速；云端片段与系统 TTS 同步生效，正在播的片段立即变速 */
    var speed: Float = 1f
        set(value) {
            field = value.coerceIn(0.5f, 3.0f)
            system.speed = field
            runCatching { player?.setPlaybackParams(android.media.PlaybackParams().setSpeed(field)) }
        }

    init {
        system.onReady = { ok -> onSystemReady?.invoke(ok) }
        system.onDone = { id -> onSystemDone?.invoke(id) }
        system.onError = { id -> onSystemDone?.invoke(id) }
    }

    val cloudAvailable: Boolean get() = failures < 2

    val voiceLabel: String get() = if (cloudAvailable) cloud.label else "系统 TTS"

    /** 系统 TTS 是否已就绪（null = 仍在初始化）；供界面在挂载时补读 */
    fun systemLastReady(): Boolean? = system.lastReady

    /** 合成一句；失败返回 null（播放器改用系统 TTS），连续两次失败就不再尝试云端 */
    suspend fun clip(say: String): VoiceClip? {
        clipCache[say]?.let { return it }
        if (!cloudAvailable) return null
        val result = withTimeoutOrNull(15_000L) { cloud.synthesize(say) }
        if (result == null) failures += 1 else {
            failures = 0
            clipCache[say] = result
        }
        return result
    }

    /** 0.4.30：后台预取下一句语音（双缓冲），当前句播放期间提前合成，衔接更顺滑 */
    suspend fun prefetch(say: String) {
        if (say.isBlank() || clipCache.containsKey(say) || !cloudAvailable) return
        withTimeoutOrNull(15_000L) { cloud.synthesize(say) }?.let { clipCache[say] = it }
    }

    fun playClip(clip: VoiceClip, onDone: () -> Unit): Boolean {
        stopPlayer()
        return try {
            val mp = MediaPlayer()
            mp.setDataSource(clip.file.absolutePath)
            mp.prepare()
            // 0.4.27：按当前倍速播放（API 23+；失败保持原速，不影响讲解）
            runCatching { mp.setPlaybackParams(android.media.PlaybackParams().setSpeed(speed)) }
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
