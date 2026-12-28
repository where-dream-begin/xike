package com.tomato.clock.service.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** 0.4.23：一次更新检查的结果。 */
data class UpdateInfo(
    val version: String,
    val notes: String,
    /** 优先 APK 资产地址；没有资产时回退到 release 页面 */
    val downloadUrl: String,
    val releaseUrl: String,
    /** 实际命中的接口（direct / 大陆镜像），便于提示网络状态 */
    val endpoint: String
)

/**
 * 0.4.23 自动检测更新（仓库 where-dream-begin/xike）。
 *
 * 大陆网络优化：默认先走大陆可用的镜像接口（kkgithub / gh-proxy / ghfast），失败再回退 GitHub 官方 API；
 * 设置页可关闭「镜像优先」改为直连优先。检查结果只用于提示，不自动下载安装。
 */
object UpdateChecker {
    const val REPO = "where-dream-begin/xike"
    const val GITHUB_REPO_URL = "https://github.com/where-dream-begin/xike"
    const val GITHUB_RELEASES_URL = "$GITHUB_REPO_URL/releases"
    private const val DIRECT_API = "https://api.github.com/repos/$REPO/releases/latest"
    private const val DIRECT_TAGS_API = "https://api.github.com/repos/$REPO/tags?per_page=30"
    private val MIRROR_ENDPOINTS = listOf(
        "https://api.kkgithub.com/repos/$REPO/releases/latest",
        "https://gh-proxy.com/$DIRECT_API",
        "https://ghfast.top/$DIRECT_API"
    )
    private val MIRROR_TAGS_ENDPOINTS = listOf(
        "https://api.kkgithub.com/repos/$REPO/tags?per_page=30",
        "https://gh-proxy.com/$DIRECT_TAGS_API",
        "https://ghfast.top/$DIRECT_TAGS_API"
    )
    private val SEMVER = Regex("""^[vV]?\d+(\.\d+){1,2}$""")

    private class HttpStatusException(val code: Int) : Exception("HTTP $code")

    /** 从 tag 列表中挑出最高的语义化版本号（忽略非版本标签）。 */
    internal fun highestTagVersion(names: List<String>): String? {
        var best: String? = null
        for (raw in names) {
            val name = raw.trim()
            if (!SEMVER.matches(name)) continue
            val version = name.removePrefix("v").removePrefix("V")
            if (best == null || isNewer(best, version)) best = version
        }
        return best
    }

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
    private val json = Json { ignoreUnknownKeys = true }

    /** 语义化版本比较：v0.4.23 > 0.4.22；容忍后缀与不等长段。 */
    fun isNewer(current: String, remote: String): Boolean {
        fun parts(v: String): List<Int> = v.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-').split('.').mapNotNull { it.toIntOrNull() }
        val a = parts(current)
        val b = parts(remote)
        if (b.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (y != x) return y > x
        }
        return false
    }

    fun check(currentVersion: String, mirrorFirst: Boolean = true): Result<UpdateInfo> {
        val endpoints = if (mirrorFirst) {
            MIRROR_ENDPOINTS + DIRECT_API
        } else {
            listOf(DIRECT_API) + MIRROR_ENDPOINTS
        }
        var lastError: Throwable? = null
        for (endpoint in endpoints) {
            try {
                val request = Request.Builder()
                    .url(endpoint)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "xike/$currentVersion")
                    .build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw HttpStatusException(resp.code)
                    val body = resp.body?.string().orEmpty()
                    val obj = json.parseToJsonElement(body).jsonObject
                    val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        .ifBlank { obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty() }
                    val version = tag.removePrefix("v").removePrefix("V").trim()
                    if (version.isBlank()) error("响应缺少版本号")
                    val releaseUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull ?: GITHUB_REPO_URL
                    val assetUrl = runCatching {
                        obj["assets"]?.jsonArray?.firstOrNull { el ->
                            el.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk", ignoreCase = true) == true
                        }?.jsonObject?.get("browser_download_url")?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    val notes = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim().take(1200)
                    return Result.success(
                        UpdateInfo(
                            version = version,
                            notes = notes,
                            downloadUrl = assetUrl ?: releaseUrl,
                            releaseUrl = releaseUrl,
                            endpoint = endpoint
                        )
                    )
                }
            } catch (t: Throwable) {
                lastError = t
            }
        }
        // 0.4.24：仓库尚未发布 Release（404）时，回退读取版本 tag；仍没有则给出明确指引
        val tagEndpoints = if (mirrorFirst) MIRROR_TAGS_ENDPOINTS + DIRECT_TAGS_API else listOf(DIRECT_TAGS_API) + MIRROR_TAGS_ENDPOINTS
        var tagError: Throwable? = null
        for (endpoint in tagEndpoints) {
            try {
                val request = Request.Builder()
                    .url(endpoint)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "xike/$currentVersion")
                    .build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw HttpStatusException(resp.code)
                    val body = resp.body?.string().orEmpty()
                    val arr = json.parseToJsonElement(body).jsonArray
                    val names = arr.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
                    val best = highestTagVersion(names)
                    if (best != null) {
                        return Result.success(
                            UpdateInfo(
                                version = best,
                                notes = "检测到版本标签 v$best，但仓库尚未发布带 APK 的 Release；" +
                                    "点击下方按钮前往 Releases 页面查看（发布 Release 并上传 APK 后即可直接下载）。",
                                downloadUrl = GITHUB_RELEASES_URL,
                                releaseUrl = GITHUB_RELEASES_URL,
                                endpoint = "tags:$endpoint"
                            )
                        )
                    }
                    error("仓库还没有任何版本标签")
                }
            } catch (t: Throwable) {
                tagError = t
            }
        }
        val reason = when {
            lastError is HttpStatusException && lastError.code == 404 ->
                "仓库尚未发布 Release（404）：请作者在 GitHub 创建版本标签并发布 Release（附 APK 资产）"
            lastError is HttpStatusException && lastError.code == 403 ->
                "GitHub API 访问受限（403，可能触发限流），请稍后重试或关闭镜像优先"
            tagError is HttpStatusException && tagError.code == 404 && lastError == null ->
                "仓库尚未发布任何版本标签或 Release"
            else -> lastError?.message ?: tagError?.message ?: "无法连接更新服务"
        }
        return Result.failure(IllegalStateException(reason))
    }
}
