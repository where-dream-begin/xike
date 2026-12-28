package com.tomato.clock.data.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 0.4.23：加密备份格式的加解密往返、错误口令拒绝与明文识别。 */
class BackupCipherTest {

    @Test fun encryptDecryptRoundTripAndDetect() {
        val dir = Files.createTempDirectory("xike-cipher").toFile()
        try {
            val plain = File(dir, "backup.zip").apply { writeBytes("PK\u0003\u0004fake-zip-content-学习数据".toByteArray()) }
            val enc = File(dir, "backup.zip.enc")
            assertFalse(BackupCipher.isEncrypted(plain))
            BackupCipher.encryptFile(plain, enc, "xike-2026")
            assertTrue(BackupCipher.isEncrypted(enc))
            val out = File(dir, "backup.dec.zip")
            BackupCipher.decryptFile(enc, out, "xike-2026")
            assertArrayEquals(plain.readBytes(), out.readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun wrongPasswordFailsWithoutProducingValidPlaintext() {
        val dir = Files.createTempDirectory("xike-cipher-bad").toFile()
        try {
            val plain = File(dir, "backup.zip").apply { writeBytes(ByteArray(2048) { it.toByte() }) }
            val enc = File(dir, "backup.zip.enc")
            BackupCipher.encryptFile(plain, enc, "right-password")
            val out = File(dir, "out.zip")
            val failed = runCatching { BackupCipher.decryptFile(enc, out, "wrong-password") }.isFailure
            assertTrue("错误口令必须失败", failed)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun differentSaltAndIvProduceDifferentCiphertext() {
        val dir = Files.createTempDirectory("xike-cipher-rand").toFile()
        try {
            val plain = File(dir, "backup.zip").apply { writeBytes("same-content".toByteArray()) }
            val a = File(dir, "a.enc")
            val b = File(dir, "b.enc")
            BackupCipher.encryptFile(plain, a, "pw")
            BackupCipher.encryptFile(plain, b, "pw")
            assertFalse(a.readBytes().contentEquals(b.readBytes()))
        } finally {
            dir.deleteRecursively()
        }
    }
}
