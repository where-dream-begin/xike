package com.tomato.clock.ui.screens.podcast

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.tomato.clock.domain.lecture.voice.EdgeTtsVoice
import com.tomato.clock.domain.podcast.PodcastSpeakerRole
import com.tomato.clock.domain.lecture.voice.VoiceClip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

enum class PodcastSpeakResult { CLOUD, LOCAL, FAILED }

/**
 * 0.4.6 播客朗读：先试微软云 TTS（女声 Xiaoxiao / 男声 Yunxi，真·一男一女），
 * 云端失败自动回退到系统 TTS（用音高区分男女）。每句按 speaker 换声音。
 */
class PodcastSpeaker(context: Context) {
    private val appContext = context.applicationContext
    private val cloudFemale = EdgeTtsVoice(appContext.cacheDir, "zh-CN-XiaoxiaoNeural", ratePercent = -2)
    private val cloudMale = EdgeTtsVoice(appContext.cacheDir, "zh-CN-YunxiNeural", ratePercent = -4)
    private var cloudFailures = 0
    @Volatile private var cloudDisabled = false

    private val ready = CompletableDeferred<Boolean>()
    private var tts: TextToSpeech? = null
    private var currentDone: CompletableDeferred<Unit>? = null
    private var languageReady = false
    private var player: MediaPlayer? = null

    init {
        tts = TextToSpeech(appContext) { status -> ready.complete(status == TextToSpeech.SUCCESS) }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { currentDone?.complete(Unit) }
            @Deprecated("Deprecated in API 21")
            override fun onError(utteranceId: String?) { currentDone?.completeExceptionally(IllegalStateException("TTS error")) }
            override fun onError(utteranceId: String?, errorCode: Int) {
                currentDone?.completeExceptionally(IllegalStateException("TTS error $errorCode"))
            }
        })
    }

    /** 朗读一句；优先云端，失败回退系统 TTS。 */
    suspend fun speak(text: String, role: PodcastSpeakerRole): PodcastSpeakResult {
        if (text.isBlank()) return PodcastSpeakResult.LOCAL
        if (!cloudDisabled) {
            val voice = if (role == PodcastSpeakerRole.FEMALE) cloudFemale else cloudMale
            val clip = withTimeoutOrNull(12_000L) { voice.synthesize(text) }
            if (clip != null && playClip(clip)) return PodcastSpeakResult.CLOUD
            cloudFailures++
            if (cloudFailures >= 2) cloudDisabled = true
        }
        return if (speakLocal(text, role)) PodcastSpeakResult.LOCAL else PodcastSpeakResult.FAILED
    }

    private suspend fun playClip(clip: VoiceClip): Boolean {
        val mp = MediaPlayer()
        return try {
            mp.setDataSource(clip.file.absolutePath)
            mp.prepare()
            val done = CompletableDeferred<Unit>()
            mp.setOnCompletionListener { done.complete(Unit) }
            mp.setOnErrorListener { _, _, _ -> done.completeExceptionally(IllegalStateException("播客音频播放失败")); true }
            mp.start()
            player = mp
            withTimeoutOrNull(180_000L) { done.await() } != null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        } finally {
            if (player === mp) {
                runCatching { if (mp.isPlaying) mp.stop() }
                runCatching { mp.release() }
                player = null
            }
        }
    }

    private suspend fun speakLocal(text: String, role: PodcastSpeakerRole): Boolean {
        val ok = withTimeoutOrNull(6_000L) { ready.await() } ?: false
        if (!ok) return false
        val engine = tts ?: return false
        if (!languageReady) {
            val lang = runCatching { engine.setLanguage(Locale.CHINA) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            languageReady = lang != TextToSpeech.LANG_MISSING_DATA && lang != TextToSpeech.LANG_NOT_SUPPORTED
            if (!languageReady) return false
            runCatching { engine.setSpeechRate(0.98f) }
        }
        // 本地 TTS 一般只有一个中文音色：用音高模拟男女声，至少听得出是两人。
        runCatching { engine.setPitch(if (role == PodcastSpeakerRole.FEMALE) 1.14f else 0.84f) }
        val done = CompletableDeferred<Unit>()
        currentDone = done
        val result = runCatching {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "podcast-${role.name}-${System.nanoTime()}")
        }.getOrDefault(TextToSpeech.ERROR)
        if (result != TextToSpeech.SUCCESS) return false
        return try {
            withTimeout(180_000L) { done.await() }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    fun stop() {
        currentDone = null
        runCatching { player?.stop() }
        runCatching { tts?.stop() }
    }

    fun release() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        runCatching { cloudFemale.close() }
        runCatching { cloudMale.close() }
    }
}
