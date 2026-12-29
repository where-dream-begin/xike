package com.tomato.clock.domain.lecture

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.0 场景协议：JSON 解析 + 两节示例课能完整重放 */
class LectureSceneFlowTest {

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun parseScene_keepsValidObjectsOnly() {
        val scene = LectureSceneJson.parseScene(
            obj(
                """{"dim":2,"points":[{"id":"A","x":0,"y":0},{"id":"B","x":4,"y":0}],
                   "lines":[{"id":"AB","from":"A","to":"B"},{"id":"bad","from":"A","to":"Z"}]}"""
            )
        )
        assertEquals(2, scene.points.size)
        assertEquals(1, scene.lines.size)
        assertEquals("A", scene.points.first().label)
        assertTrue(!scene.isSolid)
    }

    @Test
    fun parseScene_detectsSolidFromZ() {
        val scene = LectureSceneJson.parseScene(
            obj("""{"points":[{"id":"A","x":0,"y":0,"z":0},{"id":"A1","x":0,"y":0,"z":3}]}""")
        )
        assertTrue(scene.isSolid)
    }

    @Test
    fun parseCues_andParams() {
        val cues = LectureSceneJson.parseCues(
            listOf(
                obj(
                    """{"say":"过点 A 作 BC 的平行线","focus":["l1"],
                        "ops":[{"op":"parallel","id":"l1","through":"A","of":["B","C"]}]}"""
                )
            )
        )
        assertEquals(1, cues.size)
        assertEquals("l1", cues.first().ops.first().id)
        assertEquals(listOf("B", "C"), cues.first().ops.first().of)

        // 0.4.53：cue 手写批注解析（样式/目标容错、中文目标别名、空文本丢弃）
        val marked = LectureSceneJson.parseCues(
            listOf(
                obj(
                    """{"say":"圈出关键条件，x 趋于 0","ops":[],"focus":[],
                        "marks":[
                          {"style":"circle","text":"\"x→0\"","note":"关键条件","target":"题干"},
                          {"style":"unknown","text":"x 趋于 0","target":"line"},
                          {"style":"box","text":"","target":"formula"}
                        ]}"""
                )
            )
        )
        assertEquals(1, marked.size)
        val marks = marked.first().marks
        assertEquals(2, marks.size)
        assertEquals("circle", marks[0].style)
        assertEquals("x→0", marks[0].text)
        assertEquals("problem", marks[0].target)
        assertEquals("关键条件", marks[0].note)
        assertEquals("wavy", marks[1].style)
        assertEquals("line", marks[1].target)

        val params = LectureSceneJson.parseParams(
            listOf(obj("""{"name":"a","value":2,"min":-5,"max":5,"step":0.5}"""))
        )
        assertEquals(1, params.size)
        assertEquals(2.0, params.first().value, 1e-9)
    }

    @Test
    fun midlineDemo_replaysWithoutBrokenOps() {
        val lesson = LectureScenesDemo.midline(1L)
        val ops = lesson.steps.flatMap { it.effectiveCues }.flatMap { it.ops }
        val state = GeometryKernel.replay(lesson.scene, ops)
        assertTrue(state.failed.isEmpty())
        assertNotNull(state.points["D"])
        assertNotNull(state.points["E"])
        assertNotNull(state.points["F"])
        assertNotNull(state.lines["DE"])
        assertNotNull(state.polygons["pDBCF"])
        // F 应在 DE 的延长线上：D(-2,2)、E(2,2) → F(6,2)
        assertEquals(6.0, state.points["F"]!!.x, 1e-6)
        assertEquals(2.0, state.points["F"]!!.y, 1e-6)
    }

    @Test
    fun midlineDemo_everyCueHasSpeech() {
        val lesson = LectureScenesDemo.midline(1L)
        assertTrue(lesson.scene.isNotEmpty)
        lesson.steps.forEach { step ->
            assertTrue(step.narration.isNotBlank())
            assertTrue(step.effectiveCues.isNotEmpty())
            step.effectiveCues.forEach { assertTrue(it.say.isNotBlank()) }
            // 有 cues 的步骤，各句应拼回完整朗读稿
            val joined = step.effectiveCues.joinToString("") { it.say }
            assertEquals(step.narration.replace(Regex("\\s+"), ""), joined.replace(Regex("\\s+"), ""))
        }
    }

    @Test
    fun dihedralDemo_isSolidWithSectionFace() {
        val lesson = LectureScenesDemo.dihedral(1L)
        assertTrue(lesson.scene.isSolid)
        assertEquals(6, lesson.scene.points.size)
        val ops = lesson.steps.flatMap { it.effectiveCues }.flatMap { it.ops }
        val state = GeometryKernel.replay(lesson.scene, ops)
        assertTrue(state.failed.isEmpty())
        assertNotNull(state.polygons["faceA1BC"])
        assertEquals(3, state.polygons["faceA1BC"]!!.points.size)
        assertEquals(2.0, state.points["A1"]!!.z, 1e-9)
    }

    @Test
    fun demoLessonsHaveOutlineMatchingSteps() {
        listOf(LectureScenesDemo.midline(1L), LectureScenesDemo.dihedral(1L)).forEach { lesson ->
            assertEquals(lesson.steps.size, lesson.outline.size)
            lesson.outline.forEachIndexed { i, item ->
                assertEquals(lesson.steps[i].title, item.title)
            }
        }
    }
}
