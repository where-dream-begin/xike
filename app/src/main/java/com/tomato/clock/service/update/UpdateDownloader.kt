package com.tomato.clock.service.update

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * 0.4.51：应用内更新下载器。
 * 流式下载 release APK 到 cache/updates/，实时回调进度；下载完成校验确实是本应用安装包；
 * 默认支持大陆镜像前缀（gh-proxy / ghfast），镜像失败自动回退 GitHub 直连。
 */
object UpdateDownloader {

    data class Progress(val downloadedBytes: Long, val totalBytes: Long) {
        val fraction: Float?
            get() = if (totalBytes > 0) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else null
    }

    class DownloadException(message: String) : Exception(message)

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            // 大文件下载不设总超时，靠协程取消与读超时兜底
            .callTimeout(0, TimeUnit.SECONDS)
            .build()
    }

    internal fun candidateUrls(info: UpdateInfo, mirrorFirst: Boolean): List<String> {
        val base = info.downloadUrl.trim()
        if (base.isEmpty() || !base.endsWith(".apk", ignoreCase = true)) return emptyList()
        val mirrors = listOf(
            "https://gh-proxy.com/$base",
            "https://ghfast.top/$base"
        )
        return (if (mirrorFirst) mirrors + base else listOf(base) + mirrors).distinct()
    }

    suspend fun download(
        context: Context,
        info: UpdateInfo,
        mirrorFirst: Boolean,
        onProgress: suspend (Progress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val urls = candidateUrls(info, mirrorFirst)
        if (urls.isEmpty()) throw DownloadException("该版本没有提供 APK 下载链接，请到 Releases 页面下载")

        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "xike-v${info.version}.apk")
        // 清理旧的安装包与残留的半成品
        dir.listFiles()?.forEach { old ->
            if (old.absolutePath != target.absolutePath) runCatching { old.delete() }
        }
        if (target.exists()) runCatching { target.delete() }

        var lastError: Throwable? = null
        for (url in urls) {
            currentCoroutineContext().ensureActive()
            val part = File(dir, target.name + ".part")
            try {
                if (part.exists()) part.delete()
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "xike-update")
                    .build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw DownloadException("HTTP ${resp.code}")
                    val body = resp.body ?: throw DownloadException("下载响应为空")
                    val total = body.contentLength().takeIf { it > 0 } ?: -1L
                    var downloaded = 0L
                    var lastReportAt = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(part).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastReportAt >= 80L) {
                                    lastReportAt = now
                                    onProgress(Progress(downloaded, total))
                                }
                            }
                            output.flush()
                        }
                    }
                    if (downloaded <= 0L) throw DownloadException("下载内容为空")
                    onProgress(Progress(downloaded, total.takeIf { it > 0 } ?: downloaded))
                }
                // 防止镜像返回错误页/半截包：必须是本应用的合法 APK
                val archive = context.packageManager.getPackageArchiveInfo(part.absolutePath, 0)
                if (archive == null || archive.packageName != context.packageName) {
                    throw DownloadException("下载文件不是有效的习刻安装包")
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                return@withContext target
            } catch (c: CancellationException) {
                runCatching { part.delete() }
                throw c
            } catch (t: Throwable) {
                lastError = t
                runCatching { part.delete() }
            }
        }
        throw DownloadException(lastError?.message?.ifBlank { "网络不可用" } ?: "网络不可用")
    }
}
