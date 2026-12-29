package com.tomato.clock.domain.lecture

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 0.4.0 场景/指令/参数的 JSON 解析。全程容错：坏掉的对象直接丢，不能让一课因为一个坐标崩掉。
 */
internal object LectureSceneJson {

    private const val MAX_POINTS = 60
    private const val MAX_LINES = 80
    private const val MAX_CUES = 12
    private const val MAX_OPS = 12

    fun parseScene(raw: JsonObject?): LectureScene {
        if (raw == null) return LectureScene()
        val points = raw.array("points").mapNotNull { p ->
            val x = p.num("x") ?: return@mapNotNull null
            val y = p.num("y") ?: return@mapNotNull null
            val id = p.text("id").take(12)
            if (id.isEmpty()) return@mapNotNull null
            ScenePoint(
                id = id, x = x.coerceIn(-1000.0, 1000.0), y = y.coerceIn(-1000.0, 1000.0),
                z = (p.num("z") ?: 0.0).coerceIn(-1000.0, 1000.0),
                label = p.text("label").take(24).ifBlank { id }
            )
        }.distinctBy { it.id }.take(MAX_POINTS)
        if (points.isEmpty()) return LectureScene()
        val ids = points.map { it.id }.toSet()
        val lines = raw.array("lines").mapNotNull { l ->
            val from = l.text("from")
            val to = l.text("to")
            if (from !in ids || to !in ids || from == to) return@mapNotNull null
            val kind = when (l.text("kind").lowercase()) {
                "line", "ray" -> l.text("kind").lowercase()
                else -> "segment"
            }
            SceneLine(
                id = l.text("id").ifBlank { "L_$from$to" }.take(16),
                from = from, to = to, kind = kind,
                style = if (l.text("style").lowercase() == "dashed") "dashed" else "solid"
            )
        }.distinctBy { it.id }.take(MAX_LINES)
        val polygons = raw.array("polygons").mapNotNull { poly ->
            val vs = poly.strList("points").ifEmpty { poly.strList("ids") }.filter { it in ids }
            if (vs.size < 3) return@mapNotNull null
            ScenePolygon(
                id = poly.text("id").ifBlank { "F_" + vs.joinToString("") }.take(16),
                points = vs
            )
        }.take(12)
        val circles = raw.array("circles").mapNotNull { c ->
            val center = c.text("center").ifBlank { c.text("through") }
            val radius = c.num("radius") ?: 0.0
            if (center !in ids || radius <= 0.0) return@mapNotNull null
            SceneCircle(id = c.text("id").ifBlank { "C_$center" }.take(16), center = center, radius = radius)
        }.take(8)
        val dim = raw.text("dim").toIntOrNull() ?: if (points.any { it.z != 0.0 }) 3 else 2
        return LectureScene(dim = dim, points = points, lines = lines, polygons = polygons, circles = circles)
    }

    fun parseCues(raw: List<JsonObject>): List<LectureCue> = raw.mapNotNull { item ->
        val say = item.text("say")
        val ops = item.array("ops").mapNotNull { parseOp(it) }.take(MAX_OPS)
        if (say.isEmpty() && ops.isEmpty()) return@mapNotNull null
        LectureCue(
            say = say.take(200),
            ops = ops,
            focus = item.strList("focus").take(12),
            board = item.text("board").take(400),
            marks = item.array("marks").mapNotNull { parseMark(it) }.take(3)
        )
    }.take(MAX_CUES)

    private val MARK_STYLES = setOf("wavy", "box", "circle", "highlight", "underline", "double")

    private fun parseMark(raw: JsonObject): LectureMark? {
        val text = raw.text("text").trim().trim('"', '“', '”', '「', '」').take(80)
        if (text.isEmpty()) return null
        val style = raw.text("style").lowercase().takeIf { it in MARK_STYLES } ?: "wavy"
        val target = when (raw.text("target").lowercase()) {
            "problem", "题干", "question" -> "problem"
            "formula", "公式" -> "formula"
            "board", "板书" -> "board"
            else -> "line"
        }
        return LectureMark(
            style = style,
            text = text,
            note = raw.text("note").trim().trim('"', '“', '”').take(10),
            target = target
        )
    }

    private fun parseOp(o: JsonObject): SceneOp? {
        val op = o.text("op").lowercase()
        if (op.isEmpty()) return null
        fun num(key: String) = o.num(key) ?: 0.0
        return SceneOp(
            op = op,
            id = o.text("id").take(16),
            from = o.text("from").take(16),
            to = o.text("to").take(16),
            through = o.text("through").take(16),
            line = o.text("line").take(16),
            of = o.strList("of").take(4),
            ids = o.strList("ids").take(8),
            vertex = o.text("vertex").take(16),
            x = num("x"),
            y = num("y"),
            z = num("z"),
            radius = if (num("radius") > 0) num("radius") else 0.0,
            label = o.text("label").take(24),
            style = o.text("style").take(8)
        )
    }

    fun parseParams(raw: List<JsonObject>): List<LectureParam> = raw.mapNotNull { item ->
        val name = item.text("name").take(3)
        if (name.isEmpty() || !name.first().isLetter()) return@mapNotNull null
        val value = item.num("value") ?: 1.0
        var min = (item.num("min") ?: -5.0).coerceIn(-100.0, 100.0)
        var max = (item.num("max") ?: 5.0).coerceIn(-100.0, 100.0)
        if (min >= max) { min = -5.0; max = 5.0 }
        val step = (item.num("step") ?: 0.5).let { if (it <= 0.0 || it > max - min) 0.5 else it }
        LectureParam(name = name, value = value.coerceIn(min, max), min = min, max = max, step = step)
    }.distinctBy { it.name }.take(4)

    // ---- 读取小工具（容错：字符串/数字混写都能吃） ----

    private fun JsonObject.text(key: String): String {
        val p = this[key] as? JsonPrimitive ?: return ""
        return p.contentOrNull?.trim().orEmpty()
    }

    private fun JsonObject.num(key: String): Double? {
        val p = this[key] as? JsonPrimitive ?: return null
        val v = p.contentOrNull?.trim()?.toDoubleOrNull() ?: return null
        return if (v.isFinite()) v else null
    }

    private fun JsonObject.array(key: String): List<JsonObject> =
        (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

    private fun JsonObject.strList(key: String): List<String> {
        val arr = this[key] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el -> (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } }
    }
}
