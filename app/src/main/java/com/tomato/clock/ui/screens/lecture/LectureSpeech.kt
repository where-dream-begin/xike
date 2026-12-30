package com.tomato.clock.ui.screens.lecture

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.tomato.clock.domain.lecture.LectureStep
import java.util.Locale

/** 本步预计讲多久：AI 给的秒数与旁白字数估算取大，再夹在 4–90 秒；动画与 TTS 共用同一条时间轴。 */
internal fun lectureStepDurationMs(step: LectureStep): Long {
    val byEstimate = step.estimatedSeconds.coerceIn(4, 90) * 1000L
    val byChars = step.narration.length * 190L
    return maxOf(byEstimate, byChars, 4000L).coerceAtMost(90_000L)
}

internal fun lectureProgress(elapsedMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 1f
    return (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

/**
 * 0.3.0：系统 TTS 封装。只负责朗读当前分镜；音画同步由 LecturePlayer 的时间轴负责。
 * 初始化失败 / 无中文引擎时 [ready] 为 false，播放器会自动退化为按节奏定时播放。
 */
class LectureTts(context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    @Volatile private var ready: Boolean = false
    @Volatile var lastReady: Boolean? = null
    @Volatile var onReady: ((Boolean) -> Unit)? = null
    @Volatile var onDone: ((String) -> Unit)? = null
    @Volatile var onError: ((String) -> Unit)? = null
    @Volatile var onStart: ((String) -> Unit)? = null

    init {
        try {
            engine = TextToSpeech(context.applicationContext) { status -> handleInit(status) }
            engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId != null) handler.post { onStart?.invoke(utteranceId) }
                }
                override fun onDone(utteranceId: String?) {
                    if (utteranceId != null) handler.post { onDone?.invoke(utteranceId) }
                }
                @Deprecated("Deprecated in API 21")
                override fun onError(utteranceId: String?) {
                    if (utteranceId != null) handler.post { onError?.invoke(utteranceId) }
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId != null) handler.post { onError?.invoke(utteranceId) }
                }
            })
        } catch (t: Throwable) {
            ready = false
            lastReady = false
        }
    }

    private fun handleInit(status: Int) {
        val ok = status == TextToSpeech.SUCCESS && configureLanguage()
        ready = ok
        lastReady = ok
        handler.post { onReady?.invoke(ok) }
    }

    private fun configureLanguage(): Boolean {
        val e = engine ?: return false
        return try {
            val lang = e.setLanguage(Locale.CHINA)
            val ok = lang != TextToSpeech.LANG_MISSING_DATA && lang != TextToSpeech.LANG_NOT_SUPPORTED
            if (ok) {
                e.setSpeechRate(0.95f * speed)
                e.setPitch(1.0f)
            }
            ok
        } catch (_: Throwable) {
            false
        }
    }

    /** 0.4.27：朗读倍速（1.0 = 原速）；与云 TTS 片段的播放速度保持一致 */
    @Volatile
    var speed: Float = 1f
        set(value) {
            field = value.coerceIn(0.5f, 3.0f)
            val e = engine ?: return
            runCatching { e.setSpeechRate(0.95f * field) }
        }

    /** 仅当引擎已就绪且中文可用时开始朗读；返回 false 则播放器按定时自动播放 */
    fun speak(utteranceId: String, text: String): Boolean {
        val e = engine ?: return false
        if (!ready) return false
        return try {
            runCatching { e.setSpeechRate(0.95f * speed) }
            // 0.4.69：改回 QUEUE_FLUSH——0.4.61 起 spokenCursor 守卫保证同一句只会发起一次朗读，
            // 队列里永远只应有当前句；QUEUE_ADD 在异常路径（如重讲/快速推进）会让旧句残留队列里
            // 排在后面重复读，表现为「同一句话反复朗读」。改 FLUSH 后新句发起时旧句立即出队。
            val r = e.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            r == TextToSpeech.SUCCESS
        } catch (_: Throwable) {
            false
        }
    }

    fun stop() {
        runCatching { engine?.stop() }
    }

    fun shutdown() {
        runCatching { engine?.stop() }
        runCatching { engine?.shutdown() }
        engine = null
        ready = false
    }
}
