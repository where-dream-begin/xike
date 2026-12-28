package com.tomato.clock.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.ui.theme.GlassPalette

/**
 * 轻量 Markdown + LaTeX 子集渲染（AI 回复专用，不引第三方库）。
 *
 * Markdown：**粗体** *斜体* ~~删除~~ `行内代码` ```代码块```、# 标题、- / 1. 列表、
 * > 引用、--- 分隔线、[文字](链接) 只取文字；未闭合的标记按字面输出（流式半截安全）。
 * 公式：$行内$ / $$块级$$，支持 \frac \sqrt ^ _ \int_{a}^{b} \sum \lim 及常用希腊字母 / 运算符；
 * 未识别的命令降级为命令名（去掉反斜杠），绝不把原始 LaTeX 源码整段砸给用户。
 * 分数按 a/b 斜排（含必要括号），上下标用 BaselineShift 真排版；块级公式居中加玻璃底。
 */

/** 行内渲染所需颜色（纯数据，JVM 单测可直接构造，不依赖 MaterialTheme） */
internal data class MarkdownColors(
    val text: Color,
    val muted: Color,
    val accent: Color,
    val codeFill: Color,
    val codeText: Color
)

internal sealed interface MdBlock {
    data class Paragraph(val lines: List<String>) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Code(val code: String) : MdBlock
    data class DisplayMath(val tex: String) : MdBlock
    data class ListBlock(val items: List<MdItem>) : MdBlock
    data class Quote(val lines: List<String>) : MdBlock
    data class Table(val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

internal data class MdItem(val indent: Int, val marker: String, val text: String)

private val MD_HEADING = Regex("^(#{1,6})\\s+(.*)$")
private val MD_LIST = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")
private val MD_RULE = Regex("^(?:-{3,}|\\*{3,}|_{3,})$")
private val MD_TABLE_SEP = Regex("^:?-{3,}:?$")

/** 拆一行 Markdown 表格（去掉首尾竖线，单元格 trim） */
private fun tableCells(line: String): List<String> =
    line.trim().trim('|').split('|').map { it.trim() }

/** 块级解析：代码块 / 块级公式 / 标题 / 列表组 / 引用 / 分隔线 / 段落 */
internal fun parseMarkdown(src: String): List<MdBlock> {
    val lines = src.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    val out = mutableListOf<MdBlock>()
    var i = 0
    while (i < lines.size) {
        val raw = lines[i]
        val t = raw.trimStart()
        when {
            t.isEmpty() -> i++
            t.startsWith("```") -> {
                val sb = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    if (sb.isNotEmpty()) sb.append('\n')
                    sb.append(lines[i])
                    i++
                }
                if (i < lines.size) i++
                out += MdBlock.Code(sb.toString())
            }
            t == "\$\$" -> {
                val sb = StringBuilder()
                i++
                while (i < lines.size && lines[i].trim() != "\$\$") {
                    if (sb.isNotEmpty()) sb.append('\n')
                    sb.append(lines[i])
                    i++
                }
                if (i < lines.size) i++
                out += MdBlock.DisplayMath(sb.toString())
            }
            t.length > 4 && t.startsWith("\$\$") && t.endsWith("\$\$") -> {
                out += MdBlock.DisplayMath(t.substring(2, t.length - 2))
                i++
            }
            t.startsWith("|") && t.count { it == '|' } >= 2 -> {
                // 管道表格：首行表头 + 分隔行（| --- | --- |）+ 数据行；分隔行不渲染
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trimStart().startsWith("|")) {
                    val cells = tableCells(lines[i])
                    if (cells.isNotEmpty() && cells.any { it.isNotEmpty() } &&
                        cells.none { MD_TABLE_SEP.matches(it) }) rows += cells
                    i++
                }
                if (rows.isNotEmpty()) out += MdBlock.Table(rows)
            }
            MD_HEADING.matches(t) -> {
                val m = MD_HEADING.matchEntire(t)!!
                out += MdBlock.Heading(m.groupValues[1].length, m.groupValues[2].trim())
                i++
            }
            MD_RULE.matches(t) -> { out += MdBlock.Rule; i++ }
            MD_LIST.matches(raw) -> {
                val items = mutableListOf<MdItem>()
                while (i < lines.size && MD_LIST.matches(lines[i])) {
                    val m = MD_LIST.matchEntire(lines[i])!!
                    items += MdItem(m.groupValues[1].length, m.groupValues[2], m.groupValues[3])
                    i++
                }
                out += MdBlock.ListBlock(items)
            }
            t.startsWith(">") -> {
                val ls = mutableListOf<String>()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                    ls += lines[i].trimStart().removePrefix(">").removePrefix(" ").trimEnd()
                    i++
                }
                out += MdBlock.Quote(ls)
            }
            else -> {
                val ls = mutableListOf<String>()
                while (i < lines.size) {
                    val l = lines[i]
                    val lt = l.trimStart()
                    val special = lt.isEmpty() || lt.startsWith("```") || lt == "\$\$" ||
                        MD_HEADING.matches(lt) || MD_LIST.matches(l) || lt.startsWith(">") ||
                        MD_RULE.matches(lt) || (lt.startsWith("|") && lt.count { it == '|' } >= 2)
                    if (special && ls.isNotEmpty()) break
                    if (special && ls.isEmpty()) break
                    ls += l
                    i++
                }
                if (ls.isNotEmpty()) out += MdBlock.Paragraph(ls)
            }
        }
    }
    return out
}

/* ------------------------------ 行内（Markdown + 公式） ------------------------------ */

internal fun buildInline(text: String, base: TextUnit, colors: MarkdownColors): AnnotatedString =
    buildAnnotatedString { appendInline(this, text, 0, text.length, base, colors) }

/** 有界子串查找（[from, until) 内）：不依赖 indexOf 的 endIndex 重载，避免解析歧义 */
private fun findSub(s: CharSequence, needle: String, from: Int, until: Int): Int {
    var i = from.coerceAtLeast(0)
    val limit = minOf(until, s.length) - needle.length
    while (i <= limit) {
        var j = 0
        while (j < needle.length && s[i + j] == needle[j]) j++
        if (j == needle.length) return i
        i++
    }
    return -1
}

/** 有界字符查找（[from, until) 内） */
private fun findChar(s: CharSequence, ch: Char, from: Int, until: Int): Int {
    var i = from.coerceAtLeast(0)
    val limit = minOf(until, s.length)
    while (i < limit) {
        if (s[i] == ch) return i
        i++
    }
    return -1
}

private fun appendInline(
    b: AnnotatedString.Builder,
    s: String,
    start: Int,
    end: Int,
    base: TextUnit,
    colors: MarkdownColors
) {
    var i = start
    while (i < end) {
        val ch = s[i]
        when {
            ch == '*' && i + 1 < end && s[i + 1] == '*' -> {
                val j = findSub(s, "**", i + 2, end)
                if (j >= 0) {
                    b.pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    appendInline(b, s, i + 2, j, base, colors)
                    b.pop()
                    i = j + 2
                } else { b.append("**"); i += 2 }
            }
            ch == '~' && i + 1 < end && s[i + 1] == '~' -> {
                val j = findSub(s, "~~", i + 2, end)
                if (j >= 0) {
                    b.pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                    appendInline(b, s, i + 2, j, base, colors)
                    b.pop()
                    i = j + 2
                } else { b.append("~~"); i += 2 }
            }
            ch == '*' -> {
                val j = findChar(s, '*', i + 1, end)
                if (j > i + 1) {
                    b.pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    appendInline(b, s, i + 1, j, base, colors)
                    b.pop()
                    i = j + 1
                } else { b.append('*'); i++ }
            }
            ch == '`' -> {
                val j = findChar(s, '`', i + 1, end)
                if (j > i) {
                    b.pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = base * 0.92f,
                            background = colors.codeFill,
                            color = colors.codeText
                        )
                    )
                    b.append(s.substring(i + 1, j))
                    b.pop()
                    i = j + 1
                } else { b.append('`'); i++ }
            }
            ch == '\$' -> {
                val double = i + 1 < end && s[i + 1] == '\$'
                val delim = if (double) "\$\$" else "\$"
                val j = findSub(s, delim, i + delim.length, end)
                if (j > i) {
                    val tex = s.substring(i + delim.length, j)
                    if (tex.isNotBlank()) appendMath(b, MathCursor(tex), base, colors)
                    else b.append(delim)
                    i = j + delim.length
                } else { b.append('\$'); i++ }
            }
            // DeepSeek 等模型常用 \( … \) / \[ … \] 作为公式定界符，与 $…$ 等价处理
            ch == '\\' && i + 1 < end && s[i + 1] == '(' -> {
                val j = findSub(s, "\\)", i + 2, end)
                if (j > i) {
                    val tex = s.substring(i + 2, j)
                    if (tex.isNotBlank()) appendMath(b, MathCursor(tex), base, colors) else b.append("\\(")
                    i = j + 2
                } else { b.append("\\("); i += 2 }
            }
            ch == '\\' && i + 1 < end && s[i + 1] == '[' -> {
                val j = findSub(s, "\\]", i + 2, end)
                if (j > i) {
                    val tex = s.substring(i + 2, j)
                    if (tex.isNotBlank()) appendMath(b, MathCursor(tex), base, colors) else b.append("\\[")
                    i = j + 2
                } else { b.append("\\["); i += 2 }
            }
            ch == '[' -> {
                val close = findSub(s, "](", i, end)
                val j = if (close > i) findChar(s, ')', close + 2, end) else -1
                if (j > close) {
                    b.append(s.substring(i + 1, close))
                    i = j + 1
                } else { b.append('['); i++ }
            }
            else -> { b.append(ch); i++ }
        }
    }
}

/* ------------------------------ LaTeX 子集 ------------------------------ */

private class MathCursor(val s: String, var i: Int = 0)

private val MATH_COMMAND = Regex("[A-Za-z]+")
private val SIMPLE_TOKEN = Regex("^[A-Za-z0-9.]+$")

/** 常用符号：命令名 → 字符（覆盖学习场景高频项） */
private val SYMBOLS = mapOf(
    "pi" to "π", "Pi" to "Π", "alpha" to "α", "beta" to "β", "gamma" to "γ",
    "delta" to "δ", "Delta" to "Δ", "epsilon" to "ε", "zeta" to "ζ", "eta" to "η",
    "theta" to "θ", "Theta" to "Θ", "lambda" to "λ", "mu" to "μ", "nu" to "ν",
    "xi" to "ξ", "rho" to "ρ", "sigma" to "σ", "Sigma" to "Σ", "tau" to "τ",
    "phi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω", "Omega" to "Ω",
    "times" to "×", "div" to "÷", "cdot" to "·", "pm" to "±", "mp" to "∓",
    "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "neq" to "≠", "ne" to "≠",
    "approx" to "≈", "equiv" to "≡", "sim" to "∼", "propto" to "∝", "cong" to "≅",
    "infty" to "∞", "in" to "∈", "notin" to "∉", "subset" to "⊂", "supset" to "⊃",
    "cup" to "∪", "cap" to "∩", "emptyset" to "∅", "forall" to "∀", "exists" to "∃",
    "rightarrow" to "→", "to" to "→", "leftarrow" to "←", "Leftarrow" to "⇐",
    "Rightarrow" to "⇒", "Leftrightarrow" to "⇔", "mapsto" to "↦",
    "sum" to "∑", "prod" to "∏", "int" to "∫", "iint" to "∬", "iiint" to "∭",
    "partial" to "∂", "nabla" to "∇", "lim" to "lim", "log" to "log", "ln" to "ln",
    "exp" to "exp", "sin" to "sin", "cos" to "cos", "tan" to "tan",
    "min" to "min", "max" to "max", "gcd" to "gcd",
    "cdots" to "⋯", "ldots" to "…", "vdots" to "⋮", "ddots" to "⋱",
    "degree" to "°", "angle" to "∠", "perp" to "⊥", "parallel" to "∥",
    "prime" to "′", "ell" to "ℓ", "hbar" to "ℏ",
    "lceil" to "⌈", "rceil" to "⌉", "lfloor" to "⌊", "rfloor" to "⌋",
    "quad" to "   ", "qquad" to "      ",
    "ldots" to "…", "dots" to "…", "star" to "⋆", "ast" to "∗",
    "subseteq" to "⊆", "supseteq" to "⊇", "equiv" to "≡", "therefore" to "∴",
    "because" to "∵", "oplus" to "⊕", "otimes" to "⊗"
)

/** 块级 / 行内公式共用：把 LaTeX 子集转成带样式的 AnnotatedString */
internal fun mathAnnotated(src: String, base: TextUnit, colors: MarkdownColors): AnnotatedString =
    buildAnnotatedString { appendMath(this, MathCursor(src), base, colors) }

private fun appendMath(
    b: AnnotatedString.Builder,
    c: MathCursor,
    base: TextUnit,
    colors: MarkdownColors
) {
    while (c.i < c.s.length) {
        val ch = c.s[c.i]
        when {
            ch == '\\' -> {
                c.i++
                if (c.i >= c.s.length) break
                val next = c.s[c.i]
                if (next.isLetter()) {
                    val m = MATH_COMMAND.find(c.s, c.i) ?: break
                    val name = m.value
                    c.i = m.range.last + 1
                    when (name) {
                        "frac" -> {
                            val a = readGroup(c)
                            val d = readGroup(c)
                            val atomA = SIMPLE_TOKEN.matches(a) && a.length <= 6
                            val atomD = SIMPLE_TOKEN.matches(d) && d.length <= 6
                            if (!atomA) b.append('(')
                            appendMath(b, MathCursor(a), base, colors)
                            if (!atomA) b.append(')')
                            b.append('/')
                            if (!atomD) b.append('(')
                            appendMath(b, MathCursor(d), base, colors)
                            if (!atomD) b.append(')')
                        }
                        "sqrt" -> {
                            val g = readGroup(c)
                            if (SIMPLE_TOKEN.matches(g)) {
                                b.append('√')
                                appendMath(b, MathCursor(g), base, colors)
                            } else {
                                b.append("√(")
                                appendMath(b, MathCursor(g), base, colors)
                                b.append(')')
                            }
                        }
                        "left", "right" -> {
                            while (c.i < c.s.length && c.s[c.i].isWhitespace()) c.i++
                            if (c.i < c.s.length) {
                                val d = c.s[c.i]
                                c.i++
                                if (d != '.') b.append(d)
                            }
                        }
                        "text", "mathrm", "operatorname", "mbox", "mathbf", "mathit",
                        "mathsf", "boldsymbol", "mathbb", "mathcal" -> b.append(readGroup(c))
                        "overline" -> { b.append(readGroup(c)); b.append('\u0304') }
                        "underbrace", "overbrace" -> {
                            // 0.3.0 真机教案：模型会写 \underbrace{1}_{第一段}。
                            // 渲染花括号里的内容；紧随的 _{…} 按普通下标当标签，不能把命令名漏到板书里。
                            appendMath(b, MathCursor(readGroup(c)), base, colors)
                        }
                        "displaystyle", "textstyle", "limits", "nolimits", ",", ";" -> Unit
                        else -> {
                            val sym = SYMBOLS[name]
                            if (sym != null) b.append(sym) else b.append(name)
                        }
                    }
                } else {
                    val d = c.s[c.i]
                    c.i++
                    when (d) {
                        ',', ';', ':', '!', '\\' -> Unit
                        else -> b.append(d)
                    }
                }
            }
            ch == '^' || ch == '_' -> {
                c.i++
                val g = readGroup(c)
                b.pushStyle(
                    SpanStyle(
                        fontSize = base * 0.72f,
                        baselineShift = if (ch == '^') BaselineShift.Superscript else BaselineShift.Subscript
                    )
                )
                appendMath(b, MathCursor(g), base, colors)
                b.pop()
            }
            ch == '{' || ch == '}' || ch == '\$' -> c.i++
            else -> { b.append(ch); c.i++ }
        }
    }
}

/** 读一组 {…}（或单字符）；游标推进 */
private fun readGroup(c: MathCursor): String {
    if (c.i >= c.s.length) return ""
    if (c.s[c.i] == '{') {
        var depth = 0
        val start = c.i + 1
        var j = c.i
        while (j < c.s.length) {
            if (c.s[j] == '{') depth++
            else if (c.s[j] == '}') {
                depth--
                if (depth == 0) break
            }
            j++
        }
        val end = if (j < c.s.length) j else c.s.length
        c.i = if (j < c.s.length) j + 1 else c.s.length
        return c.s.substring(start, end)
    }
    val ch = c.s[c.i]
    c.i++
    return ch.toString()
}

/* ------------------------------ Compose 组件 ------------------------------ */

/**
 * AI 回复正文渲染：Markdown 块 + 行内样式 + 公式；流式半截文本安全（未闭合标记按字面输出）。
 */
@Composable
fun InkMarkdownText(
    text: String,
    p: GlassPalette,
    modifier: Modifier = Modifier,
    color: Color = p.text,
    baseSize: TextUnit = 15.sp,
    lineHeight: TextUnit = 24.sp
) {
    val blocks = remember(text) { parseMarkdown(text) }
    val colors = remember(p, color) { MarkdownColors(color, p.muted, p.accent, p.codeFill, color) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Paragraph -> Text(
                    text = buildInline(block.lines.joinToString("\n"), baseSize, colors),
                    color = color,
                    fontSize = baseSize,
                    lineHeight = lineHeight
                )
                is MdBlock.Heading -> Text(
                    text = buildInline(block.text, baseSize, colors),
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = baseSize * when (block.level) { 1 -> 1.35f; 2 -> 1.2f; else -> 1.08f },
                    lineHeight = lineHeight * 1.2f,
                    color = color
                )
                is MdBlock.Code -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.codeFill)
                        .border(1.dp, p.chipBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = block.code,
                        fontFamily = FontFamily.Monospace,
                        fontSize = baseSize * 0.86f,
                        lineHeight = lineHeight * 0.95f,
                        color = color
                    )
                }
                is MdBlock.DisplayMath -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.codeFill)
                        .border(1.dp, p.chipBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mathAnnotated(block.tex, baseSize * 1.12f, colors),
                        color = color,
                        fontSize = baseSize * 1.12f,
                        lineHeight = lineHeight * 1.15f,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                is MdBlock.ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    block.items.forEach { item ->
                        Row(Modifier.padding(start = (item.indent.coerceAtMost(8) * 4).dp)) {
                            Text(
                                text = item.marker + " ",
                                fontSize = baseSize * 0.95f,
                                fontWeight = FontWeight.Medium,
                                color = p.muted,
                                modifier = Modifier.widthIn(min = 24.dp)
                            )
                            Text(
                                text = buildInline(item.text, baseSize, colors),
                                color = color,
                                fontSize = baseSize,
                                lineHeight = lineHeight,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                is MdBlock.Quote -> Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)
                ) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(p.accent.copy(alpha = 0.5f))
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        block.lines.forEachIndexed { idx, l ->
                            if (idx > 0) Spacer(Modifier.height(3.dp))
                            Text(
                                text = buildInline(l, baseSize, colors),
                                color = p.muted,
                                fontSize = baseSize * 0.96f,
                                lineHeight = lineHeight
                            )
                        }
                    }
                }
                is MdBlock.Table -> {
                    val cols = block.rows.maxOfOrNull { it.size } ?: 0
                    val tableShape = RoundedCornerShape(10.dp)
                    Column(
                        Modifier.fillMaxWidth().clip(tableShape).background(colors.codeFill)
                            .border(1.dp, p.chipBorder, tableShape).padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        block.rows.forEachIndexed { r, cells ->
                            if (r == 1) {
                                Spacer(Modifier.height(2.dp))
                                Box(Modifier.fillMaxWidth().height(1.dp).background(p.chipBorder))
                                Spacer(Modifier.height(4.dp))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                for (c in 0 until cols) {
                                    Text(
                                        text = buildInline(cells.getOrElse(c) { "" }, baseSize * 0.9f, colors),
                                        color = if (r == 0) p.muted else color,
                                        fontSize = baseSize * 0.88f,
                                        lineHeight = lineHeight * 0.95f,
                                        fontWeight = if (r == 0) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
                MdBlock.Rule -> Box(
                    Modifier.fillMaxWidth().height(1.dp).background(p.chipBorder)
                )
            }
        }
    }
}
