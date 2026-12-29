package com.tomato.clock.domain.lecture

/**
 * 0.4.32：把讲题文本（Markdown-lite + LaTeX 公式）转成可由 KaTeX 排版的 HTML。
 *
 * 支持：
 *  - 显式公式：`$...$` 行内、`$$...$$` 独立块、`\(...\)`、`\[...\]`
 *  - 裸公式启发式：模型常直接写 `f(x)=x^2-4x+3`、`x∈[0,3]`、`\frac{1}{2}`，
 *    命中数学信号（^ _ \ = ∈ ≤ √ ∫ …）的片段自动包成行内公式
 *  - 轻量 Markdown：`#` 标题、`- ` / `* ` 列表、`**粗体**`
 */
object LatexHtml {

    private val MATH_SIGNAL = Regex("""[\\^_=∈∉≤≥≠±×÷√∫∑∞→←⇒⇐↔∠△∥⊥∵∴⊂⊆∪∩∅π°′]""")

    private val CANDIDATE = Regex(
        """[A-Za-z0-9\s+\-*/=^_()\[\]{}.!|,;:'\\∈∉≤≥≠±×÷·→←⇒√∫∑∞π°′∠△∥⊥∵∴⊂⊆∪∩∅αβγθΔδλμσ]{2,}"""
    )

    /** 文本里是否含需要 KaTeX 排版的内容（显式 $ 或 LaTeX 命令/上下标/数学符号）。 */
    fun containsMath(text: String): Boolean {
        if (text.isBlank()) return false
        if (text.contains("$$") || text.contains("\\(") || text.contains("\\[")) return true
        if (Regex("""\$[^$\n]+\$""").containsMatchIn(text)) return true
        return CANDIDATE.findAll(text).any { looksLikeMath(it.value) }
    }

    /** 判断一个候选片段是否值得按公式排版。 */
    internal fun looksLikeMath(raw: String): Boolean {
        val t = raw.trim().trimEnd { it in ".,;:!" }
        if (t.length < 2) return false
        if (t.none { it.isLetterOrDigit() }) return false
        return MATH_SIGNAL.containsMatchIn(t) || t.contains('\\')
    }

    /** 生成完整 HTML 页面（相对路径引用同目录 katex.min.css / katex.min.js / fonts/）。 */
    fun page(text: String, dark: Boolean, fontSizePx: Float, lineHeightPx: Float): String {
        val ink = if (dark) "#E3DCCF" else "#1B1915"
        val body = bodyHtml(text)
        val height = if (dark) "#E3DCCF" else "#1B1915"
        return buildString {
            append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no\">")
            append("<link rel=\"stylesheet\" href=\"katex.min.css\">")
            append("<style>")
            append("html,body{margin:0;padding:0;background:transparent;color:$ink;")
            append("font-family:-apple-system,'Noto Sans CJK SC','PingFang SC',sans-serif;")
            append("font-size:${fontSizePx}px;line-height:${lineHeightPx}px;")
            append("word-break:break-word;overflow-wrap:anywhere;}")
            append(".p{margin:0 0 6px 0;} .p:last-child{margin-bottom:0;}")
            append(".h{font-weight:700;font-size:1.14em;margin:2px 0 6px 0;}")
            append(".li{margin:0 0 5px 0;padding-left:15px;position:relative;}")
            append(".li:before{content:'•';position:absolute;left:1px;opacity:.72;}")
            append(".display{margin:7px 0;text-align:center;overflow-x:auto;overflow-y:hidden;}")
            append(".katex{font-size:1.06em;} .katex-display{margin:0.25em 0;}")
            append("</style></head><body><div id=\"content\">")
            append(body)
            append("</div>")
            append("<script src=\"katex.min.js\"></script>")
            append("<script>")
            append("(function(){")
            append("function report(){try{if(window.LatexBridge&&window.LatexBridge.setHeight){")
            append("LatexBridge.setHeight(Math.ceil(document.getElementById('content').getBoundingClientRect().height));}}catch(e){}}")
            append("function render(){var els=document.querySelectorAll('[data-tex]');")
            append("for(var i=0;i<els.length;i++){var el=els[i];var tex=el.getAttribute('data-tex')||'';")
            append("var disp=el.getAttribute('data-display')==='1';")
            append("try{katex.render(tex,el,{displayMode:disp,throwOnError:false,strict:'ignore',trust:false});}")
            append("catch(e){el.textContent=tex;}}report();}")
            append("render();")
            append("if(document.fonts&&document.fonts.ready){document.fonts.ready.then(report);}")
            append("setTimeout(report,60);setTimeout(report,240);")
            append("window.addEventListener('resize',report);")
            append("})();")
            append("</script></body></html>")
        }
    }

    /** 正文 HTML（不含页面骨架），便于单测断言。 */
    internal fun bodyHtml(text: String): String {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = StringBuilder()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            if (trimmed.isEmpty()) { i++; continue }

            // 独立公式块：$$ ... $$ 或 \[ ... \]
            if (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) {
                val closeTag = if (trimmed.startsWith("$$")) "$$" else "\\]"
                val openLen = if (trimmed.startsWith("$$")) 2 else 2
                val firstRest = trimmed.substring(openLen)
                val sameLineClose = firstRest.indexOf(closeTag)
                if (sameLineClose >= 0) {
                    val tex = firstRest.substring(0, sameLineClose).trim()
                    if (tex.isNotEmpty()) appendDisplay(out, tex)
                    i++
                    continue
                }
                val sb = StringBuilder(firstRest)
                var j = i + 1
                var closed = false
                while (j < lines.size) {
                    val l = lines[j]
                    val idx = l.indexOf(closeTag)
                    if (idx >= 0) {
                        sb.append('\n').append(l.substring(0, idx))
                        closed = true
                        j++
                        break
                    } else {
                        sb.append('\n').append(l)
                        j++
                    }
                }
                appendDisplay(out, sb.toString().trim())
                i = if (closed) j else j
                continue
            }

            val bullet = trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ")
            val headingLevel = when {
                trimmed.startsWith("### ") -> 3
                trimmed.startsWith("## ") -> 2
                trimmed.startsWith("# ") -> 1
                else -> 0
            }
            when {
                headingLevel > 0 -> {
                    val content = trimmed.removePrefix("#".repeat(headingLevel)).trim()
                    out.append("<div class=\"h\">").append(inlineHtml(content)).append("</div>")
                }
                bullet -> {
                    val content = trimmed.substring(2).trim()
                    out.append("<div class=\"li\">").append(inlineHtml(content)).append("</div>")
                }
                else -> {
                    out.append("<div class=\"p\">").append(inlineHtml(trimmed)).append("</div>")
                }
            }
            i++
        }
        return out.toString()
    }

    private fun appendDisplay(out: StringBuilder, tex: String) {
        if (tex.isEmpty()) return
        out.append("<div class=\"display\" data-display=\"1\" data-tex=\"")
            .append(escapeAttr(tex)).append("\"></div>")
    }

    /** 单行内联解析：显式 $...$ / \(...\)、粗体、裸公式。 */
    internal fun inlineHtml(line: String): String {
        val out = StringBuilder()
        val plain = StringBuilder()
        var i = 0
        fun flushPlain() {
            if (plain.isNotEmpty()) {
                out.append(plainToHtml(plain.toString()))
                plain.clear()
            }
        }
        while (i < line.length) {
            val c = line[i]
            // 显式 $...$
            if (c == '$' && i + 1 < line.length && line[i + 1] != '$') {
                val end = line.indexOf('$', i + 1)
                if (end > i + 1) {
                    val tex = line.substring(i + 1, end).trim()
                    if (tex.isNotEmpty()) {
                        flushPlain()
                        out.append("<span class=\"im\" data-tex=\"").append(escapeAttr(tex)).append("\"></span>")
                        i = end + 1
                        continue
                    }
                }
            }
            // 显式 \(...\)
            if (c == '\\' && i + 1 < line.length && line[i + 1] == '(') {
                val end = line.indexOf("\\)", i + 2)
                if (end > i + 2) {
                    val tex = line.substring(i + 2, end).trim()
                    if (tex.isNotEmpty()) {
                        flushPlain()
                        out.append("<span class=\"im\" data-tex=\"").append(escapeAttr(tex)).append("\"></span>")
                        i = end + 2
                        continue
                    }
                }
            }
            // **粗体**
            if (c == '*' && i + 1 < line.length && line[i + 1] == '*') {
                val end = line.indexOf("**", i + 2)
                if (end > i + 2) {
                    flushPlain()
                    out.append("<b>").append(inlineHtml(line.substring(i + 2, end))).append("</b>")
                    i = end + 2
                    continue
                }
            }
            plain.append(c)
            i++
        }
        flushPlain()
        return out.toString()
    }

    /** 纯文本片段：命中的裸公式包成 KaTeX span，其余 HTML 转义。 */
    private fun plainToHtml(text: String): String {
        val sb = StringBuilder()
        var last = 0
        for (m in CANDIDATE.findAll(text)) {
            val raw = m.value
            val lead = raw.length - raw.trimStart().length
            val core = raw.trim().trimEnd { it in ".,;:!" }
            if (!looksLikeMath(core)) continue
            val start = m.range.first + lead
            val end = start + core.length
            if (start > last) sb.append(escapeHtml(text.substring(last, start)))
            sb.append("<span class=\"im\" data-tex=\"").append(escapeAttr(core)).append("\"></span>")
            last = end
        }
        if (last < text.length) sb.append(escapeHtml(text.substring(last)))
        return sb.toString()
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun escapeAttr(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("\n", "&#10;").replace("\r", "")
}
