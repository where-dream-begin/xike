package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 0.4.66：讲题断点序列化与落盘（进程被杀后恢复，已完成阶段不重跑）。 */
class LectureCheckpointStoreTest {

    private fun checkpointWithProgress(): LectureCheckpoint = LectureCheckpoint().apply {
        readDone = true
        raw = "已知 a_b + 1 = 2，求 a。"
        ocrText = "OCR 原文"
        readNote = "读题完成"
        normalizeDone = true
        normalizeNote = "规范化完成"
        verifyDone = true
        verifyStatus = LectureVerifyStatus.MATCH
        verifyNote = "复算一致"
        retrieveDone = true
        retrievalNote = "未配置联网检索，跳过"
        outlineDone = true
        outlineTitle = "一元一次方程"
    }

    @Test
    fun checkpointJsonRoundTrips() {
        val original = checkpointWithProgress()
        val json = original.toJson()
        assertNotNull(json)

        val restored = LectureCheckpoint()
        assertTrue(restored.restoreFrom(json!!))
        assertTrue(restored.readDone)
        assertEquals("已知 a_b + 1 = 2，求 a。", restored.raw)
        assertEquals("OCR 原文", restored.ocrText)
        assertTrue(restored.normalizeDone)
        assertEquals(LectureVerifyStatus.MATCH, restored.verifyStatus)
        assertEquals("复算一致", restored.verifyNote)
        assertTrue(restored.retrieveDone)
        assertTrue(restored.outlineDone)
        assertEquals("一元一次方程", restored.outlineTitle)
    }

    @Test
    fun emptyCheckpointToJsonIsNull() {
        assertNull(LectureCheckpoint().toJson())
    }

    @Test
    fun corruptJsonReturnsFalseAndKeepsCheckpointUnchanged() {
        val cp = LectureCheckpoint()
        assertFalse(cp.restoreFrom("not a json"))
        assertFalse(cp.readDone)
    }

    @Test
    fun storeSavesLoadsAndClears() {
        val dir = File(System.getProperty("java.io.tmpdir"), "xike_ckpt_test_${System.nanoTime()}")
        try {
            val store = LectureCheckpointStore(dir)
            assertNull(store.load())

            assertTrue(store.save(checkpointWithProgress(), "题干原文", "数学", null))
            val saved = store.load()
            assertNotNull(saved)
            // 0.4.66：meta 边车保存展示题面/学科；部分恢复时优先展示用户确认的题面
            assertEquals("题干原文", saved!!.originalText)
            assertEquals("数学", saved.subjectHint)
            assertNull(saved.imageBase64Jpeg)
            assertTrue(saved.checkpoint.normalizeDone)
            assertEquals("已知 a_b + 1 = 2，求 a。", saved.checkpoint.raw)

            // 图片随断点一起落盘并读回
            val imageBytes = byteArrayOf(1, 2, 3, 4)
            val imageBase64 = java.util.Base64.getEncoder().encodeToString(imageBytes)
            assertTrue(store.save(checkpointWithProgress(), "题干原文", "数学", imageBase64))
            assertEquals(
                imageBase64,
                store.load()!!.imageBase64Jpeg
            )

            store.clear()
            assertNull(store.load())
        } finally {
            dir.deleteRecursively()
        }
    }
}
