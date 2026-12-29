package com.tomato.clock.domain.lecture

/**
 * 0.4.39：讲题后的学习画像纯规则。
 * - [LectureErrorEntry]：从本次讲题的错答（先想一想 / 随堂小测 / 换我来讲 / 没听懂）生成错因记录
 * - [LectureAbilityCell]：按知识点/学科维度估算掌握度，供热力图展示
 */
enum class LectureErrorCause(val label: String) {
    CONCEPT("概念不清"),
    CALCULATION("计算失误"),
    REASONING("思路错误"),
    READING("审题不清")
}

data class LectureErrorEntry(
    val question: String,
    val summary: String,
    val cause: LectureErrorCause,
    val stepIndex: Int? = null
)

data class LectureAbilityCell(
    val dimension: String,
    val mastery: Int,
    val note: String
)

object LectureInsightRules {

    private fun String.containsAny(vararg keys: String): Boolean = keys.any { contains(it) }

    fun classify(question: String, explanation: String = "", wrongAnswer: String = ""): LectureErrorCause {
        val hay = (question + " " + explanation + " " + wrongAnswer).lowercase()
        return when {
            hay.containsAny("计算", "算错", "符号", "移项", "化简", "加减", "乘除", "代入", "数值", "运算") ->
                LectureErrorCause.CALCULATION
            hay.containsAny("审题", "看错", "漏看", "条件", "定义域", "范围", "题意", "取值范围") ->
                LectureErrorCause.READING
            hay.containsAny("概念", "定义", "公式", "性质", "意义", "为什么", "定理") ->
                LectureErrorCause.CONCEPT
            else -> LectureErrorCause.REASONING
        }
    }

    fun collectErrors(
        lesson: LectureLesson,
        warmups: List<LectureWarmup>,
        warmupAnswers: Map<Int, Int>,
        quizAnswers: Map<Int, Int>,
        teachBackRejected: String? = null,
        confusedSteps: Set<Int> = emptySet()
    ): List<LectureErrorEntry> {
        val out = ArrayList<LectureErrorEntry>()
        warmups.forEachIndexed { i, w ->
            val chosen = warmupAnswers[i] ?: return@forEachIndexed
            if (chosen != w.answerIndex && chosen in w.options.indices) {
                val wrong = w.options[chosen]
                val right = w.options.getOrNull(w.answerIndex).orEmpty()
                out += LectureErrorEntry(
                    question = w.question,
                    summary = "选了「$wrong」→ 正确：$right",
                    cause = classify(w.question, w.hint + w.reference, wrong)
                )
            }
        }
        lesson.quickChecks.forEachIndexed { i, q ->
            val chosen = quizAnswers[i] ?: return@forEachIndexed
            if (chosen != q.answerIndex && chosen in q.options.indices) {
                val wrong = q.options[chosen]
                val right = q.options.getOrNull(q.answerIndex).orEmpty()
                out += LectureErrorEntry(
                    question = q.question,
                    summary = "选了「$wrong」→ 正确：$right",
                    cause = classify(q.question, q.explanation, wrong)
                )
            }
        }
        if (!teachBackRejected.isNullOrBlank()) {
            out += LectureErrorEntry(
                question = "换我来讲 · 未通过的一步",
                summary = teachBackRejected.trim().take(120),
                cause = LectureErrorCause.REASONING
            )
        }
        confusedSteps.sorted().forEach { idx ->
            val step = lesson.steps.getOrNull(idx)
            out += LectureErrorEntry(
                question = "第 ${idx + 1} 步「${step?.title.orEmpty().ifBlank { "未命名步骤" }}」",
                summary = "这一步没听懂，已换一种讲法重讲",
                cause = LectureErrorCause.CONCEPT,
                stepIndex = idx
            )
        }
        return out
    }

    fun dimensions(lesson: LectureLesson): List<String> {
        val kps = lesson.problem.knowledgePoints.map { it.trim() }.filter { it.isNotEmpty() }
        val hay = lesson.problem.subject + " " + lesson.problem.title + " " + lesson.problem.normalizedText
        val fromText = listOf("代数", "几何", "函数", "方程", "统计", "概率").filter { hay.contains(it) }
        return (kps + fromText).distinct().take(8).ifEmpty {
            listOf(lesson.problem.subject.ifBlank { "综合" })
        }
    }

    fun abilityCells(lesson: LectureLesson, errors: List<LectureErrorEntry>): List<LectureAbilityCell> {
        val dims = dimensions(lesson)
        return dims.map { dim ->
            val related = errors.filter { e ->
                e.question.contains(dim) || e.summary.contains(dim)
            }.size
            // 基础 74，每处相关错因扣 12，钳制在 25..95，颜色深浅直观反映掌握度
            val mastery = (74 - related * 12).coerceIn(25, 95)
            val note = when {
                related == 0 -> "本次表现稳定，可做同类变式巩固"
                related == 1 -> "有 1 处待巩固，建议回看对应步骤"
                else -> "有 $related 处待巩固，建议重听并加入错题本"
            }
            LectureAbilityCell(dim, mastery, note)
        }
    }
}
