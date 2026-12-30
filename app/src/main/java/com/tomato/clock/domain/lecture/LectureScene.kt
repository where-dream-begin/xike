package com.tomato.clock.domain.lecture

import kotlinx.serialization.Serializable

/**
 * 0.4.0 讲题画布：图形不再是每步一张快照，而是一组带 id 的几何对象（点/线/面/圆/角）。
 * 讲解过程中由「构造指令」逐步加到同一张图上，于是能讲到哪画到哪、后续步骤在原图上接着画。
 *
 * [ScenePoint] 同时承担平面点与立体顶点：z 非 0 或 [LectureScene.dim] == 3 时交给 3D 渲染。
 */
@Serializable
data class ScenePoint(
    val id: String,
    val x: Double = 0.0,
    val y: Double = 0.0,
    val z: Double = 0.0,
    val label: String = "",
    /** 内部辅助点（平行/垂直指令算出来的方向点）：只用来定方向，不画出来 */
    val aux: Boolean = false
)

/** kind：segment 线段 / line 直线（渲染时裁剪到视口）/ ray 射线；style：solid 实线 / dashed 虚线（立体图的被遮挡棱） */
@Serializable
data class SceneLine(
    val id: String,
    val from: String,
    val to: String,
    val kind: String = "segment",
    val style: String = "solid"
)

@Serializable
data class ScenePolygon(
    val id: String,
    val points: List<String> = emptyList(),
    val style: String = "fill"
)

@Serializable
data class SceneCircle(
    val id: String,
    val center: String,
    val radius: Double = 1.0
)

/** 角标记：顶点 + 两边上的点，用于「念到哪个角就高亮哪个角」 */
@Serializable
data class SceneAngle(
    val id: String,
    val vertex: String,
    val from: String,
    val to: String,
    val label: String = ""
)

/**
 * 一条构造指令。字段是扁平的（不搞多态序列化），因为大模型直接产出 JSON，
 * 扁平结构容错更好，也方便在提示词里给例子。
 *
 * 支持的 op：
 * point / segment / line / ray / polygon / circle /
 * midpoint / parallel / perpendicular / intersect / foot / angle / label
 */
@Serializable
data class SceneOp(
    val op: String = "",
    val id: String = "",
    val from: String = "",
    val to: String = "",
    val through: String = "",
    val line: String = "",
    /** 两个参考点：中点/平行/垂直/交点时作为参考线，也可作为 circle 的通过点 */
    val of: List<String> = emptyList(),
    /** 多点多边形顶点顺序 */
    val ids: List<String> = emptyList(),
    val vertex: String = "",
    val x: Double = 0.0,
    val y: Double = 0.0,
    val z: Double = 0.0,
    val radius: Double = 0.0,
    val label: String = "",
    val style: String = ""
)

/**
 * 一句话一动作：say 是要念的台词，ops 是这句话要加进画面的东西，
 * focus 是这句话要点亮/着重显示的对象 id（讲完自动降回普通样式）。
 */
/**
 * 0.4.53：老师随手划的重点（铅笔手写批注）。
 * style：wavy（波浪线）/ box（框出）/ circle（圈出）/ highlight（荧光笔）/ underline（下划线）/ double（双下划线）
 * target：problem（原题题干）/ line（当前这句文字稿）/ formula（本步核心公式）/ board（本步板书）
 * text 是目标文本里要标注的原文片段；note 是短旁批（如“关键条件”）。
 */
@Serializable
data class LectureMark(
    val style: String = "wavy",
    val text: String = "",
    val note: String = "",
    val target: String = "line",
    /** 0.4.70：连线/箭头（style=line/arrow）的终点原文片段；从 text 指向 to */
    val to: String = ""
)

@Serializable
data class LectureCue(
    val say: String = "",
    val ops: List<SceneOp> = emptyList(),
    val focus: List<String> = emptyList(),
    val board: String = "",
    /** 0.4.53：这句话朗读时同步画到黑板/题干上的手写批注 */
    val marks: List<LectureMark> = emptyList()
)

/** 整节课共用的基础图：dim=2 平面 / dim=3 立体 */
@Serializable
data class LectureScene(
    val dim: Int = 2,
    val points: List<ScenePoint> = emptyList(),
    val lines: List<SceneLine> = emptyList(),
    val polygons: List<ScenePolygon> = emptyList(),
    val circles: List<SceneCircle> = emptyList()
) {
    val isNotEmpty: Boolean
        get() = points.isNotEmpty() || lines.isNotEmpty() || polygons.isNotEmpty() || circles.isNotEmpty()

    val isSolid: Boolean
        get() = dim >= 3 || points.any { it.z != 0.0 }
}

/**
 * 0.4.70：板书版式拆分——公式框只放纯公式，非公式的解题过程文字在公式框外渲染。
 * 规则：
 *  - step.formula 直接进公式列表；
 *  - board 里的独立公式块（$$…$$ / 单行 $…$ / 纯 LaTeX 命令行）抽进公式列表；
 *  - 其余行（标题、列表、句子、表格等解题过程）按原文保留为正文，公式框外渲染。
 */
object LectureBoardLayout {
    private val PURE_DISPLAY = Regex("""^\$\$(.+)\$\$$""")
    private val PURE_INLINE = Regex("""^\$(?!\$)([^$\n]+)\$$""")
    private val PURE_LATEX = Regex("""^\\[A-Za-z].*$""")
    private val CJK = Regex("""[\u4e00-\u9fff]""")

    fun split(stepFormula: String, board: String): Pair<List<String>, String> {
        val formulas = ArrayList<String>()
        if (stepFormula.isNotBlank()) formulas += stepFormula.trim()
        val lines = board.replace("\r\n", "\n").split('\n')
        val prose = ArrayList<String>()
        var i = 0
        while (i < lines.size) {
            val t = lines[i].trim()
            if (t.isEmpty()) {
                prose += ""
                i++
                continue
            }
            // 多行 $$ … $$ 块
            if (t.startsWith("$$") && !(t.length > 2 && t.endsWith("$$"))) {
                val close = (i + 1 until lines.size).firstOrNull { lines[it].contains("$$") }
                if (close != null) {
                    val body = buildString {
                        append(t.removePrefix("$$"))
                        for (k in i + 1 until close) append('\n').append(lines[k])
                        append('\n').append(lines[close].substringBefore("$$"))
                    }.trim()
                    if (body.isNotEmpty()) formulas += body
                    i = close + 1
                    continue
                }
            }
            val inline = PURE_INLINE.matchEntire(t)
            val display = PURE_DISPLAY.matchEntire(t)
            when {
                display != null -> {
                    formulas += display.groupValues[1].trim()
                    i++
                }
                inline != null -> {
                    formulas += inline.groupValues[1].trim()
                    i++
                }
                PURE_LATEX.matches(t) && !CJK.containsMatchIn(t) && !t.contains("|") -> {
                    formulas += t
                    i++
                }
                else -> {
                    prose += lines[i]
                    i++
                }
            }
        }
        val unique = formulas.filter { it.isNotBlank() }.distinctBy { it.replace(Regex("\\s+"), "") }
        return unique to prose.joinToString("\n").trim()
    }

    /** 把多条纯公式拼成可直接交给 KaTeX 的块级公式 Markdown。 */
    fun formulasMarkdown(formulas: List<String>): String =
        formulas.joinToString("\n") { "$$" + it.trim().removeSurrounding("$$").trim() + "$$" }
}

/** 函数题的可调参数：前端生成滑块，拖动即重算图像与数据卡片 */
@Serializable
data class LectureParam(
    val name: String = "a",
    val value: Double = 1.0,
    val min: Double = -5.0,
    val max: Double = 5.0,
    val step: Double = 0.5
) {
    fun clamp(v: Double): Double {
        // 模型可能输出 min>max 的非法区间，直接 coerceIn 会抛 IllegalArgumentException 崩溃；这里容错交换
        val lo = kotlin.math.min(min, max)
        val hi = kotlin.math.max(min, max)
        return v.coerceIn(lo, hi)
    }

    /** 吸附到 step，避免拖动出现 2.5000001 这种尾巴 */
    fun snap(v: Double): Double {
        val s = if (step > 0.0) step else 0.0
        if (s <= 0.0) return clamp(v)
        val steps = ((v - min) / s).toInt()
        val snapped = min + steps * s
        return clamp(if (v - snapped > s / 2) snapped + s else snapped)
    }
}
