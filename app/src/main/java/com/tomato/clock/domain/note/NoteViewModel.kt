package com.tomato.clock.domain.note

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.ai.AiResult
import com.tomato.clock.data.repository.NotePhotoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class NoteViewModel(
    private val notePhotoRepository: NotePhotoRepository,
    private val analyzer: NoteAnalyzer,
    private val filesDir: File,
    private val now: () -> Long
) : ViewModel() {

    val photos = notePhotoRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val aiState = MutableStateFlow<String>("")
    val aiMessage: StateFlow<String> = aiState

    /** 拍照落盘：photo 文件以预生成 id 命名（先 add 拿 id，再写文件，再 updatePath 语义由实现保证） */
    fun savePhoto(jpegBytes: ByteArray, subject: String, todoId: Long?) {
        viewModelScope.launch {
            val id = notePhotoRepository.add(
                subject = subject.take(30), todoId = todoId,
                photoPath = "", takenAt = now()
            )
            val relative = "photos/$id.jpg"
            // 0.4.18：落盘失败（磁盘满/IO 异常）时回滚刚插入的空路径记录，避免留下「有记录无文件」的脏数据
            val written = runCatching {
                withContext(Dispatchers.IO) {
                    val dir = File(filesDir, "photos").apply { mkdirs() }
                    File(dir, "$id.jpg").writeBytes(jpegBytes)
                }
            }.isSuccess
            if (!written) {
                runCatching { notePhotoRepository.remove(id) }
                aiState.value = "照片保存失败：存储空间不足或文件不可写"
                return@launch
            }
            // 002 契约无 updatePath；photoPath 由本类经 saveAiAnalysis 之外的通道——
            // 落盘硬性要求：002 T4 授权扩展（见下方 §3.3 说明）在 NotePhotoRepository 追加：
            notePhotoRepository.updatePhotoPath(id, relative)
        }
    }

    /** AI 分析：读取文件 → 压缩 → base64 → analyzer；失败仅提示不丢数据 */
    fun analyzeNote(id: Long) {
        viewModelScope.launch {
            val entity = notePhotoRepository.get(id) ?: return@launch
            aiState.value = "分析中…"
            // 0.4.18：photoPath 为空时 File(filesDir, "") 指向目录，file.exists() 为 true 后 readBytes 抛异常会崩溃；
            // 同时损坏/超大图片解码异常也必须收成提示，不能炸在 IO 协程里。
            val base64 = withContext(Dispatchers.IO) {
                if (entity.photoPath.isBlank()) return@withContext null
                val file = File(filesDir, entity.photoPath)
                if (!file.isFile) return@withContext null
                runCatching {
                    val raw = file.readBytes()
                    val compressed = ImageCompressor.scaleDownToMax1024(raw)
                    android.util.Base64.encodeToString(compressed, android.util.Base64.NO_WRAP)
                }.getOrNull()
            }
            if (base64 == null) {
                aiState.value = "照片文件缺失或已损坏"
                return@launch
            }
            when (val r = analyzer.analyze(base64, entity.subject)) {
                is AiResult.Success -> {
                    notePhotoRepository.saveAiAnalysis(id, r.data)
                    aiState.value = "分析完成"
                }
                is AiResult.Failure -> aiState.value = failureMessage(r)
            }
        }
    }

    fun remove(id: Long) {
        viewModelScope.launch {
            val entity = notePhotoRepository.get(id) ?: return@launch
            withContext(Dispatchers.IO) {
                File(filesDir, entity.photoPath).delete()
            }
            notePhotoRepository.remove(id)
        }
    }

    private fun failureMessage(result: AiResult.Failure): String = when (result) {
        is AiResult.Failure.Disabled -> "未配置 AI，请在设置页配置后使用"
        is AiResult.Failure.Network -> "网络不可用，请检查网络后重试"
        is AiResult.Failure.Auth -> "API Key 无效或已过期"
        is AiResult.Failure.Quota -> "AI 额度不足"
        is AiResult.Failure.Parse -> "AI 返回格式异常"
        else -> "AI 调用失败"
    }
}

/** 012 §4.3：AI 输入钳制——长边 >1024 按比例缩小，统一重压 JPEG 质量 85（原图文件不覆盖） */
object ImageCompressor {
    fun scaleDownToMax1024(jpeg: ByteArray): ByteArray {
        val original = android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            ?: return jpeg
        val maxSide = maxOf(original.width, original.height)
        val scaled = if (maxSide <= 1024) original else {
            val ratio = 1024f / maxSide
            android.graphics.Bitmap.createScaledBitmap(
                original,
                (original.width * ratio).toInt().coerceAtLeast(1),
                (original.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        }
        val out = java.io.ByteArrayOutputStream()
        scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
        if (scaled !== original) scaled.recycle()
        original.recycle()
        return out.toByteArray()
    }
}
