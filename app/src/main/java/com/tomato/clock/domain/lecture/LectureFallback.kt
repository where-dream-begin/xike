package com.tomato.clock.domain.lecture

/**
 * 0.4.47：备课分镜 JSON 多次修复/重试仍失败时的降级路径——用规范化题目 + 解题骨架
 * 拼出一节「纯文本讲解」课（无动画分镜），保证讲题流程不会卡死在失败页。
 */
object LectureFallback {

    fun plainLesson(
        problem: LectureProblem,
        originalText: String,
        now: Long = System.currentTimeMillis()
    ): LectureLesson {
        val primary = problem.approaches.firstOrNull()
        val ideaSteps = primary?.keySteps.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        val steps = ArrayList<LectureStep>()

        val readText = problem.normalizedText.trim().ifBlank { originalText.trim() }
        if (readText.isNotEmpty()) {
            steps += LectureStep(
                title = "读题：看清条件",
                narration = "先看清题目：" + readText,
                board = readText,
                estimatedSeconds = (readText.length / 5).coerceIn(12, 60),
                keyPoint = "先看清已知与所求",
                visual = LectureVisual(type = "none")
            )
        }

        val methodTitle = primary?.name?.trim().orEmpty().ifBlank { problem.keyMethod.trim().ifBlank { "解题方法" } }
        val methodNarration = buildString {
            if (primary != null) {
                if (primary.idea.isNotBlank()) append(primary.idea.trim()).append("。")
                if (ideaSteps.isNotEmpty()) append("关键步骤是：").append(ideaSteps.joinToString("；")).append("。")
            } else if (problem.keyMethod.isNotBlank()) {
                append(problem.keyMethod.trim()).append("。")
            }
            if (primary?.caution?.isNotBlank() == true) append("特别注意，").append(primary.caution.trim()).append("。")
        }.trim()
        if (methodNarration.isNotEmpty()) {
            steps += LectureStep(
                title = "思路：$methodTitle",
                narration = methodNarration,
                board = buildString {
                    if (primary?.name?.isNotBlank() == true) append("**").append(primary.name.trim()).append("**\n")
                    if (primary?.idea?.isNotBlank() == true) append(primary.idea.trim()).append("\n")
                    ideaSteps.forEachIndexed { index, s -> append(index + 1).append(". ").append(s).append("\n") }
                    if (primary == null && problem.keyMethod.isNotBlank()) append(problem.keyMethod.trim())
                }.trim(),
                estimatedSeconds = 20,
                keyPoint = (primary?.idea?.trim().orEmpty().ifBlank { methodTitle }).take(24),
                visual = LectureVisual(type = "none")
            )
        }

        val conclusionNarration = buildString {
            if (problem.answer.isNotBlank()) append("所以答案是：").append(problem.answer.trim()).append("。")
            if (problem.keyMethod.isNotBlank()) append("可以记住这个方法：").append(problem.keyMethod.trim()).append("。")
            if (conclusionNarrationIsEmpty(problem)) append("按照上面的思路把每一步写完整，这道题就解决了。")
        }
        steps += LectureStep(
            title = "结论与易错点",
            narration = conclusionNarration,
            board = buildString {
                if (problem.answer.isNotBlank()) append("**答案**：").append(problem.answer.trim()).append("\n")
                if (problem.keyMethod.isNotBlank()) append("**方法**：").append(problem.keyMethod.trim())
                if (primary?.caution?.isNotBlank() == true) append("\n**易错点**：").append(primary.caution.trim())
            }.trim(),
            estimatedSeconds = 16,
            keyPoint = problem.answer.trim().take(24).ifBlank { "回到题目作答" },
            visual = LectureVisual(type = "none")
        )

        val outline = steps.map { LectureOutlineItem(it.title, it.estimatedSeconds) }
        return LectureLesson(
            title = problem.title.ifBlank { "纯文本讲解" },
            subject = problem.subject,
            originalText = originalText.trim().ifBlank { readText },
            problem = problem,
            outline = outline,
            steps = steps,
            retrievalNote = "AI 分镜生成暂不可用，已降级为纯文本讲解（无动画分镜）",
            createdAt = now,
            demo = false
        )
    }

    private fun conclusionNarrationIsEmpty(problem: LectureProblem): Boolean =
        problem.answer.isBlank() && problem.keyMethod.isBlank()
}
