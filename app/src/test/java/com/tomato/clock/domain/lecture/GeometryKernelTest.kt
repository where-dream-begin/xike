package com.tomato.clock.domain.lecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 0.4.0 几何内核：模型只给构造意图，坐标由本地解算 */
class GeometryKernelTest {

    private val triangle = LectureScene(
        points = listOf(
            ScenePoint("A", 0.0, 0.0, label = "A"),
            ScenePoint("B", 4.0, 0.0, label = "B"),
            ScenePoint("C", 4.0, 3.0, label = "C"),
            ScenePoint("D", 0.0, 3.0, label = "D"),
            ScenePoint("E", 6.0, 3.0, label = "E")
        ),
        lines = listOf(
            SceneLine("AB", "A", "B"),
            SceneLine("BC", "B", "C"),
            SceneLine("DE", "D", "E")
        )
    )

    @Test
    fun base_keepsValidObjectsAndDropsBrokenRefs() {
        val scene = triangle.copy(
            lines = triangle.lines + SceneLine("bad", "A", "Z") + SceneLine("self", "A", "A")
        )
        val s = GeometryKernel.base(scene)
        assertEquals(5, s.points.size)
        assertEquals(3, s.lines.size)
        assertNull(s.lines["bad"])
        assertNull(s.lines["self"])
    }

    @Test
    fun parallel_buildsInfiniteLineWithSameDirection() {
        val s = GeometryKernel.apply(
            GeometryKernel.base(triangle),
            SceneOp(op = "parallel", id = "l1", through = "A", of = listOf("B", "C"))
        )
        val line = s.lines["l1"]
        assertNotNull(line)
        assertEquals("line", line!!.kind)
        val tip = s.points["l1_dir"]!!
        assertTrue(tip.aux)
        // 参考方向 BC = (0,3)，方向点应在 A 正上方
        assertTrue(abs(tip.x - 0.0) < 1e-9)
        assertTrue(abs(tip.y - 3.0) < 1e-9)
    }

    @Test
    fun parallelThenIntersect_findsFootOnReferenceLine() {
        val s = GeometryKernel.applyAll(
            GeometryKernel.base(triangle),
            listOf(
                SceneOp(op = "parallel", id = "l1", through = "A", of = listOf("B", "C")),
                SceneOp(op = "intersect", id = "F", line = "l1", of = listOf("D", "E"))
            )
        )
        val f = s.points["F"]
        assertNotNull(f)
        // 过 A(0,0) 竖直向上，与 y=3 交于 (0,3)
        assertTrue(abs(f!!.x - 0.0) < 1e-6)
        assertTrue(abs(f.y - 3.0) < 1e-6)
    }

    @Test
    fun perpendicular_isRotatedNinetyDegrees() {
        val s = GeometryKernel.apply(
            GeometryKernel.base(triangle),
            SceneOp(op = "perpendicular", id = "h", through = "B", of = listOf("A", "B"))
        )
        val tip = s.points["h_dir"]!!
        // AB 水平，垂线应竖直
        assertTrue(abs(tip.x - 4.0) < 1e-9)
        assertTrue(abs(tip.y - 4.0) < 1e-9)
    }

    @Test
    fun midpoint_andFoot() {
        val s = GeometryKernel.applyAll(
            GeometryKernel.base(triangle),
            listOf(
                SceneOp(op = "midpoint", id = "M", of = listOf("A", "C")),
                SceneOp(op = "foot", id = "P", from = "C", line = "AB")
            )
        )
        assertEquals(2.0, s.points["M"]!!.x, 1e-9)
        assertEquals(1.5, s.points["M"]!!.y, 1e-9)
        assertEquals(4.0, s.points["P"]!!.x, 1e-9)
        assertEquals(0.0, s.points["P"]!!.y, 1e-9)
    }

    @Test
    fun circle_radiusFromThroughPoint() {
        val s = GeometryKernel.apply(
            GeometryKernel.base(triangle),
            SceneOp(op = "circle", id = "c1", through = "A", of = listOf("B"))
        )
        assertEquals(4.0, s.circles["c1"]!!.radius, 1e-9)
    }

    @Test
    fun badOp_neverBreaksState() {
        val start = GeometryKernel.base(triangle)
        val s = GeometryKernel.apply(start, SceneOp(op = "parallel", id = "x", through = "NOPE", of = listOf("B", "C")))
        assertEquals(5, s.points.size)
        assertEquals(1, s.failed.size)
        assertTrue(s.failed.first().contains("parallel"))
    }

    @Test
    fun unknownOp_isIgnored() {
        val start = GeometryKernel.base(triangle)
        val s = GeometryKernel.apply(start, SceneOp(op = "teleport", id = "q"))
        assertEquals(start.points.size, s.points.size)
        assertEquals(1, s.failed.size)
    }

    @Test
    fun angle_recordsThreeVertices() {
        val s = GeometryKernel.apply(
            GeometryKernel.base(triangle),
            SceneOp(op = "angle", id = "angB", vertex = "B", of = listOf("A", "C"), label = "90°")
        )
        val a = s.angles["angB"]!!
        assertEquals("B", a.vertex)
        assertEquals("90°", a.label)
    }

    @Test
    fun extend_doublesSegmentBeyondSecondPoint() {
        val s = GeometryKernel.apply(
            GeometryKernel.base(triangle),
            SceneOp(op = "extend", id = "F", of = listOf("A", "D"))
        )
        // A(0,0)、D(0,3) → F 应在 (0,6)
        assertEquals(0.0, s.points["F"]!!.x, 1e-9)
        assertEquals(6.0, s.points["F"]!!.y, 1e-9)
    }

    @Test
    fun replay_isDeterministic() {
        val ops = listOf(
            SceneOp(op = "parallel", id = "l1", through = "A", of = listOf("B", "C")),
            SceneOp(op = "intersect", id = "F", line = "l1", of = listOf("D", "E")),
            SceneOp(op = "segment", id = "AF", from = "A", to = "F", style = "dashed")
        )
        val once = GeometryKernel.replay(triangle, ops)
        val twice = GeometryKernel.replay(triangle, ops)
        assertEquals(once.points.keys, twice.points.keys)
        assertEquals("dashed", once.lines["AF"]!!.style)
    }
}
