package com.tomato.clock.domain.lecture

import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.56：半截 JSON 流式预览解析。 */
class LectureStreamPreviewTest {

    @Test
    fun normalizePreviewShowsPartialProblemAndSkeleton() {
        // 模拟流式输出到一半：字符串未闭合、approaches 只写出一个对象的一部分
        val partial = """{"title":"二次函数最值","normalizedText":"已知函数 f(x)=x^2-4x+3，x∈[0,3]，求最大值与最小"""
        val p = LectureStreamPreview.parse(LectureStage.NORMALIZE, partial)
        assertTrue(p.title.contains("二次函数最值"))
        assertTrue(p.body.contains("f(x)=x^2-4x+3"))
        assertTrue(p.body.contains("x∈[0,3]"))

        val withSkeleton = partial + """","approaches":[{"name":"配方法","idea":"配方后看对称轴与区间位置","keySteps":["配方","判断对称轴","比较端点"]},{"name":"导数"""
        val p2 = LectureStreamPreview.parse(LectureStage.NORMALIZE, withSkeleton)
        assertTrue(p2.lines.any { it.contains("配方法") })
        assertTrue(p2.lines.any { it.contains("配方后看对称轴") })
        assertTrue(p2.lines.any { it.contains("判断对称轴") })
        // 半截的第二个思路不应导致崩溃
        assertTrue(p2.lines.size <= 8)
    }

    @Test
    fun preparePreviewShowsOutlineAndCurrentStepNarration() {
        val partial = """{"title":"二次函数最值","outline":[{"title":"读题"},{"title":"配方法"},{"title":"看区间"}],"steps":[{"title":"读题","narration":"先看题目要求的是最大值和最小值"},{"title":"配方法","narration":"把二次函数配方成顶点式"""
        val p = LectureStreamPreview.parse(LectureStage.PREPARE, partial)
        assertTrue(p.lines.any { it.contains("1. 读题") })
        assertTrue(p.lines.any { it.contains("2. 配方法") })
        assertTrue(p.lines.any { it.contains("3. 看区间") })
        assertTrue(p.title.contains("2 步草稿"))
        assertTrue(p.body.contains("把二次函数配方成顶点式"))
    }

    @Test
    fun previewHandlesPlainTextAndEmptySafety() {
        assertTrue(LectureStreamPreview.parse(LectureStage.PREPARE, "").body.isEmpty())
        val plain = LectureStreamPreview.parse(LectureStage.NORMALIZE, "正在思考题目条件")
        assertTrue(plain.title.isNotBlank())
        val prep = LectureStreamPreview.parse(LectureStage.PREPARE, "没有按 JSON 输出的普通文本")
        assertTrue(prep.body.contains("普通文本"))
    }
}
