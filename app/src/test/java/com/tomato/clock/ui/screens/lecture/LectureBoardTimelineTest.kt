package com.tomato.clock.ui.screens.lecture

import com.tomato.clock.ai.AiClient
import com.tomato.clock.domain.lecture.LectureCue
import com.tomato.clock.domain.lecture.LectureLesson
import com.tomato.clock.domain.lecture.LectureMark
import com.tomato.clock.domain.lecture.LecturePipeline
import com.tomato.clock.domain.lecture.LectureProblem
import com.tomato.clock.domain.lecture.LectureStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.4.69 讲题专项优化单测：
 * 1) 板书时间轴：短板书（cue.board）随行映射，长朗读稿只进字幕/文字稿；
 * 2) 备课 / 续写提示词的承接过渡约束与短板书说明；
 * 3) TTS 唯一引擎出声（QUEUE_FLUSH）相关常量断言由实现层保证，这里测提示词与时间轴纯函数。
 */
class LectureBoardTimelineTest {

    private fun problem() = LectureProblem(title = "解方程", normalizedText = "解方程 2x+3=9")

    private fun lesson(cuesOfStep: List<List<LectureCue>>): LectureLesson = LectureLesson(
        problem = problem(),
        createdAt = 1L,
        steps = cuesOfStep.mapIndexed { i, cues ->
            LectureStep(
                title = "第${i + 1}步",
                narration = cues.joinToString("") { it.say }.ifBlank { "默认旁白" },
                keyPoint = if (i == 0) "移项要变号" else "",
                cues = cues
            )
        }
    )

    // ------------------------------------------------------------------
    // 需求3：板书行 = 短板书（cue.board），say 不再上黑板
    // ------------------------------------------------------------------

    @Test
    fun boardLinesCarryShortBoardTextSeparateFromNarration() {
        val lesson = lesson(
            listOf(
                listOf(
                    LectureCue(say = "我们先移项，把常数挪到右边去，注意变号", board = "2x = 9 - 3"),
                    LectureCue(say = "于是方程变成二x等于六"),
                    LectureCue(say = "两边同时除以二就得到解", board = "x = 3")
                )
            )
        )
        val lines = buildBoardLines(lesson)
        assertEquals(3, lines.size)
        assertEquals("2x = 9 - 3", lines[0].board)
        assertEquals("", lines[1].board)
        assertEquals("x = 3", lines[2].board)
        // say 仍是朗读稿，与短板书含义对应但内容不同
        assertTrue(lines[0].text.contains("移项"))
        assertFalse(lines[0].text == lines[0].board)
        // marks 随行保留
        val withMarks = lesson(
            listOf(
                listOf(
                    LectureCue(
                        say = "圈出移项要变号这个易错点",
                        board = "移项变号",
                        marks = listOf(LectureMark(style = "circle", text = "移项", note = "易错"))
                    )
                )
            )
        )
        val marked = buildBoardLines(withMarks).single()
        assertEquals("移项变号", marked.board)
        assertEquals(1, marked.marks.size)
        assertEquals("易错", marked.marks.single().note)
    }

    @Test
    fun boardLinesFallbackWhenNoModelCues() {
        val lesson = LectureLesson(
            problem = problem(),
            createdAt = 2L,
            steps = listOf(LectureStep(title = "读题", narration = "第一句。第二句。"))
        )
        val lines = buildBoardLines(lesson)
        // 本地切句的 cue 没有 board，板书行留空（只上字幕与全屏文字稿）
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.all { it.board.isEmpty() })
    }

    // ------------------------------------------------------------------
    // 需求1：提示词的上下文承接约束
    // ------------------------------------------------------------------

    private class NoopAi : AiClient {
        override suspend fun isConfigured(): Boolean = true
        override suspend fun complete(request: com.tomato.clock.ai.ChatRequest): com.tomato.clock.ai.AiResult<com.tomato.clock.ai.ChatResponse> =
            error("本测试只读提示词，不应发起 AI 调用")

        override suspend fun completeJsonObject(request: com.tomato.clock.ai.ChatRequest): com.tomato.clock.ai.AiResult<kotlinx.serialization.json.JsonObject> =
            error("本测试只读提示词，不应发起 AI 调用")
    }

    private fun pipeline() = LecturePipeline(aiClient = NoopAi(), webSearchClient = null, ocrClient = null)

    @Test
    fun preparePromptRequiresStepTransitionsAndShortBoard() {
        val prompt = pipeline().preparePrompt(problem(), emptyList())
        assertTrue(prompt.contains("承接上一步的结论"))
        assertTrue(prompt.contains("过渡句"))
        // 短板书说明：board 与 say 一一对应、上黑板
        assertTrue(prompt.contains("短板书"))
        assertTrue(prompt.contains("一一对应"))
    }

    @Test
    fun continuationPromptAnchorsContinuationToLastStep() {
        val base = LessonFixture.lesson
        val prompt = pipeline().continuationPrompt(
            base.problem,
            base,
            conversationContext = "",
            batch = listOf("下一步标题")
        )
        assertTrue(prompt.contains("承接"))
        // 续写锚点：prompt 引用了最后一步的标题与序号
        assertTrue(prompt.contains(base.steps.last().title))
        assertTrue(prompt.contains("只续写第 " + (base.steps.size + 1)))
    }
}

/** 供测试复用的最小合法教案 */
private object LessonFixture {
    val lesson: LectureLesson by lazy {
        LectureLesson(
            problem = LectureProblem(title = "解方程", normalizedText = "解方程 2x+3=9"),
            createdAt = 9L,
            outline = listOf(
                com.tomato.clock.domain.lecture.LectureOutlineItem(title = "移项", seconds = 20),
                com.tomato.clock.domain.lecture.LectureOutlineItem(title = "求解", seconds = 20)
            ),
            steps = listOf(
                LectureStep(title = "移项", narration = "我们先移项得到二x等于六。", keyPoint = "移项要变号"),
                LectureStep(title = "求解", narration = "两边除以二得到x等于三。")
            )
        )
    }
}
