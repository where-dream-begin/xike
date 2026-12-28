package com.tomato.clock.domain.lecture

import kotlin.math.abs
import kotlin.math.hypot

/**
 * 指令执行后的画布状态。[failed] 只用于排查（模型给了画不出来的指令），不会打断讲解。
 */
data class SceneState(
    val points: Map<String, ScenePoint> = emptyMap(),
    val lines: Map<String, SceneLine> = emptyMap(),
    val polygons: Map<String, ScenePolygon> = emptyMap(),
    val circles: Map<String, SceneCircle> = emptyMap(),
    val angles: Map<String, SceneAngle> = emptyMap(),
    val failed: List<String> = emptyList()
) {
    val isEmpty: Boolean
        get() = points.isEmpty() && lines.isEmpty() && polygons.isEmpty()

    fun point(id: String): ScenePoint? = points[id]

    /** 线方向：返回两个定义点，交点/平行/垂足都靠它算 */
    fun dirOf(lineId: String): Pair<ScenePoint, ScenePoint>? {
        val l = lines[lineId] ?: return null
        val a = points[l.from] ?: return null
        val b = points[l.to] ?: return null
        return a to b
    }
}

/**
 * 0.4.0 几何内核：模型只给「构造意图」（过 A 作 BC 的平行线、取 AB 中点、与 DE 交于 F），
 * 坐标由这里解算。这样模型不必算坐标，图形也不会因为坐标写错而崩。
 *
 * 纯函数、无 Android 依赖，可直接单测。
 */
object GeometryKernel {

    private const val EPS = 1e-9
    private const val MAX_POINTS = 400
    private const val MAX_LINES = 600

    /** 基础图 → 初始状态（非法引用直接丢弃） */
    fun base(scene: LectureScene): SceneState {
        var points = LinkedHashMap<String, ScenePoint>()
        scene.points.forEach { p -> if (p.id.isNotBlank()) points[p.id] = p }
        var lines = LinkedHashMap<String, SceneLine>()
        scene.lines.forEach { l ->
            if (l.id.isNotBlank() && l.from in points && l.to in points && l.from != l.to) {
                lines[l.id] = normalizeLine(l)
            }
        }
        var polygons = LinkedHashMap<String, ScenePolygon>()
        scene.polygons.forEach { poly ->
            val ids = poly.points.filter { it in points }
            if (poly.id.isNotBlank() && ids.size >= 3) polygons[poly.id] = poly.copy(points = ids)
        }
        var circles = LinkedHashMap<String, SceneCircle>()
        scene.circles.forEach { c -> if (c.id.isNotBlank() && c.center in points && c.radius > 0.0) circles[c.id] = c }
        return SceneState(points = points, lines = lines, polygons = polygons, circles = circles)
    }

    /** 依次执行指令；单条失败只记录，不影响后续 */
    fun applyAll(state: SceneState, ops: List<SceneOp>): SceneState {
        var s = state
        ops.forEach { s = apply(s, it) }
        return s
    }

    fun apply(state: SceneState, op: SceneOp): SceneState {
        if (op.op.isBlank()) return state
        val next = runCatching { applyOrNull(state, op) }.getOrNull()
        return next ?: state.copy(failed = (state.failed + describe(op)).takeLast(12))
    }

    /** 整节课重放：基础图 + 前面所有分句的指令，用于跳步/回看时精确还原画面 */
    fun replay(scene: LectureScene, ops: List<SceneOp>): SceneState = applyAll(base(scene), ops)

    private fun applyOrNull(s: SceneState, op: SceneOp): SceneState? {
        val id = op.id.trim().ifBlank { "auto_" + op.op + "_" + (s.points.size + s.lines.size) }
        val pair = pairOf(op)
        return when (op.op.trim().lowercase()) {
            "point" -> {
                if (!op.x.isFinite() || !op.y.isFinite()) return null
                addPoint(s, ScenePoint(id, op.x, op.y, op.z.takeIf { it.isFinite() } ?: 0.0, op.label.ifBlank { id }))
            }
            "segment", "line", "ray" -> addLine(s, SceneLine(id, op.from, op.to, kindOf(op.op), styleOf(op)))
            "polygon" -> {
                val ids = op.ids.ifEmpty { pair }.filter { it in s.points }
                if (ids.size < 3) return null
                s.copy(polygons = LinkedHashMap(s.polygons).also { it[id] = ScenePolygon(id, ids, styleOf(op).ifBlank { "fill" }) })
            }
            "circle" -> {
                val center = op.through.ifBlank { op.from }
                val cp = s.points[center] ?: return null
                val radius = when {
                    op.radius > 0.0 -> op.radius
                    else -> {
                        val on = s.points[pair.firstOrNull().orEmpty()] ?: return null
                        hypot(on.x - cp.x, on.y - cp.y)
                    }
                }
                if (radius <= 0.0) return null
                s.copy(circles = LinkedHashMap(s.circles).also { it[id] = SceneCircle(id, center, radius) })
            }
            "midpoint" -> {
                val a = s.points[pair.getOrNull(0).orEmpty()] ?: return null
                val b = s.points[pair.getOrNull(1).orEmpty()] ?: return null
                addPoint(s, ScenePoint(id, (a.x + b.x) / 2, (a.y + b.y) / 2, (a.z + b.z) / 2, op.label.ifBlank { id }))
            }
            "parallel", "perpendicular" -> {
                val through = s.points[op.through.ifBlank { op.from }] ?: return null
                val (a, b) = refPair(s, pair) ?: return null
                var dx = b.x - a.x
                var dy = b.y - a.y
                if (op.op.trim().lowercase() == "perpendicular") {
                    val t = dx
                    dx = -dy
                    dy = t
                }
                if (hypot(dx, dy) < EPS) return null
                val tipId = id + "_dir"
                val tip = ScenePoint(tipId, through.x + dx, through.y + dy, through.z, "", aux = true)
                val withTip = addPoint(s, tip) ?: return null
                addLine(withTip, SceneLine(id, through.id, tipId, "line", styleOf(op)))
            }
            "intersect" -> {
                val l1 = s.dirOf(op.line) ?: return null
                val l2 = refPair(s, pair) ?: s.dirOf(op.to) ?: return null
                val hit = intersect(l1.first, l1.second, l2.first, l2.second) ?: return null
                addPoint(s, ScenePoint(id, hit.first, hit.second, 0.0, op.label.ifBlank { id }))
            }
            "foot" -> {
                val p = s.points[op.from.ifBlank { op.through }] ?: return null
                val l = s.dirOf(op.line) ?: return null
                val foot = footOf(p, l.first, l.second) ?: return null
                addPoint(s, ScenePoint(id, foot.first, foot.second, 0.0, op.label.ifBlank { id }))
            }
            "extend" -> {
                // 延长一倍：F = Q + k(Q-P)，默认 k=1（「延长 DE 至 F 使 EF=DE」）
                val a = s.points[pair.getOrNull(0).orEmpty()] ?: return null
                val b = s.points[pair.getOrNull(1).orEmpty()] ?: return null
                val k = if (op.radius > 0.0) op.radius else 1.0
                addPoint(
                    s,
                    ScenePoint(id, b.x + (b.x - a.x) * k, b.y + (b.y - a.y) * k, b.z, op.label.ifBlank { id })
                )
            }
            "angle" -> {
                val v = op.vertex.ifBlank { op.through }
                if (v !in s.points || pair.size < 2) return null
                if (pair[0] !in s.points || pair[1] !in s.points) return null
                s.copy(angles = LinkedHashMap(s.angles).also {
                    it[id] = SceneAngle(id, v, pair[0], pair[1], op.label)
                })
            }
            "label" -> {
                val target = op.id.ifBlank { op.through }
                val p = s.points[target] ?: return null
                s.copy(points = LinkedHashMap(s.points).also { it[target] = p.copy(label = op.label) })
            }
            else -> null
        }
    }

    private fun addPoint(s: SceneState, p: ScenePoint): SceneState? {
        if (s.points.size >= MAX_POINTS) return null
        return s.copy(points = LinkedHashMap(s.points).also { it[p.id] = p })
    }

    private fun addLine(s: SceneState, l: SceneLine): SceneState? {
        if (s.lines.size >= MAX_LINES) return null
        if (l.from !in s.points || l.to !in s.points || l.from == l.to) return null
        return s.copy(lines = LinkedHashMap(s.lines).also { it[l.id] = normalizeLine(l) })
    }

    private fun normalizeLine(l: SceneLine): SceneLine {
        val kind = when (l.kind.lowercase()) {
            "line", "ray", "segment" -> l.kind.lowercase()
            else -> "segment"
        }
        val style = if (l.style.lowercase() == "dashed") "dashed" else "solid"
        return l.copy(kind = kind, style = style)
    }

    private fun kindOf(op: String): String = when (op.trim().lowercase()) {
        "line" -> "line"
        "ray" -> "ray"
        else -> "segment"
    }

    private fun styleOf(op: SceneOp): String =
        if (op.style.trim().lowercase() == "dashed") "dashed" else "solid"

    /** 两个参考点：优先 of，其次 from/to */
    private fun pairOf(op: SceneOp): List<String> {
        if (op.of.size >= 2) return op.of.take(2)
        val ft = listOf(op.from, op.to).filter { it.isNotBlank() }
        return if (ft.size >= 2) ft.take(2) else op.of
    }

    private fun refPair(s: SceneState, pair: List<String>): Pair<ScenePoint, ScenePoint>? {
        if (pair.size < 2) return null
        val a = s.points[pair[0]] ?: return null
        val b = s.points[pair[1]] ?: return null
        if (hypot(b.x - a.x, b.y - a.y) < EPS) return null
        return a to b
    }

    /** 两条直线（由两个点定义）求交；平行/重合返回 null */
    fun intersect(p1: ScenePoint, p2: ScenePoint, q1: ScenePoint, q2: ScenePoint): Pair<Double, Double>? {
        val d1x = p2.x - p1.x
        val d1y = p2.y - p1.y
        val d2x = q2.x - q1.x
        val d2y = q2.y - q1.y
        val cross = d1x * d2y - d1y * d2x
        if (abs(cross) < 1e-9) return null
        val t = ((q1.x - p1.x) * d2y - (q1.y - p1.y) * d2x) / cross
        val x = p1.x + d1x * t
        val y = p1.y + d1y * t
        if (!x.isFinite() || !y.isFinite()) return null
        return x to y
    }

    /** 点到直线（由两点定义）的垂足 */
    fun footOf(p: ScenePoint, a: ScenePoint, b: ScenePoint): Pair<Double, Double>? {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-12) return null
        val t = ((p.x - a.x) * dx + (p.y - a.y) * dy) / len2
        val x = a.x + dx * t
        val y = a.y + dy * t
        if (!x.isFinite() || !y.isFinite()) return null
        return x to y
    }

    private fun describe(op: SceneOp): String =
        "op=" + op.op + " id=" + op.id + " from=" + op.from + " to=" + op.to + " through=" + op.through +
            " line=" + op.line + " of=" + op.of.joinToString(",")
}
