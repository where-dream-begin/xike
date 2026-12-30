package com.tomato.clock.domain.lecture

import java.io.File
import java.util.Base64

/**
 * 0.4.66：讲题断点落盘。进程被杀 / 页面被系统回收后，重新进入讲题页可从磁盘恢复检查点——
 * 已完成的读题 / 规范题 / 检索 / 分镜不再重新调用模型（不重复计费）；整课已生成完则直接恢复到授课页。
 * 只保留最近一次讲题的断点（单文件），点「重新出题」时清空。
 * 所有读写都应调用方自行切到 IO 线程；模型对象均为不可变 data class，内存快照安全共享。
 */
class LectureCheckpointStore(private val dir: File) {

    data class Saved(
        val checkpoint: LectureCheckpoint,
        val originalText: String,
        val subjectHint: String,
        val imageBase64Jpeg: String?
    )

    private val file: File get() = File(dir, FILE_NAME)
    private val imageFile: File get() = File(dir, IMAGE_FILE_NAME)
    /** 0.4.66：meta 边车——检查点 JSON 不含的展示信息（题面原文 / 学科提示），Base64 逐行存储避免换行歧义 */
    private val metaFile: File get() = File(dir, META_FILE_NAME)

    /** 保存当前断点（覆盖旧断点；空检查点直接清空）。返回是否落盘成功。 */
    fun save(checkpoint: LectureCheckpoint, originalText: String, subjectHint: String, imageBase64Jpeg: String?): Boolean {
        val json = checkpoint.toJson()
        if (json == null) {
            clear()
            return true
        }
        return runCatching {
            dir.mkdirs()
            file.writeText(json)
            val enc = Base64.getEncoder()
            metaFile.writeText(
                listOf(originalText, subjectHint).joinToString("\n") { enc.encodeToString(it.toByteArray(Charsets.UTF_8)) }
            )
            val image = imageBase64Jpeg?.takeIf { it.isNotBlank() }
            if (image != null) {
                runCatching { imageFile.writeBytes(Base64.getDecoder().decode(image)) }
            } else {
                imageFile.delete()
            }
            true
        }.getOrDefault(false)
    }

    /** 读取断点；无断点 / 损坏返回 null。图片单独存文件，读回为 base64。 */
    fun load(): Saved? {
        val cp = LectureCheckpoint()
        val json = runCatching { file.readText() }.getOrNull() ?: return null
        if (!cp.restoreFrom(json)) {
            runCatching { file.delete() }
            return null
        }
        val image = runCatching {
            if (imageFile.exists()) Base64.getEncoder().encodeToString(imageFile.readBytes()) else null
        }.getOrNull()
        // 0.4.66：优先 meta 里的题面原文/学科提示；meta 缺失时回退检查点内的题面
        val meta = runCatching {
            metaFile.readLines().map { line ->
                String(Base64.getDecoder().decode(line), Charsets.UTF_8)
            }
        }.getOrNull()
        val text = meta?.getOrNull(0)?.takeIf { it.isNotBlank() }
            ?: cp.raw.ifBlank { cp.lesson?.originalText.orEmpty() }
        val subject = meta?.getOrNull(1).orEmpty()
        return Saved(cp, text, subject, image)
    }

    /** 清空断点（「重新出题」/ 讲题正常结束后调用）。 */
    fun clear() {
        runCatching { file.delete() }
        runCatching { imageFile.delete() }
        runCatching { metaFile.delete() }
    }

    private companion object {
        const val FILE_NAME = "lecture_checkpoint.json"
        const val IMAGE_FILE_NAME = "lecture_checkpoint_image.jpg"
        const val META_FILE_NAME = "lecture_checkpoint_meta.txt"
    }
}
