package com.tomato.clock.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * 0.4.47：AI JSON 输出「抽取 → 轻量修复 → 解析」防线（纯 Kotlin，无额外依赖）。
 *
 * 处理模型高频脏输出：Markdown 代码围栏、前后解释文字、尾逗号、单引号字符串、
 * 字符串内未转义换行、Python 风格 True/False/None、注释、截断未闭合的括号。
 * 注意：这里只保证「能解析成 JsonObject」，业务字段是否完整由调用方继续做 schema 校验。
 */
object JsonResilience {

    enum class ErrorKind(val label: String) {
        EMPTY("empty_content"),
        NOT_JSON("not_json"),
        TRAILING_COMMA("trailing_comma"),
        SINGLE_QUOTE("single_quote"),
        PYTHON_LITERAL("python_literal"),
        UNESCAPED_NEWLINE("unescaped_newline"),
        TRUNCATED("truncated")
    }

    data class Candidate(val text: String, val repairs: List<String>)

    sealed interface Result {
        data class Ok(
            val obj: JsonObject,
            val repaired: Boolean,
            val repairs: List<String>,
            val source: String
        ) : Result

        data class Failed(val kind: ErrorKind, val message: String) : Result
    }

    private val strictJson = Json { ignoreUnknownKeys = true }
    private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 抽取 → 修复 → 解析；全部失败时返回错误类型（供日志与反馈重试使用）。 */
    fun parseObject(raw: String): Result {
        val s = raw.trim().removePrefix("\uFEFF").trim()
        if (s.isEmpty()) return Result.Failed(ErrorKind.EMPTY, "AI 返回内容为空")
        for ((candidate, source) in candidates(s)) {
            parseElement(candidate, lenient = false)?.let {
                return Result.Ok(it, repaired = false, repairs = emptyList(), source = source)
            }
            val repaired = repair(candidate)
            if (repaired != null) {
                parseElement(repaired.text, lenient = false)?.let {
                    return Result.Ok(it, repaired = true, repairs = repaired.repairs, source = "repaired")
                }
                parseElement(repaired.text, lenient = true)?.let {
                    return Result.Ok(it, repaired = true, repairs = repaired.repairs, source = "lenient")
                }
            }
        }
        val kind = classify(s)
        return Result.Failed(kind, "AI 返回内容不是合法 JSON（${kind.label}）")
    }

    /** 按优先级生成候选文本：原文 → 代码围栏 → 首尾配对括号 → 数组。 */
    private fun candidates(raw: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        out += raw to "direct"
        if (raw.contains("```")) {
            var rest = raw
            var guard = 0
            while (guard++ < 6) {
                val after = rest.substringAfter("```", "")
                if (after.isEmpty()) break
                var fenced = after.substringBefore("```").trim()
                if (fenced.startsWith("json", ignoreCase = true)) fenced = fenced.substring(4).trimStart()
                if (fenced.isNotEmpty()) out += fenced to "fence"
                rest = after.substringAfter("```", "")
                if (rest.isEmpty()) break
            }
        }
        val firstBrace = raw.indexOf('{')
        if (firstBrace >= 0) {
            balancedSubstring(raw, firstBrace, '{', '}')?.let { out += it to "braces" }
            val lastBrace = raw.lastIndexOf('}')
            if (lastBrace > firstBrace) out += raw.substring(firstBrace, lastBrace + 1) to "braces_last"
        }
        val firstBracket = raw.indexOf('[')
        if (firstBracket >= 0) {
            balancedSubstring(raw, firstBracket, '[', ']')?.let { out += it to "array" }
        }
        return out.distinctBy { it.first }
    }

    /** 从 [start] 的开启符号开始找配对关闭符号（跳过字符串与转义）。 */
    private fun balancedSubstring(src: String, start: Int, open: Char, close: Char): String? {
        var depth = 0
        var inString = false
        var quote = '"'
        var escaped = false
        for (i in start until src.length) {
            val c = src[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == quote) {
                    inString = false
                }
                continue
            }
            when (c) {
                '"', '\'' -> { inString = true; quote = c }
                open -> depth++
                close -> {
                    depth--
                    if (depth == 0) return src.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun parseElement(text: String, lenient: Boolean): JsonObject? {
        val json = if (lenient) lenientJson else strictJson
        return try {
            when (val el = json.parseToJsonElement(text.trim())) {
                is JsonObject -> el
                is JsonArray -> JsonObject(mapOf("value" to el))
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 轻量修复：逐字符扫描，只改确定无害的高频问题；任何修复都会记录到 [Candidate.repairs]。
     */
    fun repair(input: String): Candidate? {
        val src = input.trim()
        if (src.isEmpty()) return null
        val repairs = LinkedHashSet<String>()
        val out = StringBuilder(src.length + 16)
        var i = 0
        var inString = false
        var quote = '"'
        var escaped = false
        val stack = ArrayDeque<Char>()

        fun trimDanglingTail() {
            while (true) {
                while (out.isNotEmpty() && out.last().isWhitespace()) out.deleteCharAt(out.lastIndex)
                if (out.isEmpty()) break
                val last = out.last()
                if (last == ',') {
                    out.deleteCharAt(out.lastIndex)
                    continue
                }
                if (last == ':') {
                    var j = out.lastIndex - 1
                    while (j >= 0 && out[j].isWhitespace()) j--
                    if (j >= 0 && out[j] == '"') {
                        j--
                        while (j >= 0) {
                            if (out[j] == '\\') { j -= 2; continue }
                            if (out[j] == '"') break
                            j--
                        }
                        out.setLength(j.coerceAtLeast(0))
                    } else {
                        out.setLength(out.lastIndex)
                    }
                    continue
                }
                if (last == '"') {
                    // 截断在「键名引号处」：{"a":1,"b"  → 去掉未完成的键
                    var j = out.lastIndex - 1
                    while (j >= 0) {
                        if (out[j] == '\\') { j -= 2; continue }
                        if (out[j] == '"') break
                        j--
                    }
                    if (j >= 0) {
                        var k = j - 1
                        while (k >= 0 && out[k].isWhitespace()) k--
                        if (k >= 0 && (out[k] == '{' || out[k] == ',')) {
                            out.setLength(j)
                            continue
                        }
                    }
                }
                break
            }
        }

        while (i < src.length) {
            val c = src[i]
            if (inString) {
                if (escaped) {
                    if (quote == '\'') {
                        when (c) {
                            '\'' -> { out.setLength(out.lastIndex); out.append('\'') }
                            '"' -> { out.setLength(out.lastIndex); out.append('\\').append('"') }
                            else -> out.append(c)
                        }
                    } else {
                        out.append(c)
                    }
                    escaped = false
                } else if (c == '\\') {
                    out.append(c)
                    escaped = true
                } else if (c == quote) {
                    out.append('"')
                    inString = false
                } else if (quote == '\'' && c == '"') {
                    out.append('\\').append('"')
                } else if (c == '\n') {
                    out.append("\\n")
                    repairs += ErrorKind.UNESCAPED_NEWLINE.label
                } else if (c == '\r') {
                    out.append("\\r")
                    repairs += ErrorKind.UNESCAPED_NEWLINE.label
                } else if (c == '\t') {
                    out.append("\\t")
                    repairs += ErrorKind.UNESCAPED_NEWLINE.label
                } else if (c.code < 0x20) {
                    out.append("\\u%04x".format(c.code))
                } else {
                    out.append(c)
                }
                i++
                continue
            }
            when {
                c == '"' -> {
                    out.append(c); inString = true; quote = '"'; escaped = false; i++
                }
                c == '\'' -> {
                    out.append('"'); inString = true; quote = '\''; escaped = false
                    repairs += ErrorKind.SINGLE_QUOTE.label; i++
                }
                c == '{' || c == '[' -> {
                    out.append(c); stack.addLast(c); i++
                }
                c == '}' || c == ']' -> {
                    val match = if (c == '}') '{' else '['
                    if (stack.isNotEmpty() && stack.last() == match) {
                        stack.removeLast(); out.append(c)
                    }
                    i++
                }
                c == ',' -> {
                    var j = i + 1
                    while (j < src.length && src[j].isWhitespace()) j++
                    if (j < src.length && (src[j] == '}' || src[j] == ']')) {
                        repairs += ErrorKind.TRAILING_COMMA.label
                    } else {
                        out.append(c)
                    }
                    i++
                }
                c == '/' && i + 1 < src.length && src[i + 1] == '/' -> {
                    i += 2
                    while (i < src.length && src[i] != '\n') i++
                }
                c == '/' && i + 1 < src.length && src[i + 1] == '*' -> {
                    i += 2
                    while (i + 1 < src.length && !(src[i] == '*' && src[i + 1] == '/')) i++
                    i = (i + 2).coerceAtMost(src.length)
                }
                c.isLetter() -> {
                    var j = i
                    while (j < src.length && (src[j].isLetterOrDigit() || src[j] == '_')) j++
                    when (val word = src.substring(i, j)) {
                        "True" -> { out.append("true"); repairs += ErrorKind.PYTHON_LITERAL.label }
                        "False" -> { out.append("false"); repairs += ErrorKind.PYTHON_LITERAL.label }
                        "None" -> { out.append("null"); repairs += ErrorKind.PYTHON_LITERAL.label }
                        else -> out.append(word)
                    }
                    i = j
                }
                else -> {
                    out.append(c); i++
                }
            }
        }
        if (inString) {
            if (escaped) out.setLength(out.lastIndex)
            out.append('"')
            repairs += ErrorKind.TRUNCATED.label
        }
        if (stack.isNotEmpty()) {
            trimDanglingTail()
            while (stack.isNotEmpty()) {
                val open = stack.removeLast()
                out.append(if (open == '{') '}' else ']')
            }
            repairs += ErrorKind.TRUNCATED.label
        }
        return Candidate(out.toString(), repairs.toList())
    }

    /** 判断原始输出最像哪类错误（用于日志、降级统计与用户提示）。 */
    fun classify(raw: String): ErrorKind {
        val s = raw.trim()
        if (s.isEmpty()) return ErrorKind.EMPTY
        if (Regex(",\\s*[}\\]]").containsMatchIn(s)) return ErrorKind.TRAILING_COMMA
        if (s.contains('\'') && Regex("['\"][A-Za-z_][A-Za-z0-9_]*['\"]\\s*:").containsMatchIn(s)) {
            return ErrorKind.SINGLE_QUOTE
        }
        if (Regex("\\b(True|False|None)\\b").containsMatchIn(s)) return ErrorKind.PYTHON_LITERAL
        var braceDepth = 0
        var inString = false
        var quote = '"'
        var escaped = false
        for (c in s) {
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == quote) inString = false
                continue
            }
            when (c) {
                '"', '\'' -> { inString = true; quote = c }
                '{', '[' -> braceDepth++
                '}', ']' -> braceDepth--
            }
        }
        if (inString || braceDepth > 0) return ErrorKind.TRUNCATED
        return ErrorKind.NOT_JSON
    }
}
