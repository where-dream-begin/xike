package com.tomato.clock.domain.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.73：承诺句识别（说了要调用工具却没发 [TOOL] 时用来触发续写/兜底）。 */
class ToolPreambleDetectorTest {

    @Test
    fun detectsDocumentAndLecturePromises() {
        // 真机原句：这两句以前识别不到，回合直接空转结束
        assertTrue(ToolPreambleDetector.looksLike("我先读文档确认第10题原题。", ""))
        assertTrue(ToolPreambleDetector.looksLike("第10题是定积分求面积的题，我开讲题页。", ""))
        assertTrue(ToolPreambleDetector.looksLike("我打开讲题页，按步骤讲。", ""))
        assertTrue(ToolPreambleDetector.looksLike("我先查看一下待办清单。", ""))
        assertTrue(ToolPreambleDetector.looksLike("let me read the document first", ""))
    }

    @Test
    fun detectsPromiseFromReasoningOnly() {
        assertTrue(ToolPreambleDetector.looksLike("好的", "我需要先调用 teach_problem 打开讲题视图"))
    }

    @Test
    fun ignoresFinishedAnswers() {
        assertFalse(ToolPreambleDetector.looksLike("", ""))
        // 完整解答（长文本）不应被当成承诺
        val answer = buildString {
            repeat(12) { append("第${it}步：先算判别式，再看对称轴位置。") }
        }
        assertFalse(ToolPreambleDetector.looksLike(answer, ""))
        assertFalse(ToolPreambleDetector.looksLike("这道题选择 B，因为对称轴在区间内。", ""))
        // 明确拒绝调用工具时不再催
        assertFalse(ToolPreambleDetector.looksLike("好的", "无需调用工具，直接回答即可"))
    }
}
