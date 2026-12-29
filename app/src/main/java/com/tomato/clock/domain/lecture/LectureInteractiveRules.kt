package com.tomato.clock.domain.lecture

import kotlinx.serialization.Serializable

/**
 * 0.4.38：互动讲题（欧拉式）模型与纯规则。
 * - [LectureWarmup]：正式授课前的「先想一想」启发式提问（可带选项/参考思路）
 * - [LectureTeachBack]：课后「换我来讲」角色互换脚手架（AI 给起点，学生补全关键步骤）
 * - [LectureSyncRules]：图形对象与公式文字的联动高亮规则
 */
@Serializable
data class LectureWarmup(
    val question: String = "",
    val options: List<String> = emptyList(),
    val answerIndex: Int = 0,
    val hint: String = "",
    val reference: String = ""
)

@Serializable
data class LectureTeachBack(
    val startLine: String = "",
    /** 学生需要自己补全的关键步骤（每题 3–5 步） */
    val steps: List<String> = emptyList(),
    val closing: String = ""
)

/** 「换我来讲」一步的判定结果：ok=通过并进入下一步；reply 给学生的即时反馈。 */
data class TeachBackVerdict(val ok: Boolean, val reply: String)

object LectureWarmupRules {
    /** 旧教案 / 离线示例课没有 warmups 时，本地兜底生成「先想一想」。 */
    fun fallback(lesson: LectureLesson): List<LectureWarmup> {
        val checks = lesson.quickChecks.filter { it.question.isNotBlank() && it.options.size >= 2 }
        if (checks.isNotEmpty()) {
            return checks.map {
                LectureWarmup(
                    question = it.question,
                    options = it.options,
                    answerIndex = it.answerIndex,
                    hint = it.explanation,
                    reference = it.explanation
                )
            }
        }
        val method = lesson.problem.keyMethod.ifBlank {
            lesson.problem.approaches.firstOrNull()?.idea.orEmpty()
        }.trim()
        val question = if (method.isNotBlank()) {
            "先想一想：看到这道题，你会先从哪里入手？（想一想再开始）"
        } else {
            "先想一想：看到这道题，你首先想到哪个知识点或方法？"
        }
        return listOf(LectureWarmup(question = question, hint = method))
    }

    fun resolve(lesson: LectureLesson): List<LectureWarmup> =
        lesson.warmups.filter { it.question.isNotBlank() }.ifEmpty { fallback(lesson) }

    /** 每道「先想一想」都作答（选选项或写下想法）后才允许开始正式推导。 */
    fun allDone(warmups: List<LectureWarmup>, answers: Map<Int, Int>, notes: Map<Int, String>): Boolean =
        warmups.isEmpty() || warmups.indices.all { it in answers || notes[it]?.isNotBlank() == true }

    /** 错项（选项文本，若无效返回空）。 */
    fun wrongOption(warmup: LectureWarmup, chosen: Int?): String? {
        if (chosen == null || chosen !in warmup.options.indices) return null
        return if (chosen != warmup.answerIndex) warmup.options[chosen] else null
    }

    fun correctOption(warmup: LectureWarmup): String =
        warmup.options.getOrNull(warmup.answerIndex).orEmpty()
}

object LectureTeachBackRules {
    /** 旧教案 / 示例课没有 teachBack 时，从步骤里推导一个可用的角色互换脚手架。 */
    fun resolve(lesson: LectureLesson): LectureTeachBack {
        val saved = lesson.teachBack
        if (saved != null && (saved.startLine.isNotBlank() || saved.steps.isNotEmpty())) return saved
        val steps = lesson.steps
        val start = steps.firstOrNull()?.formula?.takeIf { it.isNotBlank() }
            ?: steps.firstOrNull()?.board?.takeIf { it.isNotBlank() }?.replace(Regex("\\s+"), " ")?.take(60)
            ?: lesson.problem.normalizedText.replace(Regex("\\s+"), " ").take(60)
        val rest = steps.drop(1)
            .map { s -> s.keyPoint.ifBlank { s.title }.take(40) }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(lesson.problem.keyMethod.ifBlank { "完整推导并检验答案" }.take(40)) }
        return LectureTeachBack(
            startLine = start,
            steps = rest.take(6),
            closing = lesson.problem.answer.take(120)
        )
    }

    fun promptFor(stepIndex: Int, expected: List<String>): String {
        if (expected.isEmpty() || stepIndex >= expected.size) {
            return "你已经补全全部关键步骤，可以生成自己的讲解了。"
        }
        val hint = expected[stepIndex].trim()
        return when (stepIndex) {
            0 -> "第一步如何得到？试着把这一步写出来。"
            else -> "接下来呢？下一步怎么做？"
        } + if (hint.isNotBlank()) "（想一想：$hint）" else ""
    }

    private fun tokenize(text: String): Set<String> {
        val norm = text.lowercase()
            .replace(Regex("[\\s，。、；：,.!?！？（）()=+\\-*/^_$]"), "")
        val set = HashSet<String>()
        Regex("[a-z0-9]+").findAll(norm).forEach { set += it.value }
        Regex("[\\u4e00-\\u9fff]+").findAll(norm).forEach { m ->
            val s = m.value
            for (i in 0 until s.length - 1) set += s.substring(i, i + 2)
        }
        return set.filter { it.isNotBlank() }.toSet()
    }

    /** 本地兜底判定（AI 不可用 / 离线示例课）：输入足够具体且与期望步骤有词面重合即通过。 */
    fun judgeStep(expected: String, input: String): TeachBackVerdict {
        val ans = input.trim()
        if (ans.length < 2) return TeachBackVerdict(false, "再写具体一点：这一步要怎么得到？")
        val expTokens = tokenize(expected)
        val ansTokens = tokenize(ans)
        val overlap = expTokens.intersect(ansTokens).size
        val need = minOf(expTokens.size, 2)
        return if (ans.length >= 6 && (expTokens.isEmpty() || overlap >= need)) {
            TeachBackVerdict(true, "这一步说得对：$ans")
        } else {
            TeachBackVerdict(false, "思路还差一点：试着写出「怎么做 + 依据」，再对照原题想一想。")
        }
    }

    /** 本地生成个人讲解（AI 不可用时的兜底，以学生自己的话为主）。 */
    fun composeLocal(lesson: LectureLesson, accepted: List<String>, scaffold: LectureTeachBack): List<String> {
        val out = ArrayList<String>()
        out += "我用「换我来讲」把这道题重新讲了一遍。"
        val start = scaffold.startLine.ifBlank { lesson.problem.normalizedText.replace(Regex("\\s+"), " ").take(80) }
        if (start.isNotBlank()) out += "起点：$start"
        accepted.forEachIndexed { i, step -> out += "第 ${i + 1} 步：${step.trim()}" }
        if (scaffold.closing.isNotBlank()) out += "结论：${scaffold.closing}"
        return out
    }
}

object LectureSyncRules {
    /** 当前 cue 强调的对象 id 与显示标签（如 AC / l1 / A），用于公式与图形同帧联动高亮。 */
    fun focusKeywords(focus: List<String>, state: SceneState): List<String> {
        val out = LinkedHashSet<String>()
        for (id in focus) {
            if (id.isBlank()) continue
            out += id
            val point = state.points[id]
            if (point != null) {
                if (point.label.isNotBlank()) out += point.label
                continue
            }
            val line = state.lines[id]
            if (line != null) {
                val from = state.points[line.from]?.label?.ifBlank { line.from } ?: line.from
                val to = state.points[line.to]?.label?.ifBlank { line.to } ?: line.to
                val pair = from + to
                if (pair.isNotBlank()) out += pair
                val reversed = to + from
                if (reversed.isNotBlank()) out += reversed
                continue
            }
            val poly = state.polygons[id]
            if (poly != null) {
                val labels = poly.points.mapNotNull { state.points[it]?.label?.ifBlank { it } }
                if (labels.size >= 2) out += labels.joinToString("")
                if (labels.size >= 3) out += labels.take(3).joinToString("")
            }
        }
        return out.filter { it.isNotBlank() }.sortedByDescending { it.length }
    }

    /** 文本里命中关键词的下标区间（忽略大小写），用于 AnnotatedString 同帧高亮。 */
    fun highlightRanges(text: String, keywords: List<String>): List<IntRange> {
        if (text.isBlank() || keywords.isEmpty()) return emptyList()
        val ranges = ArrayList<IntRange>()
        for (kw in keywords) {
            if (kw.isBlank()) continue
            var from = 0
            val checkWordBoundary = kw.first().isAsciiAlnum() || kw.last().isAsciiAlnum()
            while (from < text.length) {
                val idx = text.indexOf(kw, from, ignoreCase = true)
                if (idx < 0) break
                val end = idx + kw.length
                val beforeOk = idx == 0 || !kw.first().isAsciiAlnum() || !text[idx - 1].isAsciiAlnum()
                val afterOk = end >= text.length || !kw.last().isAsciiAlnum() || !text[end].isAsciiAlnum()
                if (!checkWordBoundary || (beforeOk && afterOk)) {
                    ranges += idx until end
                }
                from = idx + kw.length
            }
        }
        if (ranges.isEmpty()) return emptyList()
        // 合并重叠区间，避免 AnnotatedString 叠加样式顺序意外
        val sorted = ranges.sortedBy { it.first }
        val merged = ArrayList<IntRange>()
        var cur = sorted.first()
        for (r in sorted.drop(1)) {
            if (r.first <= cur.last) {
                cur = cur.first..maxOf(cur.last, r.last)
            } else {
                merged += cur
                cur = r
            }
        }
        merged += cur
        return merged
    }

    private fun Char.isAsciiAlnum(): Boolean =
        this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
}
