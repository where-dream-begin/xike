package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.0 分句：一句话一条语音，画布才能跟着句子切换 */
class LectureCueSplitterTest {

    @Test
    fun splitsAtSentenceEnd() {
        val cues = LectureCueSplitter.split("我们先把已知条件圈出来。然后再看要求的角。")
        assertEquals(2, cues.size)
        assertTrue(cues[0].say.endsWith("。"))
        assertTrue(cues[1].say.contains("要求的角"))
    }

    @Test
    fun longClauseIsSplitAtComma() {
        val long = "我们要过点A作一条与BC平行的直线，然后让它和DE相交得到一个新的点F，最后把这个点连起来"
        val cues = LectureCueSplitter.split(long)
        assertTrue(cues.size >= 2)
        assertTrue(cues.all { it.say.replace(Regex("\\s+"), "").length <= 30 })
    }

    @Test
    fun shortPiecesAreMerged() {
        val cues = LectureCueSplitter.split("你看。这个角。是直角。")
        assertEquals(1, cues.size)
    }

    @Test
    fun blankNarrationGivesNoCue() {
        assertTrue(LectureCueSplitter.split("   ").isEmpty())
    }

    @Test
    fun neverExplodesIntoTooManyCues() {
        val many = (1..40).joinToString("") { "第${it}步我们要仔细看清楚这个条件。" }
        assertTrue(LectureCueSplitter.split(many).size <= 10)
    }

    @Test
    fun stepWithoutCuesFallsBackToSplit() {
        val step = LectureStep(title = "t", narration = "先把已知条件圈出来，再观察要求的那个角。最后写下结论。")
        assertTrue(step.effectiveCues.size >= 2)
    }

    @Test
    fun explicitCuesWin() {
        val step = LectureStep(
            title = "t", narration = "先看条件。再看结论。",
            cues = listOf(LectureCue(say = "整段按模型给的讲", ops = listOf(SceneOp(op = "segment", id = "x", from = "A", to = "B"))))
        )
        assertEquals(1, step.effectiveCues.size)
        assertEquals(1, step.effectiveCues.first().ops.size)
    }
}
