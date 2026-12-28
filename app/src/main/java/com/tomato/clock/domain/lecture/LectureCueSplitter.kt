package com.tomato.clock.domain.lecture

/**
 * 分句器：把一段朗读稿切成「一句一动作」的 [LectureCue]。
 *
 * 为什么按句切：系统/云 TTS 的句末停顿是可预期的，一句一条语音就能让画布在句边界精确切换；
 * 字级回调（onRangeStart）在中文引擎里普遍不实现，靠它做同步不可靠。
 * 老教案（模型没给 cues）和示例课都走这里，保证换新协议前的课程也有句级同步。
 */
object LectureCueSplitter {

    /** 攒到这么多字才允许断开，避免「你看。」这种过短的镜头 */
    private const val MIN_CUE = 10
    /** 遇到逗号时，超过这个长度就断 */
    private const val SOFT_LIMIT = 18
    /** 一直没有标点时强制断开的位置 */
    private const val HARD_LIMIT = 30
    /** 结尾不足这么多字就并进上一条，避免最后蹦出「结论。」这种碎片镜头 */
    private const val TAIL_MIN = 6
    private const val MAX_CUES = 10

    private val hardEnd = charArrayOf('。', '！', '？', '；', '!', '?', ';')
    private val softEnd = charArrayOf('，', '、', '：', ',', ':')

    fun split(narration: String): List<LectureCue> {
        val text = narration.trim()
        if (text.isEmpty()) return emptyList()
        val fragments = ArrayList<String>()
        val buf = StringBuilder()
        for (ch in text) {
            buf.append(ch)
            when {
                ch in hardEnd -> { fragments += buf.toString(); buf.clear() }
                ch in softEnd && buf.length >= SOFT_LIMIT -> { fragments += buf.toString(); buf.clear() }
                buf.length >= HARD_LIMIT -> { fragments += buf.toString(); buf.clear() }
            }
        }
        if (buf.isNotBlank()) fragments += buf.toString()

        val out = ArrayList<String>()
        val acc = StringBuilder()
        for (piece in fragments) {
            val cur = piece.trim()
            if (cur.isEmpty()) continue
            acc.append(cur)
            if (acc.length >= MIN_CUE) {
                out += acc.toString()
                acc.clear()
            }
        }
        if (acc.isNotEmpty()) {
            when {
                out.isEmpty() -> out += acc.toString()
                acc.length < TAIL_MIN -> out[out.size - 1] = out.last() + acc
                else -> out += acc.toString()
            }
        }
        if (out.size > MAX_CUES) {
            val head = out.take(MAX_CUES - 1)
            return (head + out.drop(MAX_CUES - 1).joinToString("")).map { LectureCue(say = it) }
        }
        return out.map { LectureCue(say = it) }
    }
}
