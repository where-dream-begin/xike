package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.33：互动讲题对话状态规则。 */
class LectureInteractionRulesTest {

    @Test
    fun keepsOnlyLatestTurnsToBoundContext() {
        var turns: List<LectureTutorTurn> = emptyList()
        repeat(12) { i ->
            turns = LectureInteractionRules.appendTurn(
                turns,
                LectureTutorTurn(role = "user", text = "q$i", stepIndex = i % 3)
            )
        }
        assertEquals(LectureInteractionRules.MAX_TURNS, turns.size)
        assertEquals("q11", turns.last().text)
        assertEquals("q4", turns.first().text)
    }

    @Test
    fun collectsStuckStepsFromConfusedTurnsOnly() {
        val turns = listOf(
            LectureTutorTurn("user", "没听懂", 2, label = "没听懂"),
            LectureTutorTurn("ai", "换个说法", 2),
            LectureTutorTurn("user", "为什么？", 4, label = "追问"),
            LectureTutorTurn("user", "还是没懂", 2, label = "没听懂")
        )
        assertEquals(setOf(2), LectureInteractionRules.stuckStepIndices(turns))
    }

    @Test
    fun historyBlockSeparatesRolesAndIncludesBoard() {
        val block = LectureInteractionRules.historyBlock(
            listOf(
                LectureTutorTurn("user", "为什么要配方？", 0, label = "追问"),
                LectureTutorTurn("ai", "因为要看出顶点", 0, board = "x^2-4x+3=(x-2)^2-1")
            )
        )
        assertTrue(block.contains("学生：为什么要配方？"))
        assertTrue(block.contains("老师：因为要看出顶点"))
        assertTrue(block.contains("【板书：x^2-4x+3=(x-2)^2-1】"))
        assertEquals("（无）", LectureInteractionRules.historyBlock(emptyList()))
    }
}
