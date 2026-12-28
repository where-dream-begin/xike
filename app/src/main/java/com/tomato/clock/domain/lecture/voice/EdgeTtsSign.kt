package com.tomato.clock.domain.lecture.voice

import java.security.MessageDigest
import java.util.Locale

/**
 * 微软 Edge 朗读接口的免 Key 鉴权参数。
 *
 * Sec-MS-GEC（v2）的格式是 `<16 位 CS64 十六进制>-<64 位摘要十六进制>`，
 * 由「当前时间（Windows file time，取整到 5 分钟）+ 固定 client token」经
 * CS64 + SHA-256 变体算出，格式不对网关直接 403。
 *
 * 算法逐行移植自 Python 库 edge-tts 7.3.1 的 `edge_tts/drm.py`
 * （generate_sec_ms_gec_v2 / _token_hash / _cs64_digest / _sha256_digest）。
 * 与时间强相关，所以做成纯函数便于单测（给定秒数 → 固定令牌）。
 */
object EdgeTtsSign {

    const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"

    /** 必须与 User-Agent 里的 Edge 主版本一致，否则网关直接 403（注意是 v2 前缀） */
    const val GEC_VERSION = "2-143.0.3650.75"
    const val CHROMIUM_MAJOR = "143"

    /** 免 Key 通道要求的会话 Cookie：muid=<32 位大写十六进制> */
    fun muid(): String = sha256Hex(java.util.UUID.randomUUID().toString()).substring(0, 32).uppercase(Locale.US)

    private const val WIN_EPOCH = 11_644_473_600.0

    /** drm.py 里的 S_TO_NS / 100 == 1e7，即 100ns 为单位 */
    private const val TICKS_PER_SECOND = 10_000_000.0

    fun gec(epochSeconds: Double): String {
        var ticks = epochSeconds + WIN_EPOCH
        ticks -= ticks % 300.0
        ticks *= TICKS_PER_SECOND
        // Python 的 f"{ticks:.0f}" 是四舍六入五取偶，用 rint 对齐后再格式化
        val seed = (String.format(Locale.US, "%.0f", Math.rint(ticks)) + TRUSTED_CLIENT_TOKEN)
            .toByteArray(Charsets.US_ASCII)
        val digest = sha256Digest(seed)
        val cs64 = cs64Digest(seed, digest)
        return leHex32(cs64[0]) + leHex32(cs64[1]) + "-" + hexUpper(digest)
    }

    // ------------------------------------------------------------------
    // 常量表：与 drm.py 完全一致，不要精简或改数值
    // ------------------------------------------------------------------

    /** Python 的 32 位无符号掩码；Kotlin 侧统一用 Long 承载并以它截断 */
    private const val U32 = 0xFFFFFFFFL

    private val SHA256_INITIAL = longArrayOf(
        0x6A09E667L, 0xBB67AE85L, 0x3C6EF372L, 0xA54FF53AL,
        0x510E527FL, 0x9B05688CL, 0x1F83D9ABL, 0x5BE0CD19L,
    )

    private val SHA256_STATE = longArrayOf(
        0xFD9FBEA2L, 0x91243CE7L, 0xBE499094L, 0xCD2E1E0AL,
        0x6C006F49L, 0x04BD35ABL, 0xFEB0A7E4L, 0x03EFFBD2L,
    )

    private val SHA256_SCHEDULE = longArrayOf(
        0xEB24BF9EL, 0x1558691FL, 0xA0C09EE2L, 0x0CFA32BAL,
        0xA622EE8CL, 0xD1DD9491L, 0xC0DD25A0L, 0xF9E70AB6L,
        0xF0C31573L, 0x7058CE4EL, 0x7188E606L, 0x00E5AB33L,
        0xD258B060L, 0x72766564L,
    )

    private val SHA256_ROUND_CONSTANTS = longArrayOf(
        0x428A2F98L, 0x71374491L, 0xB5C0FBCFL, 0xE9B5DBA5L,
        0x3956C25BL, 0x59F111F1L, 0x923F82A4L, 0xAB1C5ED5L,
        0xD807AA98L, 0x12835B01L, 0x243185BEL, 0x550C7DC3L,
        0x72BE5D74L, 0x80DEB1FEL, 0x9BDC06A7L, 0xC19BF174L,
        0xE49B69C1L, 0xEFBE4786L, 0x0FC19DC6L, 0x240CA1CCL,
        0x2DE92C6FL, 0x4A7484AAL, 0x5CB0A9DCL, 0x76F988DAL,
        0x983E5152L, 0xA831C66DL, 0xB00327C8L, 0xBF597FC7L,
        0xC6E00BF3L, 0xD5A79147L, 0x06CA6351L, 0x14292967L,
        0x27B70A85L, 0x2E1B2138L, 0x4D2C6DFCL, 0x53380D13L,
        0x650A7354L, 0x766A0ABBL, 0x81C2C92EL, 0x92722C85L,
        0xA2BFE8A1L, 0xA81A664BL, 0xC24B8B70L, 0xC76C51A3L,
        0xD192E819L, 0xD6990624L, 0xF40E3585L, 0x106AA070L,
        0x19A4C116L, 0x1E376C08L, 0x2748774CL, 0x34B0BCB5L,
        0x391C0CB3L, 0x4ED8AA4AL, 0x5B9CCA4FL, 0x682E6FF3L,
        0x748F82EEL, 0x78A5636FL, 0x84C87814L, 0x8CC70208L,
        0x90BEFFFAL, 0xA4506CEBL, 0xBEF9A3F7L, 0xC67178F2L,
    )

    private const val SHA256_ADJUSTMENT = 0xC9DC06A7L

    private val SHA256_BLOCK_CONSTANTS = LongArray(64) { index ->
        if (index == 14) SHA256_ADJUSTMENT else SHA256_ROUND_CONSTANTS[index]
    }

    private const val SHA256_SIGMA0_ADJUSTMENT = 0x059C0B80L
    private const val SHA256_SIGMA1_ADJUSTMENT = 0x000B92C0L

    private val CS64_COEFFICIENTS = arrayOf(
        longArrayOf(0xE82E91B1L, 0xB32700D0L),
        longArrayOf(0x44DE24C6L, 0x88DFF51DL),
        longArrayOf(0x3BEB65BCL, 0x29514038L),
        longArrayOf(0xC89C5933L, 0xB328CBDFL),
        longArrayOf(0x8D1EC211L, 0xD405B4D5L),
        longArrayOf(0x314EF5D5L, 0x26E55F3CL),
        longArrayOf(0xE92491B1L, 0x607801C6L),
        longArrayOf(0xF0A5B9D5L, 0x82B2C1FBL),
        longArrayOf(0x06064CF3L, 0xFA51A3DAL),
        longArrayOf(0xDA79FA60L, 0x207CC464L),
        longArrayOf(0xBED20560L, 0x3C3C74F3L),
        longArrayOf(0x89F9C9F8L, 0xD2D14B61L),
        longArrayOf(0x35FA38C6L, 0xBB04A2C1L),
        longArrayOf(0xCB49E3C6L, 0xC5626167L),
    )

    private const val CS64_FACTOR = 0x82893933L
    private const val CS64_ADJUSTMENT0 = 0xF2F90B1AL
    private const val CS64_ADJUSTMENT1 = 0x0B1A0000L

    // ------------------------------------------------------------------
    // 32 位无符号语义工具（Python 侧全部是任意精度整数 + 末尾 & 0xFFFFFFFF）
    // ------------------------------------------------------------------

    /** 循环左移 16 位（32 位语义） */
    private fun rol16(value: Long): Long {
        val v = value and U32
        return ((v shl 16) or (v ushr 16)) and U32
    }

    /** 循环右移（32 位语义），等价于 Python 里 (x >> n) ^ (x << (32 - n)) 的组合 */
    private fun rotr(value: Long, n: Int): Long {
        val v = value and U32
        return ((v ushr n) or (v shl (32 - n))) and U32
    }

    /** data 按小端拆成 32 位字，零填充到 4 的整数倍，字数补齐为偶数 */
    private fun wordsLe4Even(data: ByteArray): LongArray {
        // Python: (-len(data)) % 4 结果非负
        val pad = Math.floorMod(-data.size, 4)
        val total = data.size + pad
        if (total == 0) return LongArray(0)
        val words = LongArray(total / 4)
        for (i in words.indices) {
            val base = i * 4
            words[i] = byteAt(data, base) or
                (byteAt(data, base + 1) shl 8) or
                (byteAt(data, base + 2) shl 16) or
                (byteAt(data, base + 3) shl 24)
        }
        // Python: if len(words) % 2: words.append(0)
        return if (words.size % 2 != 0) words.copyOf(words.size + 1) else words
    }

    private fun byteAt(data: ByteArray, index: Int): Long =
        if (index < data.size) data[index].toLong() and 0xFF else 0L

    // ------------------------------------------------------------------
    // SHA-256 变体（drm.py 的 _sha256_digest 一族）
    // ------------------------------------------------------------------

    /** drm.py 的 _sigma0：一次截断的组合旋转 */
    private fun sigma0(value: Long): Long =
        ((value ushr 7) xor (value shl 25) xor (value ushr 18) xor (value shl 14) xor (value ushr 3)) and U32

    /** drm.py 的 _sigma1：一次截断的组合旋转 */
    private fun sigma1(value: Long): Long =
        ((value ushr 17) xor (value shl 15) xor (value ushr 19) xor (value shl 13) xor (value ushr 10)) and U32

    /** drm.py 的 _expand_sha256_schedule */
    private fun expandSha256Schedule(words: MutableList<Long>, firstWord: Int = 16) {
        for (index in firstWord until 64) {
            val x = words[index - 2]
            val y = words[index - 15]
            val s1 = (x ushr 17) xor (x shl 15) xor (x ushr 19) xor (x shl 13) xor (x ushr 10)
            val s0 = (y ushr 7) xor (y shl 25) xor (y ushr 18) xor (y shl 14) xor (y ushr 3)
            words.add((s1 + words[index - 7] + s0 + words[index - 16]) and U32)
        }
    }

    /**
     * drm.py 的 _sha256_rounds：从 first_round 开始跑满 64 轮。
     * 原实现为避免每轮搬移 8 个寄存器，用乘 2^32+1 再右移的写法表达 ROTR，
     * 并把后 56 轮按角色轮换展开；两者与标准轮函数逐位等价，这里用等价的
     * 显式 rotr/Ch/Maj 写法，每一步仍按 Python 的位置做 32 位截断。
     */
    private fun sha256Rounds(state: LongArray, words: List<Long>, firstRound: Int = 0): LongArray {
        var a = state[0] and U32
        var b = state[1] and U32
        var c = state[2] and U32
        var d = state[3] and U32
        var e = state[4] and U32
        var f = state[5] and U32
        var g = state[6] and U32
        var h = state[7] and U32
        val constants = if (firstRound == 14) SHA256_BLOCK_CONSTANTS else SHA256_ROUND_CONSTANTS
        for (index in firstRound until 64) {
            val t1 = h +
                (rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)) +
                (g xor (e and (f xor g))) +
                constants[index] +
                words[index]
            val t2 = (rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)) + ((a and b) or (c and (a or b)))
            val newH = g
            val newG = f
            val newF = e
            val newE = (d + t1) and U32
            val newD = c
            val newC = b
            val newB = a
            val newA = (t1 + t2) and U32
            a = newA
            b = newB
            c = newC
            d = newD
            e = newE
            f = newF
            g = newG
            h = newH
        }
        return longArrayOf(a, b, c, d, e, f, g, h)
    }

    /** drm.py 的 _sha256_init：用预计算常量补齐前 14 轮 */
    private fun sha256Init(data: ByteArray): LongArray {
        val words = ArrayList<Long>(64)
        repeat(14) { words.add(0L) }
        words.add(beInt(data, 0, 3))
        words.add(beInt(data, 3, 7))
        for (index in 16 until 30) {
            var value = SHA256_SCHEDULE[index - 16]
            if (index - 2 >= 14) {
                value += if (index == 16) {
                    sigma1(words[index - 2]) xor SHA256_SIGMA1_ADJUSTMENT
                } else {
                    sigma1(words[index - 2])
                }
            }
            if (index - 7 >= 14) {
                value += words[index - 7]
            }
            if (index - 15 >= 14) {
                value += if (index == 29) {
                    sigma0(words[index - 15]) xor SHA256_SIGMA0_ADJUSTMENT
                } else {
                    sigma0(words[index - 15])
                }
            }
            words.add(value and U32)
        }
        words.add(
            (
                sigma1(words[28]) + words[23] + sigma0(words[15]) + words[14] +
                    SHA256_ADJUSTMENT - SHA256_ROUND_CONSTANTS[14]
                ) and U32
        )
        expandSha256Schedule(words, 31)
        val working = sha256Rounds(SHA256_STATE, words, 14)
        return LongArray(8) { index -> (SHA256_INITIAL[index] + working[index]) and U32 }
    }

    /** drm.py 的 _sha256_digest */
    private fun sha256Digest(data: ByteArray): ByteArray {
        require(data.size >= 7) { "Token salt must contain at least seven bytes" }
        val length = 57 + data.size
        val zeroPad = Math.floorMod(55 - length, 64)
        val head = data.size - 7
        val padded = ByteArray(head + 1 + zeroPad + 8)
        System.arraycopy(data, 7, padded, 0, head)
        padded[head] = 0x80.toByte()
        val bits = length * 8L
        for (i in 0 until 8) {
            padded[padded.size - 8 + i] = ((bits ushr (56 - 8 * i)) and 0xFF).toByte()
        }
        var state = sha256Init(data.copyOfRange(0, 7))
        var offset = 0
        while (offset < padded.size) {
            val words = ArrayList<Long>(64)
            for (i in 0 until 16) {
                val base = offset + i * 4
                words.add(
                    ((padded[base].toLong() and 0xFF) shl 24) or
                        ((padded[base + 1].toLong() and 0xFF) shl 16) or
                        ((padded[base + 2].toLong() and 0xFF) shl 8) or
                        (padded[base + 3].toLong() and 0xFF)
                )
            }
            expandSha256Schedule(words)
            val working = sha256Rounds(state, words)
            state = LongArray(8) { index -> (state[index] + working[index]) and U32 }
            offset += 64
        }
        return ByteArray(32) { index -> ((state[index / 4] ushr (24 - 8 * (index % 4))) and 0xFF).toByte() }
    }

    /**
     * drm.py 的 _cs64_digest：用摘要前 8 字节做密钥，对 (0x00 + data) 的小端字做两路混合。
     * 全程保持 32 位截断；Long 乘法溢出不会影响低 32 位，故与 Python 的 & 0xFFFFFFFF 一致。
     */
    private fun cs64Digest(data: ByteArray, digest: ByteArray): LongArray {
        val keyA = leWord(digest, 0) or 1L
        val keyB = leWord(digest, 4) or 1L
        val factors = longArrayOf((keyA * CS64_FACTOR) and U32, (keyB * CS64_FACTOR) and U32)
        val terms = ArrayList<Long>()
        val offsets = ArrayList<Long>()
        for (index in CS64_COEFFICIENTS.indices) {
            terms.add((CS64_COEFFICIENTS[index][0] * factors[index % 2]) and U32)
            offsets.add(CS64_COEFFICIENTS[index][1])
        }
        val salted = ByteArray(data.size + 1)
        System.arraycopy(data, 0, salted, 1, data.size)
        wordsLe4Even(salted).forEachIndexed { index, word ->
            var term = word * (if (index % 2 == 0) keyA else keyB)
            var offset = rol16(word) * (if (index % 2 == 0) 0xEF0569FBL else 0xC31713DBL)
            if (index == 0) {
                term += CS64_ADJUSTMENT0 * factors[0]
                offset += CS64_ADJUSTMENT1
            }
            terms.add(term and U32)
            offsets.add(offset and U32)
        }

        var swapAcc = 0L
        var swapLast = 0L
        var state = 0L
        var acc = 0L
        var index = 0
        while (index < terms.size) {
            val x = terms[index]
            val y = terms[index + 1]

            var t = rol16((offsets[index] + x) and U32)
            var q = (t * 0x76F50F34L) and U32
            swapAcc += (rol16(q) * 0xC3EFEA97L + q) and U32

            t = rol16((offsets[index + 1] + y) and U32)
            q = (t * 0x1881CE3CL) and U32
            swapLast = (rol16(q) * 0x35BD1EC9L + q) and U32

            swapAcc = (swapAcc + swapLast) and U32

            state = (state * keyA + x) and U32
            state = (rol16(state) * 0xCF98B111L) and U32
            state = (rol16(state) * 0x87085B9FL) and U32
            state = (rol16(state) * 0x12CEB96DL) and U32
            state = (rol16(state) * 0x257E1D83L) and U32
            acc += state

            t = (state * keyB + y) and U32
            t = (rol16(t) * 0xA27416F5L) and U32
            t = (rol16(t) * 0xD38396FFL) and U32
            state = (rol16((rol16(t) * 0x7C932B89L) and U32) * 0xBFA49F69L) and U32
            acc = (acc + state) and U32

            index += 2
        }
        return longArrayOf(swapLast xor state, swapAcc xor acc)
    }

    // ------------------------------------------------------------------
    // 字节序 / 十六进制工具
    // ------------------------------------------------------------------

    private fun beInt(data: ByteArray, from: Int, to: Int): Long {
        var value = 0L
        for (i in from until to) {
            value = (value shl 8) or (data[i].toLong() and 0xFF)
        }
        return value
    }

    private fun leWord(data: ByteArray, offset: Int): Long =
        (data[offset].toLong() and 0xFF) or
            ((data[offset + 1].toLong() and 0xFF) shl 8) or
            ((data[offset + 2].toLong() and 0xFF) shl 16) or
            ((data[offset + 3].toLong() and 0xFF) shl 24)

    /** 32 位字按小端字节序输出 8 位大写十六进制（对应 struct.pack("<I").hex()） */
    private fun leHex32(word: Long): String {
        val sb = StringBuilder(8)
        for (i in 0 until 4) {
            val v = ((word ushr (8 * i)) and 0xFF).toInt()
            sb.append(Character.forDigit(v shr 4, 16).uppercaseChar())
            sb.append(Character.forDigit(v and 0x0F, 16).uppercaseChar())
        }
        return sb.toString()
    }

    private fun hexUpper(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(Character.forDigit(v shr 4, 16).uppercaseChar())
            sb.append(Character.forDigit(v and 0x0F, 16).uppercaseChar())
        }
        return sb.toString()
    }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        digest.forEach { b ->
            val v = b.toInt() and 0xFF
            if (v < 0x10) sb.append('0')
            sb.append(Integer.toHexString(v))
        }
        return sb.toString()
    }
}
