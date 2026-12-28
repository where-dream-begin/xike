package com.tomato.clock.domain.lecture.voice

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * 0.4.0 微软免费云 TTS（Edge 朗读通道，无需 Key）：拿到的音频带词级时间戳，
 * 于是字幕能逐字点亮、"念到哪个角"能精确对上画面。
 *
 * 一切失败（离线、403、超时、协议变动）都返回 null，由播放器降级到系统 TTS，绝不抛异常打断讲课。
 */
class EdgeTtsVoice(
    cacheDir: File,
    private val voiceName: String = "zh-CN-XiaoxiaoNeural",
    private val ratePercent: Int = -6,
    private val client: OkHttpClient = defaultClient()
) : LectureVoice {

    override val label: String = "微软云 TTS"

    private val dir: File = File(cacheDir, "lecture-tts").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun synthesize(text: String): VoiceClip? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val key = hash(voiceName + "|" + ratePercent + "|" + clean)
        val audio = File(dir, "$key.mp3")
        val meta = File(dir, "$key.meta")
        if (audio.exists() && audio.length() > 512) {
            return VoiceClip(audio, readMeta(meta), 0L)
        }
        val result = runCatching { download(clean) }.getOrNull() ?: return null
        val (bytes, boundaries) = result
        if (bytes.size < 512) {
            android.util.Log.w("EdgeTts", "audio too short: " + bytes.size)
            return null
        }
        return try {
            audio.writeBytes(bytes)
            meta.writeText(boundaries.joinToString("\n") { "${it.startMs}|${it.endMs}|${it.text}" })
            VoiceClip(audio, boundaries, 0L)
        } catch (_: Throwable) {
            null
        }
    }

    private fun readMeta(meta: File): List<VoiceBoundary> {
        if (!meta.exists()) return emptyList()
        return runCatching {
            meta.readLines().mapNotNull { line ->
                val parts = line.split('|')
                if (parts.size < 3) return@mapNotNull null
                val start = parts[0].toLongOrNull() ?: return@mapNotNull null
                val end = parts[1].toLongOrNull() ?: start
                VoiceBoundary(start, end, parts.drop(2).joinToString("|"))
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun download(text: String): Pair<ByteArray, List<VoiceBoundary>>? =
        suspendCancellableCoroutine { cont ->
            val audio = ByteArrayOutputStream()
            val boundaries = ArrayList<VoiceBoundary>()
            var done = false

            fun finish(ok: Boolean) {
                if (done) return
                done = true
                if (!cont.isActive) return
                cont.resume(if (ok && audio.size() > 0) audio.toByteArray() to boundaries else null)
            }

            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(configFrame())
                    webSocket.send(ssmlFrame(text))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    when {
                        text.contains("Path:turn.end") -> {
                            runCatching { webSocket.close(1000, null) }
                            finish(true)
                        }
                        text.contains("Path:audio.metadata") -> boundaries += parseMetadata(text)
                    }
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val data = bytes.toByteArray()
                    if (data.size < 2) return
                    val headerLen = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
                    if (data.size < 2 + headerLen) return
                    val header = String(data, 2, headerLen, Charsets.UTF_8)
                    if (!header.contains("Path:audio")) return
                    audio.write(data, 2 + headerLen, data.size - 2 - headerLen)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    android.util.Log.w("EdgeTts", "synthesize failed: " + t.message + " code=" + (response?.code ?: -1))
                    finish(false)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    finish(audio.size() > 0)
                }
            }

            val ws = client.newWebSocket(buildRequest(), listener)
            cont.invokeOnCancellation { runCatching { ws.cancel() } }
        }

    private fun buildRequest(): Request {
        val gec = EdgeTtsSign.gec(System.currentTimeMillis() / 1000.0)
        val conn = UUID.randomUUID().toString().replace("-", "")
        val url = "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1" +
            "?TrustedClientToken=" + EdgeTtsSign.TRUSTED_CLIENT_TOKEN +
            "&Sec-MS-GEC=" + gec +
            "&Sec-MS-GEC-Version=" + EdgeTtsSign.GEC_VERSION +
            "&ConnectionId=" + conn
        return Request.Builder()
            .url(url)
            .addHeader("Pragma", "no-cache")
            .addHeader("Cache-Control", "no-cache")
            .addHeader("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
            .addHeader("Accept-Language", "en-US,en;q=0.9")
            .addHeader("Accept-Encoding", "gzip, deflate, br")
            .addHeader("Cookie", "muid=" + EdgeTtsSign.muid() + ";")
            .addHeader(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                    "Chrome/" + EdgeTtsSign.CHROMIUM_MAJOR + ".0.0.0 Safari/537.36 " +
                    "Edg/" + EdgeTtsSign.CHROMIUM_MAJOR + ".0.0.0"
            )
            .build()
    }

    private fun configFrame(): String {
        val payload = "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":" +
            "{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"true\"}," +
            "\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}"
        return "X-Timestamp:" + timestamp() + "\r\n" +
            "Content-Type:application/json; charset=utf-8\r\n" +
            "Path:speech.config\r\n\r\n" + payload + "\r\n"
    }

    private fun ssmlFrame(text: String): String {
        val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
            "<voice name='" + voiceName + "'>" +
            "<prosody pitch='+0Hz' rate='${if (ratePercent >= 0) "+" else ""}$ratePercent%' volume='+0%'>" +
            escapeXml(text) +
            "</prosody></voice></speak>"
        return "X-RequestId:" + UUID.randomUUID().toString().replace("-", "") + "\r\n" +
            "Content-Type:application/ssml+xml\r\n" +
            "X-Timestamp:" + timestamp() + "\r\n" +
            "Path:ssml\r\n\r\n" + ssml
    }

    private fun parseMetadata(frame: String): List<VoiceBoundary> {
        val body = frame.substringAfter("\r\n\r\n", "")
        if (!body.trimStart().startsWith("{")) return emptyList()
        return runCatching {
            val arr = json.parseToJsonElement(body).jsonObject["Metadata"]?.jsonArray ?: return emptyList()
            arr.mapNotNull { el ->
                val obj = el.jsonObject
                if (obj["Type"]?.jsonPrimitive?.contentOrNull != "WordBoundary") return@mapNotNull null
                val d = obj["Data"]?.jsonObject ?: return@mapNotNull null
                val offset = d["Offset"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                val duration = d["Duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                val spoken = d["text"]?.jsonObject?.get("Text")?.jsonPrimitive?.contentOrNull.orEmpty()
                VoiceBoundary(offset / 10_000L, (offset + duration) / 10_000L, spoken)
            }
        }.getOrDefault(emptyList())
    }

    private fun timestamp(): String {
        val fmt = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("'", "&apos;")

    private fun hash(s: String): String {
        val d = MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { String.format("%02x", it) }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build()
    }
}
