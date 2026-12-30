package com.tomato.clock.domain.lecture

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 安全的数学表达式求值器（AI 讲题函数图像 / 数轴可视化用）。
 *
 * 绝不使用 eval / 脚本引擎：先把表达式切成 token，再用递归下降解析并直接求值。
 * 支持：
 *  - 四则运算 + - * /、乘方 ^（右结合）、一元正负号与括号；
 *  - 隐式乘法：2x、2(x+1)、(x+1)(x-1)、x(x+1)、2sqrt(x)、sin(x)2 等；
 *  - 变量 x、常数 pi / e；
 *  - 函数 sqrt / abs / sin / cos / tan / log / ln / exp（log 默认以 10 为底，也支持 log(x, base)）；
 *  - Unicode：× ÷ − π 与上标 ² ³（以及 x⁻¹ 等）。
 *
 * 解析失败、未知符号、除零、定义域错误、NaN / Infinity 一律返回 null，不抛异常。
 */
object MathExpression {
    private const val MAX_EXPRESSION_LENGTH = 2048
    private const val MAX_DEPTH = 64

    /**
     * 0.4.0：把参数名替换成数值字面量（如 a→(1.5)），供函数题滑块实时重画。
     * 只替换「独立的」标识符，不会把 abs 里的 a 换掉。
     */
    fun substitute(expression: String, vars: Map<String, Double>): String {
        if (vars.isEmpty()) return expression
        var out = expression
        vars.forEach { (name, value) ->
            if (name.isBlank() || !value.isFinite()) return@forEach
            val pattern = Regex("(?<![A-Za-z0-9_])" + Regex.escape(name) + "(?![A-Za-z0-9_])")
            val literal = if (value < 0.0) "(" + trimNumber(value) + ")" else trimNumber(value)
            out = pattern.replace(out, literal)
        }
        return out
    }

    private fun trimNumber(v: Double): String {
        val scaled = Math.round(v * 1_000_000.0) / 1_000_000.0
        return if (scaled == Math.floor(scaled) && kotlin.math.abs(scaled) < 1e15) {
            scaled.toLong().toString()
        } else {
            scaled.toString()
        }
    }

    /** 求 [expression] 在变量 x = [x] 处的值；非法表达式或非有限结果返回 null。 */
    fun evaluate(expression: String, x: Double): Double? {
        if (expression.isBlank() || expression.length > MAX_EXPRESSION_LENGTH) return null
        if (!x.isFinite()) return null
        return try {
            val value = Parser(tokenize(normalize(expression)), x).parse()
            if (value.isFinite()) value else null
        } catch (_: Throwable) {
            null
        }
    }

    // —— 规范化：Unicode 运算符 / 上标 / 全角括号 ——

    private fun normalize(raw: String): String {
        val sb = StringBuilder(raw.length + 8)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when (c) {
                '×', '·', '∙' -> sb.append('*')
                '÷' -> sb.append('/')
                '−', '–', '—' -> sb.append('-')
                '＋' -> sb.append('+')
                '－' -> sb.append('-')
                '＊' -> sb.append('*')
                '／' -> sb.append('/')
                '（' -> sb.append('(')
                '）' -> sb.append(')')
                '，' -> sb.append(',')
                'π' -> sb.append("pi")
                '⁻', '⁰', '¹', '²', '³', '⁴', '⁵', '⁶', '⁷', '⁸', '⁹' -> {
                    // 连续上标（如 x⁻¹、x²³）整体翻译成 ^(-1) / ^23
                    val start = i
                    while (i < raw.length && isSuperscript(raw[i])) i++
                    val sup = raw.substring(start, i)
                    val digits = buildString {
                        for (ch in sup) when (ch) {
                            '⁻' -> append('-')
                            '⁰' -> append('0')
                            '¹' -> append('1')
                            '²' -> append('2')
                            '³' -> append('3')
                            '⁴' -> append('4')
                            '⁵' -> append('5')
                            '⁶' -> append('6')
                            '⁷' -> append('7')
                            '⁸' -> append('8')
                            '⁹' -> append('9')
                            else -> Unit
                        }
                    }
                    if (digits.startsWith("-")) sb.append("^(").append(digits).append(')')
                    else sb.append('^').append(digits)
                    continue
                }
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    private fun isSuperscript(c: Char): Boolean =
        c == '⁻' || c == '¹' || c == '²' || c == '³' || c in '⁰'..'⁹'

    // —— token ——

    private enum class Kind { NUM, IDENT, PLUS, MINUS, STAR, SLASH, CARET, LPAREN, RPAREN, COMMA, END }

    private class Token(val kind: Kind, val text: String = "", val value: Double = 0.0)

    /** 已知名字按长度倒序，支持 2x / 2pi / xsin(x) 这类连写拆分。 */
    private val NAMES: List<String> = listOf(
        "sqrt", "sin", "cos", "tan", "cot", "sec", "csc", "log", "abs", "exp", "ln", "lg", "pi", "e", "x"
    ).sortedByDescending { it.length }

    private val FUNCTIONS = setOf("sqrt", "abs", "sin", "cos", "tan", "cot", "sec", "csc", "log", "ln", "lg", "exp")

    private fun tokenize(src: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        while (i < src.length) {
            val c = src[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || c == '.' -> {
                    val start = i
                    var dots = 0
                    while (i < src.length && (src[i].isDigit() || src[i] == '.')) {
                        if (src[i] == '.') dots++
                        i++
                    }
                    if (dots > 1) throw IllegalArgumentException("bad number")
                    // 科学计数法：2e3 / 1.5E-2
                    if (i < src.length && (src[i] == 'e' || src[i] == 'E')) {
                        var j = i + 1
                        if (j < src.length && (src[j] == '+' || src[j] == '-')) j++
                        if (j < src.length && src[j].isDigit()) {
                            i = j
                            while (i < src.length && src[i].isDigit()) i++
                        }
                    }
                    val text = src.substring(start, i)
                    val v = text.toDoubleOrNull()
                    if (v == null || !v.isFinite()) throw IllegalArgumentException("bad number")
                    out += Token(Kind.NUM, text, v)
                }
                c.isLetter() -> {
                    val start = i
                    while (i < src.length && src[i].isLetter()) i++
                    val word = src.substring(start, i).lowercase()
                    var p = 0
                    while (p < word.length) {
                        val hit = NAMES.firstOrNull { word.startsWith(it, p) }
                            ?: throw IllegalArgumentException("unknown symbol")
                        out += Token(Kind.IDENT, hit)
                        p += hit.length
                    }
                }
                else -> {
                    val kind = when (c) {
                        '+' -> Kind.PLUS
                        '-' -> Kind.MINUS
                        '*' -> Kind.STAR
                        '/' -> Kind.SLASH
                        '^' -> Kind.CARET
                        '(' -> Kind.LPAREN
                        ')' -> Kind.RPAREN
                        ',' -> Kind.COMMA
                        else -> throw IllegalArgumentException("unknown char")
                    }
                    out += Token(kind, c.toString())
                    i++
                }
            }
        }
        out += Token(Kind.END)
        return out
    }

    // —— 递归下降解析 + 即时求值 ——

    private class Parser(private val tokens: List<Token>, private val xValue: Double) {
        private var pos = 0
        private var depth = 0

        fun parse(): Double {
            val value = expression()
            if (peek().kind != Kind.END) throw IllegalArgumentException("unexpected token")
            return value
        }

        private fun peek(): Token = tokens[pos]

        private fun expression(): Double {
            var value = term()
            while (true) {
                value = when (peek().kind) {
                    Kind.PLUS -> {
                        pos++
                        value + term()
                    }
                    Kind.MINUS -> {
                        pos++
                        value - term()
                    }
                    else -> return value
                }
            }
        }

        private fun term(): Double {
            var value = unary()
            while (true) {
                value = when (peek().kind) {
                    Kind.STAR -> {
                        pos++
                        value * unary()
                    }
                    Kind.SLASH -> {
                        pos++
                        val divisor = unary()
                        if (divisor == 0.0) throw IllegalArgumentException("division by zero")
                        value / divisor
                    }
                    // 隐式乘法：2x、2(x+1)、(x+1)(x-1)、2sqrt(x)
                    Kind.IDENT, Kind.LPAREN -> value * unary()
                    Kind.NUM -> {
                        // 只有紧跟 ) 或函数/常量名的数字才算隐式乘法；x 2 不是合法写法
                        val prev = tokens[pos - 1].kind
                        if (prev == Kind.RPAREN || prev == Kind.IDENT) value * unary() else return value
                    }
                    else -> return value
                }
            }
        }

        private fun unary(): Double {
            depth++
            if (depth > MAX_DEPTH) throw IllegalArgumentException("expression too deep")
            try {
                return when (peek().kind) {
                    Kind.MINUS -> {
                        pos++
                        -unary()
                    }
                    Kind.PLUS -> {
                        pos++
                        unary()
                    }
                    else -> power()
                }
            } finally {
                depth--
            }
        }

        private fun power(): Double {
            val base = primary()
            if (peek().kind == Kind.CARET) {
                pos++
                val exponent = unary() // 右结合：2^3^2 = 2^(3^2)
                if (base.isNaN() || exponent.isNaN()) return Double.NaN
                return base.pow(exponent)
            }
            return base
        }

        private fun primary(): Double {
            val token = peek()
            return when (token.kind) {
                Kind.NUM -> {
                    pos++
                    token.value
                }
                Kind.LPAREN -> {
                    pos++
                    val v = expression()
                    if (peek().kind != Kind.RPAREN) throw IllegalArgumentException("missing )")
                    pos++
                    v
                }
                Kind.IDENT -> {
                    pos++
                    when (token.text) {
                        "x" -> xValue
                        "pi" -> Math.PI
                        "e" -> Math.E
                        else -> {
                            if (token.text !in FUNCTIONS) throw IllegalArgumentException("unknown name")
                            if (peek().kind != Kind.LPAREN) throw IllegalArgumentException("missing ( after function")
                            pos++
                            val args = ArrayList<Double>(2)
                            args += expression()
                            while (peek().kind == Kind.COMMA) {
                                pos++
                                args += expression()
                            }
                            if (peek().kind != Kind.RPAREN) throw IllegalArgumentException("missing )")
                            pos++
                            callFunction(token.text, args)
                                ?: throw IllegalArgumentException("bad function call")
                        }
                    }
                }
                else -> throw IllegalArgumentException("unexpected token")
            }
        }

        private fun callFunction(name: String, args: List<Double>): Double? {
            if (args.isEmpty()) return null
            val a = args[0]
            return when (name) {
                "sqrt" -> if (args.size == 1) sqrt(a) else null
                "abs" -> if (args.size == 1) abs(a) else null
                "sin" -> if (args.size == 1) sin(a) else null
                "cos" -> if (args.size == 1) cos(a) else null
                "tan" -> if (args.size == 1) tan(a) else null
                // 0.4.65：补齐余切/正割/余割——缺失时含它们的函数题会静默丢图像与数据卡
                "cot" -> if (args.size == 1) { val s = sin(a); if (s == 0.0) null else cos(a) / s } else null
                "sec" -> if (args.size == 1) { val c = cos(a); if (c == 0.0) null else 1.0 / c } else null
                "csc" -> if (args.size == 1) { val s = sin(a); if (s == 0.0) null else 1.0 / s } else null
                "ln" -> if (args.size == 1) ln(a) else null
                "lg" -> if (args.size == 1) log10(a) else null
                "exp" -> if (args.size == 1) exp(a) else null
                "log" -> when (args.size) {
                    1 -> log10(a)
                    2 -> {
                        val base = args[1]
                        if (base <= 0.0 || base == 1.0) null else ln(a) / ln(base)
                    }
                    else -> null
                }
                else -> null
            }
        }
    }
}
