package com.tomato.clock.data.backup

import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 0.4.23 加密备份：对导出的备份 ZIP 做口令加密（PBKDF2-HMAC-SHA256 + AES-256-GCM）。
 *
 * 文件头格式：MAGIC(6B) + SALT(16B) + IV(12B) + 密文（末尾含 16B GCM tag）。
 * 口令只存在于内存中，不写入磁盘、不进入备份包；忘记口令无法恢复。
 */
object BackupCipher {
    private val MAGIC = byteArrayOf('X'.code.toByte(), 'K'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte(), '1'.code.toByte(), 0)
    private const val ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val BUFFER_SIZE = 64 * 1024

    fun isEncrypted(file: File): Boolean = runCatching {
        file.inputStream().use { ins ->
            val head = ByteArray(MAGIC.size)
            ins.read(head) == MAGIC.size && head.contentEquals(MAGIC)
        }
    }.getOrDefault(false)

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }

    fun encryptFile(plainFile: File, targetFile: File, password: String) {
        require(password.isNotEmpty()) { "加密口令不能为空" }
        val rnd = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(rnd::nextBytes)
        val iv = ByteArray(IV_BYTES).also(rnd::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(TAG_BITS, iv))
        }
        targetFile.outputStream().buffered().use { out ->
            out.write(MAGIC)
            out.write(salt)
            out.write(iv)
            plainFile.inputStream().buffered().use { ins ->
                val buf = ByteArray(BUFFER_SIZE)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    val chunk = cipher.update(buf, 0, n) ?: continue
                    if (chunk.isNotEmpty()) out.write(chunk)
                }
                val tail = cipher.doFinal()
                if (tail.isNotEmpty()) out.write(tail)
            }
        }
    }

    /** 口令错误会抛 AEADBadTagException（或其包装异常），调用方负责清理半成品目标文件。 */
    fun decryptFile(sourceFile: File, targetFile: File, password: String) {
        require(password.isNotEmpty()) { "解密口令不能为空" }
        sourceFile.inputStream().buffered().use { ins ->
            val head = ByteArray(MAGIC.size)
            require(ins.read(head) == MAGIC.size && head.contentEquals(MAGIC)) { "不是加密备份文件" }
            val salt = ByteArray(SALT_BYTES)
            require(ins.read(salt) == SALT_BYTES) { "备份文件损坏" }
            val iv = ByteArray(IV_BYTES)
            require(ins.read(iv) == IV_BYTES) { "备份文件损坏" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(TAG_BITS, iv))
            }
            targetFile.outputStream().buffered().use { out ->
                val buf = ByteArray(BUFFER_SIZE)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    val chunk = cipher.update(buf, 0, n) ?: continue
                    if (chunk.isNotEmpty()) out.write(chunk)
                }
                // GCM 完整性校验在 doFinal 完成；口令错误或密文被篡改都会在这里抛异常
                val tail = cipher.doFinal()
                if (tail.isNotEmpty()) out.write(tail)
            }
        }
    }
}
