package com.tomato.clock.domain.workspace

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import com.tomato.clock.ai.InputModality
import com.tomato.clock.domain.lecture.OcrClient
import com.tomato.clock.domain.lecture.OcrResult
import com.tomato.clock.domain.note.ImageCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** 上传 / 解析进度：直接显示在待办的 todospace 抽屉与输入舱上传按钮上。 */
enum class ParseStage { READING, CONVERTING, ANALYZING, SAVING, DONE, FAILED }

data class WorkspaceParseProgress(
    val stage: ParseStage,
    val message: String,
    /** 0..100；null 表示当前阶段总耗时未知（界面用不确定进度条） */
    val percent: Int? = null,
    val bytesRead: Long = 0L,
    val totalBytes: Long = 0L
) {
    val fraction: Float? get() = percent?.let { (it / 100f).coerceIn(0f, 1f) }
}

/** 上传文档/照片 → 统一转为 Markdown 中间层，供 AI 分段读取 / 召回 */
data class WorkspaceParseResult(
    val ok: Boolean,
    val title: String = "",
    val kind: String = "upload",
    val content: String = "",
    val message: String = "",
    val formatLabel: String = "",
    /** 本地解析器不认识该格式，可询问用户是否同意免费在线转换（0.4.7） */
    val unsupportedFormat: Boolean = false
)

private class ParseException(message: String) : Exception(message)

/**
 * 0.4.4 文档解析管线：
 * 1) 不同格式走不同的提取器（Word 段落/表格、幻灯片按页、表格工作表、EPUB 章节、HTML、CSV…），
 *    统一产出 Markdown 中间文档；
 * 2) 图片与 PDF 走视觉模型逐页 OCR 成 Markdown；
 * 3) 每个阶段回调进度，todospace 显示「上传 → 转换 → 识别 → 写入」；
 * 4) 不再把正文截在 2 万字（只有超过 120 万字才带明确说明截断）。
 */
class WorkspaceFileParser(
    private val context: Context,
    private val aiClient: AiClient,
    /** 主模型不支持图片输入时的回退 OCR 模型（用户设置里的 AI讲题 · OCR） */
    private val ocrClient: OcrClient? = null
) {

    suspend fun parse(
        uri: Uri,
        subjectHint: String = "",
        onProgress: (WorkspaceParseProgress) -> Unit = {},
        /** 用户已同意上传到免费在线平台（仅 UNKNOWN 格式会用到） */
        allowOnline: Boolean = false
    ): WorkspaceParseResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = displayName(uri)
        val mime = resolver.getType(uri).orEmpty().lowercase()
        val format = DocumentFormatDetector.detect(name, mime)
        val total = sizeOf(uri)
        // 0.4.68（E-230）：选择器接受任意类型文件，误选大视频/镜像全量读入会 OOM 崩溃；体积已知且超限直接拒绝
        if (total > MAX_SOURCE_BYTES) {
            val msg = "文件过大：${total / (1024 * 1024)} MB，超过 ${MAX_SOURCE_BYTES / (1024 * 1024)} MB 上限。请压缩或拆分后再上传"
            onProgress(WorkspaceParseProgress(ParseStage.FAILED, msg))
            return@withContext WorkspaceParseResult(false, title = name, message = msg)
        }
        try {
            when (format) {
                DocumentFormat.IMAGE -> parseImage(uri, name, subjectHint, total, onProgress)
                DocumentFormat.PDF -> parsePdf(uri, name, subjectHint, total, onProgress)
                DocumentFormat.AUDIO -> parseMedia(uri, name, subjectHint, total, mime, onProgress, InputModality.AUDIO)
                DocumentFormat.VIDEO -> parseMedia(uri, name, subjectHint, total, mime, onProgress, InputModality.VIDEO)
                DocumentFormat.UNKNOWN -> if (allowOnline) {
                    parseOnline(uri, name, subjectHint, total, onProgress)
                } else {
                    WorkspaceParseResult(
                        false, title = name,
                        message = "本地暂不支持该格式。点下方确认后可用免费在线平台 inktomd.com 转换（文件会上传至第三方）；也可另存为 " + DocumentFormatDetector.supportedLabel(),
                        unsupportedFormat = true
                    )
                }
                else -> parseConvertible(uri, name, format, total, onProgress)
            }
        } catch (e: ParseException) {
            onProgress(WorkspaceParseProgress(ParseStage.FAILED, e.message ?: "解析失败"))
            WorkspaceParseResult(false, title = name, message = e.message ?: "解析失败")
        } catch (e: Exception) {
            val msg = "资料解析失败：${e.message ?: e.javaClass.simpleName}"
            onProgress(WorkspaceParseProgress(ParseStage.FAILED, msg))
            WorkspaceParseResult(false, title = name, message = msg)
        }
    }

    /** 文本 / 文档类：先读字节（显示上传进度），再按格式转 Markdown。 */
    private fun parseConvertible(
        uri: Uri, name: String, format: DocumentFormat, total: Long,
        onProgress: (WorkspaceParseProgress) -> Unit
    ): WorkspaceParseResult {
        val bytes = readWithProgress(uri, total, onProgress)
        onProgress(WorkspaceParseProgress(ParseStage.CONVERTING, convertMessage(format), percent = null, bytesRead = bytes.size.toLong(), totalBytes = total))
        val converted = DocumentMarkdownConverter.convert(format, bytes, name)
        val content = capMarkdown(converted, name)
        onProgress(WorkspaceParseProgress(ParseStage.DONE, "已转为 Markdown · ${content.length} 字", percent = 100, bytesRead = bytes.size.toLong(), totalBytes = total))
        return WorkspaceParseResult(true, title = name, kind = "upload", content = content, formatLabel = format.label)
    }

    private fun convertMessage(format: DocumentFormat): String = when (format) {
        DocumentFormat.DOCX -> "提取 Word 段落与表格 → Markdown"
        DocumentFormat.PPTX -> "按页提取幻灯片与备注 → Markdown"
        DocumentFormat.XLSX -> "逐工作表提取单元格 → Markdown 表格"
        DocumentFormat.EPUB -> "读取 EPUB 章节 → Markdown"
        DocumentFormat.HTML -> "清理网页标签 → Markdown"
        DocumentFormat.CSV -> "解析 CSV → Markdown 表格"
        DocumentFormat.RTF -> "提取 RTF 文本 → Markdown"
        DocumentFormat.JSON -> "JSON → Markdown 代码块"
        DocumentFormat.XML -> "XML → Markdown 代码块"
        DocumentFormat.MARKDOWN -> "校验 Markdown 正文"
        DocumentFormat.TEXT -> "文本 → Markdown"
        DocumentFormat.ODT -> "提取 OpenDocument 文本 → Markdown"
        DocumentFormat.ODS -> "逐工作表提取 OpenDocument 表格 → Markdown"
        DocumentFormat.ODP -> "按页提取 OpenDocument 演示 → Markdown"
        DocumentFormat.UNKNOWN -> "免费在线平台 inktomd.com → Markdown"
        else -> "转换为 Markdown"
    }

    /** 0.4.7：本地不支持的格式 → 用户同意后走 inktomd 免费公开 API，统一成 Markdown 中间文档。 */
    private suspend fun parseOnline(
        uri: Uri, name: String, subjectHint: String, total: Long,
        onProgress: (WorkspaceParseProgress) -> Unit
    ): WorkspaceParseResult {
        val bytes = readWithProgress(uri, total, onProgress)
        onProgress(
            WorkspaceParseProgress(
                ParseStage.CONVERTING,
                "正在使用免费在线平台 inktomd.com 转换（原文件会上传至第三方）…",
                percent = null, bytesRead = bytes.size.toLong(), totalBytes = total
            )
        )
        val markdown = try {
            OnlineMarkdownConverter.convert(bytes, name)
        } catch (e: Exception) {
            throw ParseException("免费在线转换失败：${e.message ?: "网络异常"}。可稍后重试，或把文件另存为 " + DocumentFormatDetector.supportedLabel())
        }
        val content = capMarkdown(
            "> 已通过免费在线平台 inktomd.com 转换为 Markdown · 源格式：${name.substringAfterLast('.', "未知").uppercase()} · 来源：$name\n\n" + markdown,
            name
        )
        onProgress(WorkspaceParseProgress(ParseStage.DONE, "在线转换完成 · ${content.length} 字", percent = 100, bytesRead = bytes.size.toLong(), totalBytes = total))
        return WorkspaceParseResult(true, title = name, kind = "upload", content = content, formatLabel = "在线转换")
    }

    private suspend fun parseImage(
        uri: Uri, name: String, subjectHint: String, total: Long,
        onProgress: (WorkspaceParseProgress) -> Unit
    ): WorkspaceParseResult {
        val raw = readWithProgress(uri, total, onProgress)
        val hasMain = mainSupportsImage()
        val hasOcr = ocrAvailable()
        if (!hasMain && !hasOcr) {
            throw ParseException("当前配置的模型不支持图片输入，也未配置 OCR 模型。请在设置里选择支持图片的多模态模型，或配置 OCR 模型后再上传。")
        }
        onProgress(WorkspaceParseProgress(
            ParseStage.ANALYZING,
            if (hasMain) "正在用当前多模态模型识别图片全部文字 → Markdown" else "当前模型不支持图片，回退 OCR 模型识别 → Markdown",
            percent = null, bytesRead = raw.size.toLong(), totalBytes = total
        ))
        val compressed = runCatching { ImageCompressor.scaleDownToMax1024(raw) }.getOrDefault(raw)
        val prompt = "你是学习资料 OCR 与结构化助手。请把这张学习资料图片里的内容完整转写为可读的 Markdown：" +
            "保留标题层级、列表、表格、公式；只做转写与必要排版，不要只写摘要，不要省略原文，不要编造图片里没有的内容。" +
            "学科提示：${subjectHint.ifBlank { "未标注" }}。直接输出 Markdown 正文。"
        val text = recognize(compressed, prompt, failurePrefix = "图片解析失败")
        val content = capMarkdown(text, name)
        onProgress(WorkspaceParseProgress(ParseStage.DONE, "图片已转为 Markdown · ${content.length} 字", percent = 100, bytesRead = raw.size.toLong(), totalBytes = total))
        return WorkspaceParseResult(true, title = name, kind = "photo", content = content, formatLabel = DocumentFormat.IMAGE.label + if (!hasMain && hasOcr) " · OCR回退" else "")
    }

    /** 0.4.8：音频 / 视频只有“当前多模态模型支持”时才走 API；否则明确提示，不做盲目的 base64 发送。 */
    private suspend fun parseMedia(
        uri: Uri, name: String, subjectHint: String, total: Long, mime: String,
        onProgress: (WorkspaceParseProgress) -> Unit, modality: InputModality
    ): WorkspaceParseResult {
        val label = modality.label
        val raw = readWithProgress(uri, total, onProgress)
        val supported = runCatching { aiClient.supportsInput(modality) }.getOrDefault(false)
        if (!supported) {
            val extra = if (modality == InputModality.IMAGE) "，或配置 OCR 模型" else ""
            throw ParseException("当前配置的模型不支持${label}输入，无法转写为 Markdown。请切换或配置声明支持${label}输入的多模态模型${extra}后再上传。")
        }
        if (raw.size > MAX_MEDIA_BYTES) {
            throw ParseException("${label}文件过大（${raw.size / 1048576} MB），超过多模态模型单次输入上限 ${MAX_MEDIA_BYTES / 1048576} MB；请压缩或切分后再上传。")
        }
        onProgress(WorkspaceParseProgress(ParseStage.ANALYZING, "正在用当前多模态模型转写${label} → Markdown", percent = null, bytesRead = raw.size.toLong(), totalBytes = total))
        val base64 = Base64.encodeToString(raw, Base64.NO_WRAP)
        val prompt = "这是学习资料${label}（${name}）。请把其中的全部可学习内容完整转写为 Markdown：" +
            "保留讲解结构、关键概念、公式、例子与结论；不要只写摘要、不要省略重要内容、不要编造没有出现的内容。" +
            "学科提示：${subjectHint.ifBlank { "未标注" }}。直接输出 Markdown 正文。"
        val content: ChatContent = when (modality) {
            InputModality.AUDIO -> ChatContent.WithAudio(prompt, base64, audioFormat(name, mime))
            InputModality.VIDEO -> ChatContent.WithVideo(prompt, base64, mime.ifBlank { "video/mp4" })
            else -> throw ParseException("不支持的媒体模态")
        }
        val result = aiClient.complete(ChatRequest(
            messages = listOf(ChatMessage(ChatRole.USER, content)),
            maxTokens = 6000
        ))
        val text = when (result) {
            is AiResult.Success -> result.data.content.trim().ifBlank { throw ParseException("${label}转写失败：AI 返回内容为空") }
            is AiResult.Failure -> throw ParseException("${label}转写失败：${failureText(result)}")
        }
        val markdown = capMarkdown("> 已由多模态模型转写为 Markdown · 源格式：${label} · 来源：${name}\n\n$text", name)
        onProgress(WorkspaceParseProgress(ParseStage.DONE, "${label}已转为 Markdown · ${markdown.length} 字", percent = 100, bytesRead = raw.size.toLong(), totalBytes = total))
        return WorkspaceParseResult(true, title = name, kind = "upload", content = markdown, formatLabel = "$label · 多模态模型")
    }

    private fun audioFormat(name: String, mime: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext == "wav" || mime.contains("wav") -> "wav"
            ext == "mp3" || mime.contains("mpeg") -> "mp3"
            ext.isNotBlank() -> ext
            else -> "mp3"
        }
    }

    private suspend fun mainSupportsImage(): Boolean =
        runCatching { aiClient.supportsInput(InputModality.IMAGE) }.getOrDefault(false)

    private suspend fun ocrAvailable(): Boolean =
        runCatching { ocrClient?.isConfigured() == true }.getOrDefault(false)

    private suspend fun parsePdf(
        uri: Uri, name: String, subjectHint: String, total: Long,
        onProgress: (WorkspaceParseProgress) -> Unit
    ): WorkspaceParseResult {
        val bytes = readWithProgress(uri, total, onProgress)
        if (!mainSupportsImage() && !ocrAvailable()) {
            throw ParseException("当前配置的模型不支持图片输入，也未配置 OCR 模型；PDF 无法逐页识别。请在设置里选择支持图片的多模态模型，或配置 OCR 模型后再上传。")
        }
        val tmp = File.createTempFile("workspace-pdf-", ".pdf", context.cacheDir)
        tmp.writeBytes(bytes)
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount
            if (totalPages <= 0) throw ParseException("PDF 没有可读取的页面")
            val limit = minOf(totalPages, MAX_PDF_PAGES)
            val sb = StringBuilder()
            for (i in 0 until limit) {
                onProgress(
                    WorkspaceParseProgress(
                        ParseStage.ANALYZING,
                        "识别 PDF 第 ${i + 1}/$limit 页 → Markdown",
                        percent = (i * 100 / limit),
                        bytesRead = bytes.size.toLong(),
                        totalBytes = total
                    )
                )
                val page = renderer.openPage(i)
                val jpeg: ByteArray
                try {
                    val ratio = 1800f / maxOf(page.width, page.height).coerceAtLeast(1)
                    val w = (page.width * ratio).toInt().coerceAtLeast(1)
                    val h = (page.height * ratio).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    try {
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
                        jpeg = out.toByteArray()
                    } finally { bmp.recycle() }
                } finally { page.close() }
                val prompt = "这是学习资料 PDF《$name》的第 ${i + 1} 页（共 $totalPages 页）。" +
                    "请把本页全部文字、公式、表格与图表说明完整转写为 Markdown，保留标题/列表/表格结构。" +
                    "只做 OCR 转写，不要总结、不要删减、不要编造；如果本页是空白页就只输出「（空白页）」。" +
                    "学科提示：${subjectHint.ifBlank { "未标注" }}。"
                val pageMd = recognize(jpeg, prompt, "PDF 第 ${i + 1} 页识别失败")
                sb.append("## 第 ").append(i + 1).append(" 页\n\n").append(pageMd.trim()).append("\n\n")
            }
            if (totalPages > limit) {
                sb.append("> 注意：该 PDF 共 $totalPages 页，本次已解析前 $limit 页（单文档页数上限 $MAX_PDF_PAGES）。")
                    .append("其余页面未截断丢弃，请把后续页面另存为单独 PDF 再上传。\n\n")
            }
            val content = capMarkdown("> 已转换为 Markdown · 源格式：PDF · 来源：$name\n\n" + sb.toString().trim(), name)
            onProgress(WorkspaceParseProgress(ParseStage.DONE, "PDF 已转为 Markdown · $limit 页 · ${content.length} 字", percent = 100, bytesRead = bytes.size.toLong(), totalBytes = total))
            return WorkspaceParseResult(true, title = name, kind = "upload", content = content, formatLabel = DocumentFormat.PDF.label)
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            runCatching { tmp.delete() }
        }
    }

    private suspend fun recognize(raw: ByteArray, prompt: String, failurePrefix: String): String {
        val base64 = Base64.encodeToString(raw, Base64.NO_WRAP)
        var mainError: String? = null
        if (mainSupportsImage()) {
            val result = aiClient.complete(
                ChatRequest(
                    messages = listOf(ChatMessage(ChatRole.USER, ChatContent.WithImage(prompt, base64))),
                    maxTokens = 6000
                )
            )
            when (result) {
                is AiResult.Success -> {
                    val text = result.data.content.trim()
                    if (text.isNotBlank()) return text
                    mainError = "AI 返回内容为空"
                }
                is AiResult.Failure -> mainError = failureText(result)
            }
        }
        val ocr = ocrClient
        if (ocr != null && runCatching { ocr.isConfigured() }.getOrDefault(false)) {
            val ocrOutcome = try {
                ocr.recognize(base64, hint = prompt)
            } catch (e: Exception) {
                OcrResult.Failure(e.message?.take(200) ?: "OCR 调用异常")
            }
            when (ocrOutcome) {
                is OcrResult.Success -> {
                    val t = ocrOutcome.text.trim()
                    if (t.isNotBlank()) return t
                    mainError = mainError ?: "OCR 返回内容为空"
                }
                is OcrResult.Failure -> mainError = listOfNotNull(mainError, "OCR 回退失败：${ocrOutcome.message}").joinToString("；")
            }
        }
        throw ParseException("$failurePrefix：${mainError ?: "当前配置的模型不支持图片输入，且未配置 OCR 模型。请选择支持图片的多模态模型或配置 OCR 模型。\n"}")
    }

    private fun readWithProgress(
        uri: Uri, total: Long, onProgress: (WorkspaceParseProgress) -> Unit
    ): ByteArray {
        val resolver = context.contentResolver
        val out = ByteArrayOutputStream(if (total in 1..Int.MAX_VALUE.toLong()) total.toInt() else 16_384)
        var read = 0L
        var lastPercent = -1
        onProgress(WorkspaceParseProgress(ParseStage.READING, "正在上传 · 0 KB", percent = 0, bytesRead = 0, totalBytes = total))
        val input = resolver.openInputStream(uri) ?: throw ParseException("无法读取所选文件")
        input.use { ins ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                if (n == 0) continue
                out.write(buf, 0, n)
                read += n
                // 0.4.68（E-230）：体积未知（sizeOf 返回 -1）时读超上限也要中途拦截，不能等 OOM
                if (out.size() > MAX_SOURCE_BYTES) {
                    throw ParseException("文件超过 ${MAX_SOURCE_BYTES / (1024 * 1024)} MB 上限，请压缩或拆分后再上传")
                }
                val percent = if (total > 0) ((read * 100) / total).toInt().coerceIn(0, 100) else 0
                if (percent != lastPercent) {
                    lastPercent = percent
                    onProgress(
                        WorkspaceParseProgress(
                            ParseStage.READING,
                            "正在上传 · ${read / 1024} KB" + if (total > 0) " / ${total / 1024} KB" else "",
                            percent = if (total > 0) percent else null,
                            bytesRead = read,
                            totalBytes = total
                        )
                    )
                }
            }
        }
        if (out.size() == 0) throw ParseException("文件内容为空，无法加入待办空间")
        return out.toByteArray()
    }

    /** 超过上限时明确告诉用户长度与剩余内容的处理方式，不再无声截断。 */
    private fun capMarkdown(markdown: String, name: String): String {
        if (markdown.length <= MAX_CHARS) return markdown
        return markdown.take(MAX_CHARS) + "\n\n> 注意：$name 转换后共 ${markdown.length} 字，超过单文档上限 $MAX_CHARS 字。" +
            "以上保留前 $MAX_CHARS 字；除此之外的内容并未被分析，请拆分文件后分批上传。\n"
    }

    private fun sizeOf(uri: Uri): Long {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
            }
        }
        return -1L
    }

    private fun failureText(r: AiResult.Failure): String = when (r) {
        is AiResult.Failure.Disabled -> "AI 未配置"
        is AiResult.Failure.Auth -> "AI 鉴权失败"
        is AiResult.Failure.Quota -> "AI 额度不足"
        is AiResult.Failure.Network -> "网络不可用"
        is AiResult.Failure.Parse -> "AI 返回无法解析"
        is AiResult.Failure.Unsupported -> r.detail
    }

    private fun displayName(uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) return n
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "资料"
    }

    companion object {
        /** 单文档正文上限 120 万字；超过时 capMarkdown 会明确提示，不再莫名 2 万字截断。 */
        const val MAX_CHARS = 1_200_000
        /**
         * 0.4.68（E-230）：源文件体积上限（字节）。文件选择器接受任意类型（任意 MIME），全量读入前必须设防，
         * 否则误选几 GB 的视频/镜像直接 OOM 崩溃。照片/文档通常 <30MB，50MB 覆盖绝大多数合法资料。
         */
        const val MAX_SOURCE_BYTES = 50 * 1024 * 1024
        /** 防止一次点击把 300 页 PDF 都送给视觉模型；超过时明确标注未处理页。 */
        const val MAX_PDF_PAGES = 30
        /** 0.4.8：音视频 base64 进请求体的单文件上限（内存与网关请求体都吃不消更大）。 */
        const val MAX_MEDIA_BYTES = 25 * 1024 * 1024
    }
}
