package com.tomato.clock.domain.lecture

/**
 * 0.4.31：轻量数学排版美化。
 * 把模型输出里常见的 ASCII / LaTeX 写法（x^2、\\frac{1}{2}、\\int_a^b、\\le …）
 * 转成便于阅读的 Unicode 数学符号，不改语义、不依赖外部排版库。
 */
object MathPretty {

    private val SUPERSCRIPTS = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', 'n' to 'ⁿ', 'i' to 'ⁱ', 'x' to 'ˣ',
        'a' to 'ᵃ', 'b' to 'ᵇ', 'y' to 'ʸ', 'k' to 'ᵏ', 'm' to 'ᵐ',
        't' to 'ᵗ', 'r' to 'ʳ', 'd' to 'ᵈ', 'c' to 'ᶜ', 'e' to 'ᵉ',
        'o' to 'ᵒ', 'p' to 'ᵖ', 's' to 'ˢ', 'v' to 'ᵛ', 'w' to 'ʷ', 'z' to 'ᶻ',
        // 嵌套幂（如 e^{-t^2}）先转出 ² 后，再参与外层映射
        '⁰' to '⁰', '¹' to '¹', '²' to '²', '³' to '³', '⁴' to '⁴',
        '⁵' to '⁵', '⁶' to '⁶', '⁷' to '⁷', '⁸' to '⁸', '⁹' to '⁹',
        '⁺' to '⁺', '⁻' to '⁻'
    )

    private val SUBSCRIPTS = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', 'n' to 'ₙ', 'i' to 'ᵢ', 'x' to 'ₓ',
        'a' to 'ₐ', 'k' to 'ₖ', 'm' to 'ₘ'
    )
    // 0.4.65：Unicode 没有拉丁下标 b，此前映射成希腊 β（aᵦ）会扭曲数学含义，改为保留原字符

    private val COMMANDS = mapOf(
        "cdot" to "·", "times" to "×", "div" to "÷", "pm" to "±", "mp" to "∓",
        "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "ne" to "≠", "neq" to "≠",
        "approx" to "≈", "equiv" to "≡", "infty" to "∞",
        "pi" to "π", "alpha" to "α", "beta" to "β", "gamma" to "γ", "theta" to "θ",
        "Delta" to "Δ", "delta" to "δ", "lambda" to "λ", "mu" to "μ", "sigma" to "σ",
        "angle" to "∠", "triangle" to "△", "parallel" to "∥", "perp" to "⊥",
        "because" to "∵", "therefore" to "∴",
        "in" to "∈", "notin" to "∉", "subset" to "⊂", "subseteq" to "⊆",
        "cup" to "∪", "cap" to "∩", "emptyset" to "∅",
        "rightarrow" to "→", "to" to "→", "leftarrow" to "←",
        "Rightarrow" to "⇒", "Leftarrow" to "⇐", "leftrightarrow" to "↔",
        "int" to "∫", "sum" to "∑", "prod" to "∏", "partial" to "∂", "prime" to "′",
        "ldots" to "…", "cdots" to "⋯", "dots" to "…",
        "sim" to "∼", "simeq" to "≃", "cong" to "≅", "equiv" to "≡",
        "sin" to "sin", "cos" to "cos", "tan" to "tan", "cot" to "cot", "sec" to "sec", "csc" to "csc",
        "arcsin" to "arcsin", "arccos" to "arccos", "arctan" to "arctan",
        "log" to "log", "ln" to "ln", "lg" to "lg", "exp" to "exp", "lim" to "lim",
        "max" to "max", "min" to "min", "circ" to "°",
        "varepsilon" to "ε", "phi" to "φ", "omega" to "ω", "rho" to "ρ",
        "tau" to "τ", "eta" to "η", "zeta" to "ζ", "nu" to "ν", "xi" to "ξ",
        "psi" to "ψ", "chi" to "χ", "longrightarrow" to "⟶"
    )

    fun pretty(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return s

        // 去掉数学定界符（$ / \( \) / \[ \]）与 Markdown 粗体标记
        s = s.replace("\\(", "").replace("\\)", "")
            .replace("\\[", "").replace("\\]", "")
        s = s.replace("$$", "").replace("$", "")
        s = s.replace("**", "")

        // 0.4.73：\sqrt 先转、再转 \frac，并循环几轮——模型常写嵌套（\frac{1}{x\sqrt{4-x^2}}），
        // 只跑一遍会因为分母里还有花括号而漏转，最终把 \frac 原样留给用户
        val frac = Regex("""\\[dt]?frac\{([^{}]+)\}\{([^{}]+)\}""")
        val sqrt = Regex("""\\sqrt\{([^{}]+)\}""")
        var guard = 0
        while (guard++ < 8) {
            var changed = false
            if (sqrt.containsMatchIn(s)) {
                s = sqrt.replace(s) { m ->
                    val inner = m.groupValues[1]
                    if (inner.length == 1) "√$inner" else "√($inner)"
                }
                changed = true
            }
            if (frac.containsMatchIn(s)) {
                s = frac.replace(s) { m ->
                    val a = m.groupValues[1].trim()
                    val b = m.groupValues[2].trim()
                    val left = if (a.length > 1 && !a.startsWith("(")) "($a)" else a
                    val right = if (b.length > 1 && !b.startsWith("(")) "($b)" else b
                    "$left/$right"
                }
                changed = true
            }
            if (!changed) break
        }

        // \text{...} / \mathrm{...} 只保留内部文字
        s = Regex("""\\(?:text|mathrm|mathbf|operatorname)\{([^{}]*)\}""").replace(s) { it.groupValues[1] }

        // \left \right 等排版指令直接去掉
        s = s.replace(Regex("""\\(?:left|right|big|Big|bigl|bigr|quad|qquad)\b"""), "")
        s = s.replace(Regex("""\\[,;:! ]"""), " ")

        // 其余 \command
        s = Regex("""\\([A-Za-z]+)""").replace(s) { m ->
            COMMANDS[m.groupValues[1]] ?: m.value
        }

        // ASCII 关系符 / 运算符
        s = s
            .replace("<=", "≤").replace(">=", "≥").replace("!=", "≠")
            .replace("+-", "±").replace("->", "→").replace("=>", "⇒")
            .replace("+/-", "±")
            .replace("sqrt(", "√(")

        // 上标：先转单字符（处理嵌套幂），再转 ^{...}
        s = Regex("""\^([0-9+\-nixyabkmtrdceopsvwz])""").replace(s) { m -> toScript(m.groupValues[1], SUPERSCRIPTS, "^", "", "") }
        s = Regex("""\^\{([^{}]+)\}""").replace(s) { m -> toScript(m.groupValues[1], SUPERSCRIPTS, "^", "⁽", "⁾") }

        // 下标：先转单字符，再转 _{...}
        s = Regex("""_([0-9+\-nixabkm])""").replace(s) { m -> toScript(m.groupValues[1], SUBSCRIPTS, "_", "", "") }
        s = Regex("""_\{([^{}]+)\}""").replace(s) { m -> toScript(m.groupValues[1], SUBSCRIPTS, "_", "₍", "₎") }

        // 集合关系符两侧不留空格：x ∈ [0,3] → x∈[0,3]
        s = Regex("""\s*([∈∉⊂⊆∪∩])\s*""").replace(s) { it.groupValues[1] }

        // 多余空白压缩
        return s.replace(Regex("""[ \t]{2,}"""), " ").trim()
    }

    private fun toScript(text: String, table: Map<Char, Char>, fallbackPrefix: String, open: String, close: String): String {
        val mapped = text.map { table[it] }
        if (mapped.all { it != null }) return mapped.joinToString("") { it.toString() }
        return fallbackPrefix + open + text + close
    }
}
