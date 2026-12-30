package com.tomato.clock.domain.lecture

/**
 * 0.4.56：SSE 流式输出期间的「边生成边渲染」预览解析。
 *
 * 模型还在吐 token 时 JSON 往往不完整、字符串甚至没闭合，这里用容错扫描器尽量从半截 JSON 里
 * 提前抠出已经生成的字段（规范题题干、解法骨架、大纲标题、已写出的步骤标题/旁白），
 * 让运行页实时显示 AI 正在写什么；最终结果仍以 SSE 流结束后的完整解析 + schema 校验为准。
 */
internal data class StreamPreview(
    val title: String = "",
    val body: String = "",
    val lines: List<String> = emptyList()
)

internal object LectureStreamPreview {

    fun parse(stage: LectureStage, raw: String): StreamPreview {
        val src = raw.trim()
        if (src.isEmpty()) return StreamPreview()
        return when (stage) {
            LectureStage.NORMALIZE -> normalizePreview(src)
            LectureStage.PREPARE -> preparePreview(src)
            else -> StreamPreview(
                title = "正在生成",
                body = src.takeLast(280),
                lines = emptyList()
            )
        }
    }

    private fun normalizePreview(src: String): StreamPreview {
        val title = stringField(src, "title").trim()
        val normalized = stringField(src, "normalizedText").trim()
        val approachSlice = arraySlice(src, "approaches")
        val lines = ArrayList<String>()
        if (approachSlice != null) {
            for (o in objectSlices(approachSlice)) {
                val name = stringField(o, "name").trim()
                val idea = stringField(o, "idea").trim()
                val steps = stringArrayField(o, "keySteps")
                if (name.isNotBlank() || idea.isNotBlank()) {
                    val head = buildString {
                        append(name.ifBlank { "解法思路" })
                        if (idea.isNotBlank()) append("：").append(idea.take(42))
                    }
                    lines += head
                    steps.take(3).forEach { s ->
                        if (s.isNotBlank()) lines += "· ${s.take(46)}"
                    }
                }
            }
        }
        val knowledge = stringArrayField(src, "knowledgePoints")
        if (lines.size < 4 && knowledge.isNotEmpty()) {
            lines += "考点：" + knowledge.take(4).joinToString(" / ") { it.take(12) }
        }
        val skeletonCount = lines.size
        val headline = when {
            title.isNotBlank() -> "正在规范题目：$title"
            normalized.isNotBlank() -> "正在写出规范题与解题骨架"
            else -> "正在识别题目与解题骨架"
        }
        val body = buildString {
            if (normalized.isNotBlank()) append(normalized.take(320))
            val answer = stringField(src, "answer").trim()
            if (answer.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append("答案：").append(answer.take(80))
            }
            if (isNotEmpty() && skeletonCount > 0) append("\n")
            if (skeletonCount > 0) append("已整理 $skeletonCount 条骨架要点")
        }
        return StreamPreview(title = headline, body = body, lines = lines.take(8))
    }

    private fun preparePreview(src: String): StreamPreview {
        val title = stringField(src, "title").trim()
        val outlineTitles = arraySlice(src, "outline")
            ?.let { extractAllStringFields(it, "title") }
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val stepsSlice = arraySlice(src, "steps")
        val stepObjs = stepsSlice?.let { objectSlices(it) }.orEmpty()
        val stepTitles = stepObjs.map { stringField(it, "title").trim() }
        val lines = (if (outlineTitles.isNotEmpty()) outlineTitles else stepTitles)
            .take(8)
            .mapIndexed { i, t -> "${i + 1}. ${t.ifBlank { "…" }}" }
        // 当前正在写的那一步的旁白（可能只写了一半）实时显示
        val currentNarration = stepObjs.lastOrNull()?.let { stringField(it, "narration").trim() }.orEmpty()
        val lastTitle = stepTitles.lastOrNull().orEmpty()
        val body = buildString {
            if (stepsSlice != null && stepObjs.isNotEmpty()) {
                append("已写出 ${stepObjs.size} 步草稿")
                if (lastTitle.isNotBlank()) append(" · 当前第 ${stepObjs.size} 步「$lastTitle」")
                if (currentNarration.isNotBlank()) {
                    append("\n")
                    append(currentNarration.takeLast(280))
                }
            } else if (outlineTitles.isNotEmpty()) {
                // 0.4.59：现在大纲单独先出，大纲流式阶段只展示课程骨架
                append("课程骨架已出 ${outlineTitles.size} 步，接着写第 1 步分镜…\n")
                append(outlineTitles.joinToString(" → "))
            } else if (src.isNotBlank() && !src.startsWith("{")) {
                append(src.takeLast(280))
            }
        }
        val headline = when {
            stepsSlice != null && stepObjs.isNotEmpty() ->
                "正在写分镜：已有 ${stepObjs.size} 步草稿" + if (title.isNotBlank()) " · $title" else ""
            outlineTitles.isNotEmpty() -> "正在列整课大纲：已出 ${outlineTitles.size} 步"
            title.isNotBlank() -> "正在备课：$title"
            else -> "正在生成整课大纲"
        }
        return StreamPreview(title = headline, body = body, lines = lines)
    }

    // ---------------- 半截 JSON 容错扫描 ----------------

    private fun findKey(src: String, key: String, start: Int = 0): Int {
        val needle = "\"$key\""
        var idx = src.indexOf(needle, start)
        while (idx >= 0) {
            var j = idx + needle.length
            while (j < src.length && src[j].isWhitespace()) j++
            if (j >= src.length || src[j] == ':') return idx
            idx = src.indexOf(needle, idx + needle.length)
        }
        return -1
    }

    /** 读取某个字段的字符串值（允许字符串未闭合/转义未完成，用于流式预览）。 */
    private fun stringField(src: String, key: String): String {
        val keyPos = findKey(src, key)
        if (keyPos < 0) return ""
        val colon = src.indexOf(':', keyPos + key.length + 2)
        if (colon < 0) return ""
        var i = colon + 1
        while (i < src.length && src[i].isWhitespace()) i++
        if (i >= src.length || src[i] != '"') return ""
        return readJsonString(src, i + 1)
    }

    private fun readJsonString(src: String, from: Int): String {
        val sb = StringBuilder()
        var i = from
        while (i < src.length) {
            val c = src[i]
            if (c == '"') break
            if (c == '\\' && i + 1 < src.length) {
                val n = src[i + 1]
                when (n) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'r' -> sb.append('\r')
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'u' -> {
                        if (i + 5 < src.length) {
                            val hex = src.substring(i + 2, i + 6)
                            val code = hex.toIntOrNull(16)
                            if (code != null) sb.append(code.toChar())
                            i += 6
                        } else {
                            break
                        }
                        continue
                    }
                    else -> sb.append(n)
                }
                i += 2
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /** 取某个数组字段的括号内文本；未闭合时返回到当前已生成末尾。 */
    private fun arraySlice(src: String, key: String): String? {
        val keyPos = findKey(src, key)
        if (keyPos < 0) return null
        val colon = src.indexOf(':', keyPos + key.length + 2)
        if (colon < 0) return null
        var i = colon + 1
        while (i < src.length && src[i].isWhitespace()) i++
        if (i >= src.length || src[i] != '[') return null
        val start = i + 1
        var depth = 1
        var inStr = false
        var esc = false
        i++
        while (i < src.length) {
            val c = src[i]
            if (inStr) {
                when {
                    esc -> esc = false
                    c == '\\' -> esc = true
                    c == '"' -> inStr = false
                }
            } else {
                when (c) {
                    '"' -> inStr = true
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) return src.substring(start, i)
                    }
                }
            }
            i++
        }
        return src.substring(start)
    }

    /** 从数组文本中抠出顶层对象切片（允许最后一个对象未闭合）。 */
    private fun objectSlices(arrayBody: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        val len = arrayBody.length
        while (i < len) {
            while (i < len && arrayBody[i] != '{') i++
            if (i >= len) break
            val start = i
            var depth = 0
            var inStr = false
            var esc = false
            var closed = false
            while (i < len) {
                val c = arrayBody[i]
                if (inStr) {
                    when {
                        esc -> esc = false
                        c == '\\' -> esc = true
                        c == '"' -> inStr = false
                    }
                } else {
                    when (c) {
                        '"' -> inStr = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                out += arrayBody.substring(start, i + 1)
                                i++
                                closed = true
                                break
                            }
                        }
                    }
                }
                i++
            }
            if (!closed) {
                out += arrayBody.substring(start)
                break
            }
        }
        return out
    }

    private fun extractAllStringFields(src: String, key: String): List<String> {
        val out = ArrayList<String>()
        var from = 0
        while (true) {
            val pos = findKey(src, key, from)
            if (pos < 0) break
            val colon = src.indexOf(':', pos + key.length + 2)
            if (colon < 0) break
            var i = colon + 1
            while (i < src.length && src[i].isWhitespace()) i++
            if (i < src.length && src[i] == '"') {
                out += readJsonString(src, i + 1)
            }
            from = colon + 1
        }
        return out
    }

    private fun stringArrayField(src: String, key: String): List<String> {
        val slice = arraySlice(src, key) ?: return emptyList()
        val out = ArrayList<String>()
        var i = 0
        while (i < slice.length) {
            while (i < slice.length && slice[i] != '"') i++
            if (i >= slice.length) break
            out += readJsonString(slice, i + 1)
            // 跳过这个字符串（含转义）到闭合引号之后
            i++
            var esc = false
            while (i < slice.length) {
                val c = slice[i]
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == '"') {
                    i++
                    break
                }
                i++
            }
        }
        return out
    }
}
