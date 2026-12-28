package com.tomato.clock.domain.lecture

import kotlin.math.abs
import kotlin.math.floor

/** 函数题的数据卡片：所有量都由「当前参数」实时算出，参数一变卡片就变 */
data class GraphFacts(
    val quadratic: Boolean = false,
    val openingUp: Boolean = true,
    val vertexX: Double = 0.0,
    val vertexY: Double = 0.0,
    val delta: Double = 0.0,
    val rootCount: Int = 0,
    val yIntercept: Double = 0.0
) {
    val axisText: String get() = "x = " + fmtNumber(vertexX)
    val vertexText: String get() = "(" + fmtNumber(vertexX) + ", " + fmtNumber(vertexY) + ")"
    val deltaText: String get() = fmtNumber(delta)
    val rootText: String
        get() = when {
            !quadratic -> "—"
            rootCount == 2 -> "2 个交点"
            rootCount == 1 -> "1 个交点（相切）"
            else -> "无交点"
        }
    val openingText: String get() = if (openingUp) "开口向上" else "开口向下"
}

/** 数值分析：从表达式采样反推二次项系数，从而给出顶点/对称轴/判别式（不依赖用户写的形式） */
object GraphFactsAnalyzer {

    private fun eval(expression: String, x: Double): Double? = MathExpression.evaluate(expression, x)

    fun analyze(expression: String, params: Map<String, Double> = emptyMap()): GraphFacts? {
        val expr = MathExpression.substitute(expression, params)
        val f0 = eval(expr, 0.0) ?: return null
        val f1 = eval(expr, 1.0) ?: return null
        val fMinus1 = eval(expr, -1.0) ?: return null
        val f2 = eval(expr, 2.0) ?: return null
        val a = (f1 - 2 * f0 + fMinus1) / 2.0
        val b = (f1 - fMinus1) / 2.0
        val c = f0
        if (abs(a) < 1e-9) return null
        // 用 x=2 验证确实是二次（三次项会让这个等式不成立）
        val expected2 = a * 4 + b * 2 + c
        if (abs(expected2 - f2) > 1e-6 * (1 + abs(f2))) return null
        val vertexX = -b / (2 * a)
        val vertexY = eval(expr, vertexX) ?: (c - b * b / (4 * a))
        val delta = b * b - 4 * a * c
        val rootCount = when {
            delta > 1e-9 -> 2
            delta > -1e-9 -> 1
            else -> 0
        }
        return GraphFacts(
            quadratic = true,
            openingUp = a > 0,
            vertexX = vertexX,
            vertexY = vertexY,
            delta = delta,
            rootCount = rootCount,
            yIntercept = c
        )
    }

    /** 把 xMin..xMax 之间采样到的 y 范围夹紧，避免 1/x 之类把纵轴拉爆 */
    fun yRange(expression: String, xMin: Double, xMax: Double, samples: Int = 64): Pair<Double, Double>? {
        var lo = Double.MAX_VALUE
        var hi = -Double.MAX_VALUE
        for (i in 0..samples) {
            val x = xMin + (xMax - xMin) * i / samples
            val y = eval(expression, x) ?: continue
            if (!y.isFinite()) continue
            lo = minOf(lo, y)
            hi = maxOf(hi, y)
        }
        if (lo > hi) return null
        return lo to hi
    }
}

internal fun fmtNumber(v: Double): String {
    if (!v.isFinite()) return "—"
    val scaled = Math.round(v * 100.0) / 100.0
    return if (scaled == floor(scaled) && abs(scaled) < 1e15) scaled.toLong().toString() else scaled.toString()
}
