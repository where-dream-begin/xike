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

    private val MATH_SIGNAL = Regex("""[\\^_=∈∉≤≥≠±×÷√∫∑∞→←⇒⇐↔∠△∥⊥∵∴⊂⊆∪∩∅π°′∼≈≅]""")

    private val EXTRA_MATH_CHARS = "∈∉≤≥≠±×÷·→←⇒⇐↔√∫∑∞π°′∠△∥⊥∵∴⊂⊆∪∩∅αβγθΔδλμσ∼≈≅≡"

    /** 文本里是否含需要 KaTeX 排版的内容（显式 $ 或 LaTeX 命令/上下标/数学符号）。 */
    fun containsMath(text: String): Boolean {
        if (text.isBlank()) return false
        if (text.contains("$$") || text.contains("\\(") || text.contains("\\[")) return true
        if (Regex("""\$[^$\n]+\$""").containsMatchIn(text)) return true
        return findMathSpans(text).any { looksLikeMath(text.substring(it)) }
    }

    /**
     * 找出文本里的疑似公式片段。
     * 关键：花括号内允许中文与标点（如 `\text{ 为 }`、`\text{阶无穷小}`），
     * 避免在中文处把 LaTeX 命令截断成不完整片段导致 KaTeX 解析失败显示源码。
     */
    private fun findMathSpans(text: String): List<IntRange> {
        val spans = ArrayList<IntRange>()
        var i = 0
        while (i < text.length) {
            if (!isMathChar(text[i], 0)) {
                i++
                continue
            }
            val start = i
            var depth = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\\') {
                    i++
                    if (i < text.length) {
                        if (text[i].isLetter()) {
                            while (i < text.length && text[i].isLetter()) i++
                        } else {
                            i++
                        }
                    }
                    continue
                }
                if (c == '{') {
                    depth++
                    i++
                    continue
                }
                if (c == '}') {
                    if (depth == 0) break
                    depth--
                    i++
                    continue
                }
                if (!isMathChar(c, depth)) break
                i++
            }
            var end = i
            while (end > start && text[end - 1] in " \t.,;:!") end--
            if (end > start) spans.add(start until end)
            if (i == start) i++
        }
        return spans
    }

    private fun isMathChar(c: Char, braceDepth: Int): Boolean {
        if (c == '\n' || c == '\r') return false
        // 花括号内可能是 \text{中文说明}，整体保留给 KaTeX
        if (braceDepth > 0) return true
        if (c.code < 128) {
            return c.isLetterOrDigit() || c in " \t+-*/=^_()[]{}.!|,;:'\\"
        }
        return c in EXTRA_MATH_CHARS
    }

    /** 判断一个候选片段是否值得按公式排版。 */
    internal fun looksLikeMath(raw: String): Boolean {
        val t = raw.trim().trimEnd { it in ".,;:!" }
        if (t.length < 2) return false
        if (t.none { it.isLetterOrDigit() }) return false
        return MATH_SIGNAL.containsMatchIn(t) || t.contains('\\')
    }

    /** 0.4.65：片段是否含中日韩字符（KaTeX 遇到未包 \text 的中文会报 Unknown character）。 */
    internal fun hasPlainCjk(s: String): Boolean = s.any {
        it.code in 0x3000..0x9FFF || it.code in 0xF900..0xFAFF || it.code in 0xFF00..0xFFEF
    }

    /** 0.4.73：模型给的 LaTeX 常带 \left/\right 不成对、\displaystyle、$ 残留等，先修一遍再交 KaTeX，减少渲染失败。 */
    internal fun repairTex(tex: String): String {
        var s = tex.trim().trim('$').trim()
        if (s.isEmpty()) return s
        val lefts = Regex("""\\left(?![a-zA-Z])""").findAll(s).count()
        val rights = Regex("""\\right(?![a-zA-Z])""").findAll(s).count()
        if (lefts != rights) {
            s = s.replace(Regex("""\\left\s*\.?"""), "").replace(Regex("""\\right\s*\.?"""), "")
        }
        s = s.replace("\\displaystyle", "").replace("\\!", "").replace("\\dfrac", "\\frac").trim()
        // 花括号不成对：去掉尾部孤立的 { / }（KaTeX 会整段报错，不如先截断）
        var open = 0
        for (c in s) {
            if (c == '{') open++ else if (c == '}') open--
        }
        if (open > 0) s = s.trimEnd().removeSuffix("{").trim()
        if (open < 0) s = s.trimEnd().removeSuffix("}").trim()
        return s
    }

    /** 生成完整 HTML 页面（相对路径引用同目录 katex.min.css / katex.min.js / fonts/）。 */
    fun page(
        text: String,
        dark: Boolean,
        fontSizePx: Float,
        lineHeightPx: Float,
        marks: List<LectureMark> = emptyList(),
        /** 0.4.60：单条公式超宽时按自然宽度排版并上报宽度，交给 Compose 横向滚动 */
        scrollX: Boolean = false,
        /** 0.4.64：>0 时（scrollX 混合模式）文本段落按此宽度折行，仅公式不折行撑开宽度 */
        wrapWidthPx: Float = 0f,
        /** 0.4.73：板书行需要跟当前行强调色一致时覆盖墨色（#RRGGBB） */
        inkOverride: String? = null
    ): String {
        val ink = inkOverride ?: if (dark) "#E3DCCF" else "#1B1915"
        val body = bodyHtml(text)
        val pen = if (dark) "#E79A63" else "#C9642F"
        val marksJson = buildMarksJson(marks)
        return buildString {
            append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no\">")
            append("<link rel=\"stylesheet\" href=\"katex.min.css\">")
            append("<style>")
            append("html,body{margin:0;padding:0;background:transparent;color:$ink;")
            append("font-family:-apple-system,'Noto Sans CJK SC','PingFang SC',sans-serif;")
            append("font-size:${fontSizePx}px;line-height:${lineHeightPx}px;")
            append("word-break:break-word;overflow-wrap:anywhere;}")
            append("#content{position:relative;}")
            append(".p{margin:0 0 6px 0;} .p:last-child{margin-bottom:0;}")
            append(".h{font-weight:700;font-size:1.14em;margin:2px 0 6px 0;}")
            append(".li{margin:0 0 5px 0;padding-left:15px;position:relative;}")
            append(".li:before{content:'•';position:absolute;left:1px;opacity:.72;}")
            // 0.4.73：overflow-y 不能用 hidden——大积分/大根号这类高公式会从下方被裁掉；
            // 非滚动态统一 visible，超宽交给外层 Compose 横向滚动
            append(".display{margin:7px 0;text-align:center;overflow:visible;}")
            append(".katex{font-size:1.06em;} .katex-display{margin:0.25em 0;}")
            // 0.4.70：Markdown 表格（文字稿说「列个小表格」时板书同步生成的表格）
            append(".tbl{border-collapse:collapse;margin:6px 0;font-size:.94em;line-height:1.5;}")
            append(".tbl th,.tbl td{border:1px solid rgba(128,128,128,.42);padding:3px 8px;text-align:center;white-space:nowrap;}")
            append(".tbl th{font-weight:700;background:rgba(128,128,128,.10);}")
            // 0.4.53/0.4.54：手写批注覆盖层（SVG 手绘不规则笔迹：波浪线 / 框 / 圈 / 荧光笔 / 下划线 / 双下划线 + 旁批）
            append(".mk{position:absolute;pointer-events:none;overflow:visible;opacity:0;transition:opacity .22s ease;}")
            append(".mk.on{opacity:1;}")
            append(".mknote{position:absolute;pointer-events:none;opacity:0;transition:opacity .22s ease;")
            append("font-size:.72em;line-height:1.25;color:$pen;white-space:nowrap;")
            append("font-family:'Noto Serif CJK SC',serif;font-weight:700;}")
            append(".mknote.on{opacity:1;}")
            // 0.4.73：内容底部留余量——最后一条公式的 margin 会塌陷出父容器，padding 能撑住不被裁
            append("#content{padding-bottom:10px;}")
            // 0.4.60：超宽单公式模式——公式不折行、不裁剪，body 按自然宽度排版并由 Compose 横向滑动查看
            if (scrollX) {
                append("body.xs{width:max-content;margin:0 auto;}")
                append("body.xs #content{width:max-content;}")
                append("body.xs .display{overflow:visible;text-align:center;}")
                append("body.xs .katex-display{margin:0.25em 0;white-space:nowrap;}")
                // 0.4.64：混合模式（板书/题干/换我来讲）——文本段落仍按容器宽折行，只有超宽公式撑开宽度
                if (wrapWidthPx > 0f) {
                    val wrapPx = wrapWidthPx.toInt().coerceAtLeast(120)
                    append("body.xs .p,body.xs .h,body.xs .li{max-width:${wrapPx}px;}")
                }
            }
            append("</style></head><body")
            if (scrollX) append(" class=\"xs\"")
            append("><div id=\"content\">")
            append(body)
            append("</div>")
            append("<script src=\"katex.min.js\"></script>")
            append("<script>")
            append("(function(){")
            append("var MARKS=$marksJson;var markActive=0;var markEls=[];var PEN='$pen';var NS='http://www.w3.org/2000/svg';")
            // 0.4.73：高度取「内容矩形 / scrollHeight / body」三者最大值并留余量，避免高公式下缘被裁
            append("function report(){try{var c=document.getElementById('content');if(!c)return;var rc=c.getBoundingClientRect();")
            append("var h=Math.max(rc.height,c.scrollHeight||0,(document.body&&document.body.scrollHeight)||0);")
            append("if(window.LatexBridge&&window.LatexBridge.setHeight){LatexBridge.setHeight(Math.ceil(h)+(markActive>0?7:0)+4);}")
            append("if(window.LatexBridge&&window.LatexBridge.setWidth){LatexBridge.setWidth(Math.ceil(rc.width));}}catch(e){}}")
            // 0.4.73：KaTeX 渲染失败时先按修复版重试，仍失败就转成可读文本（绝不把反斜杠命令原样露出来）
            append("function repairTex(t){var s=t;")
            append("var l=(s.match(/\\\\left(?![a-zA-Z])/g)||[]).length,r=(s.match(/\\\\right(?![a-zA-Z])/g)||[]).length;")
            append("if(l!==r){s=s.replace(/\\\\left\\s*\\.?/g,'').replace(/\\\\right\\s*\\.?/g,'');}")
            append("s=s.replace(/\\\\displaystyle/g,'').replace(/\\\\!/g,'').replace(/\\\\dfrac/g,'\\\\frac');return s;}")
            append("function plainTex(t){var s=t;")
            append("for(var k=0;k<3;k++){s=s.replace(/\\\\[dt]?frac\\s*\\{([^{}]*)\\}\\s*\\{([^{}]*)\\}/g,'($1)/($2)');")
            append("s=s.replace(/\\\\sqrt\\s*\\{([^{}]*)\\}/g,'\\u221a($1)');}")
            append("s=s.replace(/\\\\text\\s*\\{([^{}]*)\\}/g,'$1').replace(/\\\\mathrm\\s*\\{([^{}]*)\\}/g,'$1');")
            append("var m={'\\\\cdot':'\\u00b7','\\\\times':'\\u00d7','\\\\div':'\\u00f7','\\\\pm':'\\u00b1',")
            append("'\\\\int':'\\u222b','\\\\sum':'\\u2211','\\\\infty':'\\u221e','\\\\pi':'\\u03c0','\\\\to':'\\u2192',")
            append("'\\\\rightarrow':'\\u2192','\\\\leftarrow':'\\u2190','\\\\leq':'\\u2264','\\\\geq':'\\u2265','\\\\neq':'\\u2260',")
            append("'\\\\theta':'\\u03b8','\\\\alpha':'\\u03b1','\\\\beta':'\\u03b2','\\\\lim':'lim','\\\\ln':'ln','\\\\log':'log',")
            append("'\\\\sin':'sin','\\\\cos':'cos','\\\\tan':'tan','\\\\arcsin':'arcsin','\\\\arctan':'arctan','\\\\exp':'exp'};")
            append("for(var k2 in m){s=s.split(k2).join(m[k2]);}")
            append("s=s.replace(/\\\\[a-zA-Z]+/g,'').replace(/\\\\[,;: ]/g,' ').replace(/[{}]/g,'');")
            append("return s.replace(/\\s+/g,' ').trim();}")
            append("function drawTex(el,tex,disp){el.innerHTML='';")
            append("try{katex.render(tex,el,{displayMode:disp,throwOnError:false,strict:'ignore',trust:false});}catch(e){el.textContent=plainTex(tex);return;}")
            append("if(el.querySelector&&el.querySelector('.katex-error')){")
            append("var r2=repairTex(tex);")
            append("if(r2&&r2!==tex){el.innerHTML='';")
            append("try{katex.render(r2,el,{displayMode:disp,throwOnError:false,strict:'ignore',trust:false});}catch(e2){}}")
            append("if(el.querySelector('.katex-error')){el.innerHTML='';el.textContent=plainTex(tex);}}}")
            append("function render(){var els=document.querySelectorAll('[data-tex]');")
            append("for(var i=0;i<els.length;i++){var el=els[i];var tex=el.getAttribute('data-tex')||'';")
            append("var disp=el.getAttribute('data-display')==='1';drawTex(el,tex,disp);}report();}")
            append(markScript())
            append("render();layoutMarks();")
            append("if(document.fonts&&document.fonts.ready){document.fonts.ready.then(function(){layoutMarks();report();});}")
            append("setTimeout(function(){layoutMarks();report();},80);setTimeout(function(){layoutMarks();report();},300);")
            append("setTimeout(function(){layoutMarks();report();},700);")
            append("window.addEventListener('resize',function(){layoutMarks();report();});")
            append("})();")
            append("</script></body></html>")
        }
    }

    private fun escapeJs(s: String): String = buildString {
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '<' -> append("\\u003c")
                '>' -> append("\\u003e")
                else -> append(c)
            }
        }
    }

    /** 标记文本匹配用的候选写法：原文、去掉 $/\( 定界符、MathPretty 美化后的等价写法。 */
    internal fun markCandidates(raw: String): List<String> {
        val out = LinkedHashSet<String>()
        val base = raw.trim()
        if (base.isEmpty()) return emptyList()
        out += base
        val un = base.removeSurrounding("$$").removeSurrounding("$")
            .removeSurrounding("\\(", "\\)").removeSurrounding("\\[", "\\]").trim()
        if (un.isNotEmpty()) out += un
        out += MathPretty.pretty(base)
        val strippedText = base.replace(Regex("""\\text\s*\{([^{}]*)\}"""), "$1")
        if (strippedText != base) {
            out += strippedText
            out += MathPretty.pretty(strippedText)
        }
        return out.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private fun buildMarksJson(marks: List<LectureMark>): String {
        if (marks.isEmpty()) return "[]"
        return marks.mapIndexed { idx, m ->
            val cands = markCandidates(m.text).joinToString(",") { "\"${escapeJs(it)}\"" }
            "{\"i\":$idx,\"s\":\"${escapeJs(m.style)}\",\"n\":\"${escapeJs(m.note)}\",\"t\":\"${escapeJs(m.to)}\",\"c\":[$cands]}"
        }.joinToString(",", "[", "]")
    }

    private fun markScript(): String = buildString {
        append("function normChar(c){var code=c.charCodeAt(0);")
        append("if(code<=32)return '';")
        append("if(c==='^'||c==='_'||c==='{'||c==='}'||c==='\\u0024'||c==='\\\\'||c==='~')return '';")
        append("if(c==='（')return '(';if(c==='）')return ')';")
        append("if(c==='，'||c===','||c==='。'||c==='.'||c==='；'||c===';'||c==='：'||c===':'||c==='、')return '';")
        append("if(c==='−'||c==='–'||c==='—'||c==='－')return '-';")
        append("if(c==='→'||c==='⟶'||c==='➝')return '>';if(c==='←')return '<';")
        append("if(c==='≤')return '<';if(c==='≥')return '>';")
        append("if(c==='·'||c==='⋅'||c==='•')return '';")
        append("return c.toLowerCase();}")
        append("function normText(s){var o='';for(var i=0;i<s.length;i++){var n=normChar(s[i]);if(n)o+=n;}return o;}")
        append("function buildIndex(){var root=document.getElementById('content');")
        append("var walker=document.createTreeWalker(root,NodeFilter.SHOW_TEXT,null,false);")
        append("var nodes=[];var raw='';var n;")
        append("while((n=walker.nextNode())){if(!n.nodeValue)continue;var pe=n.parentElement;")
        append("if(pe&&(pe.closest('.mk')||pe.closest('.mknote')||pe.closest('.katex-mathml')||pe.closest('script')||pe.closest('style')))continue;")
        append("nodes.push({node:n,start:raw.length});raw+=n.nodeValue;}")
        append("var norm='';var map=[];")
        append("for(var i=0;i<raw.length;i++){var nc=normChar(raw[i]);if(!nc)continue;norm+=nc.charAt(0);map.push(i);}")
        append("return {nodes:nodes,raw:raw,norm:norm,map:map};}")
        append("function rawPos(idx,pos,isEnd){for(var i=0;i<idx.nodes.length;i++){var nd=idx.nodes[i];")
        append("var len=nd.node.nodeValue.length;if(pos<nd.start+len||(isEnd&&pos<=nd.start+len)){")
        append("return {node:nd.node,offset:Math.max(0,Math.min(len,pos-nd.start))};}}")
        append("var last=idx.nodes[idx.nodes.length-1];if(!last)return null;")
        append("return {node:last.node,offset:last.node.nodeValue.length};}")
        append("function findMark(idx,mark){var cands=mark.c||[];")
        append("for(var ci=0;ci<cands.length;ci++){var needle=normText(cands[ci]);if(!needle)continue;")
        append("var at=idx.norm.indexOf(needle);if(at<0)continue;")
        append("var rs=idx.map[at];var re=idx.map[at+needle.length-1]+1;")
        append("var s=rawPos(idx,rs,false);var e=rawPos(idx,re,true);if(!s||!e)continue;")
        append("try{var range=document.createRange();range.setStart(s.node,s.offset);range.setEnd(e.node,e.offset);")
        append("var rects=range.getClientRects();if(rects&&rects.length)return rects;}catch(err){}}return null;}")
        append("function layoutMarks(){var content=document.getElementById('content');")
        append("if(!content||!MARKS.length)return;")
        append("var old=content.querySelectorAll('.mk,.mknote');")
        append("for(var oi=0;oi<old.length;oi++)old[oi].parentNode.removeChild(old[oi]);")
        append("markEls=[];var idx=buildIndex();var base=content.getBoundingClientRect();")
        append("for(var mi=0;mi<MARKS.length;mi++){var mark=MARKS[mi];var rects=findMark(idx,mark);if(!rects)continue;")
        append("var lines=[];for(var ri=0;ri<rects.length;ri++){var r=rects[ri];if(r.width<1||r.height<1)continue;")
        append("var mg=false;for(var li=0;li<lines.length;li++){if(Math.abs(lines[li].top-r.top)<4){")
        append("lines[li].left=Math.min(lines[li].left,r.left);lines[li].right=Math.max(lines[li].right,r.right);")
        append("lines[li].top=Math.min(lines[li].top,r.top);lines[li].bottom=Math.max(lines[li].bottom,r.bottom);mg=true;break;}}")
        append("if(!mg)lines.push({left:r.left,right:r.right,top:r.top,bottom:r.bottom});}")
        append("var style=mark.s||'wavy';var els=[];var isConn=(style==='line'||style==='arrow');")
        // 0.4.70：连线 / 箭头批注——从 text 所在文字框边缘连到 to 所在文字框边缘（箭头在末段补两撇）
        append("if(isConn){var tr=(mark.t&&mark.t.length)?findMark(idx,{c:[mark.t]}):null;")
        append("if(tr&&tr.length){var fL=lines[0];var fb={left:fL.left-base.left,right:fL.right-base.left,top:fL.top-base.top,bottom:fL.bottom-base.top};")
        append("var t0=tr[0];var tb={left:t0.left-base.left,right:t0.right-base.left,top:t0.top-base.top,bottom:t0.bottom-base.top};")
        append("for(var ti=1;ti<tr.length;ti++){var rq=tr[ti];tb.left=Math.min(tb.left,rq.left-base.left);tb.right=Math.max(tb.right,rq.right-base.left);tb.top=Math.min(tb.top,rq.top-base.top);tb.bottom=Math.max(tb.bottom,rq.bottom-base.top);}")
        append("var fcx=(fb.left+fb.right)/2,fcy=(fb.top+fb.bottom)/2,tcx=(tb.left+tb.right)/2,tcy=(tb.top+tb.bottom)/2;")
        append("var aPt=edgeOf(fb,tcx,tcy),bPt=edgeOf(tb,fcx,fcy);")
        append("var minX=Math.min(aPt.x,bPt.x)-10,minY=Math.min(aPt.y,bPt.y)-10,maxX=Math.max(aPt.x,bPt.x)+10,maxY=Math.max(aPt.y,bPt.y)+10;")
        append("var cr=rng((mark.i||0)*7919+(style==='arrow'?31:29));var sP=connPaths(aPt.x-minX,aPt.y-minY,bPt.x-minX,bPt.y-minY,cr,style==='arrow');")
        append("if(sP){var csvg=mkSvg(minX,minY,maxX-minX,maxY-minY);addPath(csvg,sP.main,PEN,1.8,0.9,false,'main');")
        append("if(sP.head)addPath(csvg,sP.head,PEN,1.7,0.9,false,'echo');")
        append("csvg.setAttribute('data-mi',String(mi));content.appendChild(csvg);els.push(csvg);}}}")
        append("else for(var li2=0;li2<lines.length;li2++){var L=lines[li2];var left=L.left-base.left;var top=L.top-base.top;")
        append("var w=L.right-L.left;var h=L.bottom-L.top;var padX=8,padY=7;")
        append("var svg=mkSvg(left-padX,top-padY,w+padX*2,h+padY*2);")
        append("var x0=padX,x1=padX+w,y0=padY,y1=padY+h;")
        append("var styleSeed={wavy:11,box:23,circle:37,highlight:53,underline:67,double:79}[style]||11;")
        append("var r=rng((mark.i||0)*7919+li2*104729+styleSeed);var sw=1.55+r()*0.45;")
        append("if(style==='wavy'){addPath(svg,wavyPath(x0,x1,y1+2,r),PEN,sw,0.9,false,'main');")
        append("addPath(svg,wavyPath(x0+1,x1-1,y1+3.2,r),PEN,sw*0.6,0.3,false,'echo');}")
        append("else if(style==='underline'){var t1=(r()-0.5)*1.8;")
        append("addPath(svg,underPath(x0,x1,y1+1.5,r,t1),PEN,sw,0.9,false,'main');")
        append("addPath(svg,underPath(x0+1,x1-1,y1+2.4,r,-t1),PEN,sw*0.5,0.25,false,'echo');}")
        append("else if(style==='double'){var t2=(r()-0.5)*1.6;")
        append("addPath(svg,underPath(x0,x1,y1+1.4,r,t2),PEN,sw*0.9,0.9,false,'main');")
        append("addPath(svg,underPath(x0+1,x1-1,y1+4.2,r,-t2),PEN,sw*0.78,0.75,false,'echo');}")
        append("else if(style==='box'){var t3=(r()-0.5)*1.4;var bl=x0-3,bt=y0-1.5,br=x1+3,bb=y1+1.5;")
        append("addPath(svg,boxPath(bl,bt,br,bb,r,t3),PEN,sw,0.9,false,'main');")
        append("addPath(svg,boxPath(bl+0.5,bt+0.6,br-0.4,bb-0.3,r,-t3*0.6),PEN,sw*0.68,0.36,false,'echo');}")
        append("else if(style==='circle'){var cx=(x0+x1)/2,cy=(y0+y1)/2;var rx=(x1-x0)/2+4.5,ry=(y1-y0)/2+3.2;")
        append("addPath(svg,circlePath(cx,cy,rx,ry,r),PEN,sw,0.9,false,'main');")
        append("addPath(svg,circlePath(cx+0.4,cy-0.3,rx+0.8,ry+0.6,r),PEN,sw*0.7,0.48,false,'echo');}")
        append("else if(style==='highlight'){var t4=(r()-0.5)*1.8;")
        append("addPath(svg,highPath(x0,y0,x1,y1,r,t4),PEN,1,0.16,true,'fill1');")
        append("addPath(svg,highPath(x0+1,y0+1,x1-1,y1-0.6,r,-t4),PEN,1,0.11,true,'fill2');}")
        append("else{addPath(svg,wavyPath(x0,x1,y1+2,r),PEN,sw,0.9,false,'main');}")
        append("svg.setAttribute('data-mi',String(mi));content.appendChild(svg);els.push(svg);}")
        append("if(mark.n&&lines.length){var first=lines[0];var note=document.createElement('span');")
        append("note.className='mknote';note.setAttribute('data-mi',String(mi));note.textContent=mark.n;")
        append("var nTop=(first.top-base.top)-15;if(nTop<0)nTop=(first.bottom-base.top)+2;")
        append("note.style.left=Math.max(0,Math.min(Math.max(0,base.width-50),(first.right-base.left)+4))+'px';")
        append("note.style.top=nTop+'px';")
        append("var nr=rng((mark.i||0)*911+lines.length);note.style.transform='rotate('+((nr()*10-6).toFixed(1))+'deg)';")
        append("content.appendChild(note);els.push(note);}")
        append("markEls.push({mi:mi,els:els});}")
        append("applyMarks();report();}")
        append("function applyMarks(){var newly=[];")
        append("for(var i=0;i<markEls.length;i++){var e=markEls[i];var want=e.mi<markActive;")
        append("if(want&&!e.on){newly.push(e);}else if(!want&&e.on){stopMarkAnim(e);}}")
        append("for(var k=0;k<newly.length;k++){startMarkAnim(newly[k],k*260);}}")
        append("window.__xikeSetMarks=function(n){markActive=typeof n==='number'?n:0;")
        append("if(!markEls.length)layoutMarks();else applyMarks();report();};")
        // 0.4.58：逐笔绘制动画——笔尖沿路径走，主笔/复描/第二圈依次落笔，荧光笔从左往右扫
        append("function easeDraw(t){t=Math.max(0,Math.min(1,t));return t<0.5?4*t*t*t:1-Math.pow(-2*t+2,3)/2;}")
        append("function stopMarkAnim(entry){")
        append("if(entry.raf){cancelAnimationFrame(entry.raf);entry.raf=0;}")
        append("if(entry.timers){for(var i=0;i<entry.timers.length;i++)clearTimeout(entry.timers[i]);entry.timers=[];}")
        append("entry.on=false;")
        append("var els=entry.els||[];for(var j=0;j<els.length;j++){var el=els[j];el.classList.remove('on');")
        append("if(el.tagName==='svg'){var tips=el.querySelectorAll('.pentip');for(var t=0;t<tips.length;t++)tips[t].parentNode.removeChild(tips[t]);")
        append("var ps=el.querySelectorAll('path');for(var pi=0;pi<ps.length;pi++){var p=ps[pi];var role=p.getAttribute('data-role')||'main';")
        append("if(role==='fill1'||role==='fill2'){var cp=p.getAttribute('clip-path');if(cp){var cid=cp.replace('url(#','').replace(')','');")
        append("var defs=el.querySelector('defs');if(defs){var cpEl=defs.querySelector('#'+cid);if(cpEl){var r=cpEl.querySelector('rect');if(r)r.setAttribute('width','0');}}}}")
        append("else{if(p.style.strokeDasharray){try{var len=p.getTotalLength();p.style.strokeDashoffset=len+'px';}catch(err){}}}}}}}")
        append("function startMarkAnim(entry,delay){")
        append("stopMarkAnim(entry);entry.on=true;entry.timers=[];")
        append("var svgs=[],notes=[];for(var i=0;i<entry.els.length;i++){var el=entry.els[i];")
        append("if(el.tagName==='svg')svgs.push(el);else notes.push(el);}")
        append("var passes=[];var totalEnd=delay;")
        append("for(var si=0;si<svgs.length;si++){var svg=svgs[si];svg.classList.add('on');")
        append("var tip=document.createElementNS(NS,'circle');tip.setAttribute('class','pentip');tip.setAttribute('r','2.2');")
        append("tip.setAttribute('fill',PEN);tip.setAttribute('stroke','#fff');tip.setAttribute('stroke-width','0.8');tip.setAttribute('opacity','0');")
        append("svg.appendChild(tip);var my=[];var lineStart=delay+si*180;")
        append("var ps=svg.querySelectorAll('path');var mainP=null,echoP=null,fill1=null,fill2=null;")
        append("for(var pi=0;pi<ps.length;pi++){var p=ps[pi];var role=p.getAttribute('data-role')||'main';")
        append("if(role==='main')mainP=p;else if(role==='echo')echoP=p;else if(role==='fill1')fill1=p;else if(role==='fill2')fill2=p;}")
        append("function mkStroke(path,start,dur){var len=0;try{len=path.getTotalLength();}catch(e){len=0;}")
        append("if(len<=0){return null;}path.style.strokeDasharray=len+'px';path.style.strokeDashoffset=len+'px';")
        append("return {kind:'stroke',path:path,tip:tip,len:len,start:start,dur:dur,svg:svg};}")
        append("function mkFill(path,start,dur,idx){var bb={x:0,y:0,width:1,height:1};try{bb=path.getBBox();}catch(e){}")
        append("var id='mkclip'+entry.mi+'_'+si+'_'+idx;var defs=svg.querySelector('defs');if(!defs){defs=document.createElementNS(NS,'defs');svg.insertBefore(defs,svg.firstChild);}")
        append("var cp=document.createElementNS(NS,'clipPath');cp.setAttribute('id',id);")
        append("var rect=document.createElementNS(NS,'rect');rect.setAttribute('x',bb.x);rect.setAttribute('y',bb.y-2);")
        append("rect.setAttribute('height',bb.height+4);rect.setAttribute('width','0');cp.appendChild(rect);defs.appendChild(cp);")
        append("path.setAttribute('clip-path','url(#'+id+')');")
        append("return {kind:'fill',path:path,rect:rect,tip:tip,bb:bb,start:start,dur:dur,svg:svg};}")
        append("if(fill1){var fw=0;try{fw=fill1.getBBox().width;}catch(e){}var fd=Math.max(480,Math.min(1400,fw*4.0));")
        append("my.push(mkFill(fill1,lineStart,fd,1));")
        append("if(fill2){var f2d=Math.max(380,Math.min(960,fd*0.62));my.push(mkFill(fill2,lineStart+fd*0.46,f2d,2));}}")
        append("else{var mainDur=0;if(mainP){var ml=0;try{ml=mainP.getTotalLength();}catch(e){}mainDur=Math.max(520,Math.min(1900,ml*1.95));")
        append("var m=mkStroke(mainP,lineStart,mainDur);if(m){my.push(m);}}")
        append("if(echoP){var el=0;try{el=echoP.getTotalLength();}catch(e){}if(el>0){var ed=Math.max(380,Math.min(1100,el*0.95));")
        append("var es=lineStart+(mainDur>0?mainDur*0.58:0);var e2=mkStroke(echoP,es,ed);if(e2)my.push(e2);}}}")
        append("for(var q=0;q<my.length;q++){passes.push(my[q]);var eEnd=my[q].start+my[q].dur;if(eEnd>totalEnd)totalEnd=eEnd;}}")
        append("var started=performance.now();")
        append("function frame(now){var elapsed=now-started;var allDone=true;")
        append("for(var i=0;i<svgs.length;i++){var svg=svgs[i];var tip=svg.querySelector('.pentip');var activeTip=null;}")
        append("for(var pi2=0;pi2<passes.length;pi2++){var psg=passes[pi2];var local=(elapsed-psg.start)/psg.dur;")
        append("if(local<0){allDone=false;continue;}if(local<1)allDone=false;var t=easeDraw(local);")
        append("if(psg.kind==='fill'){psg.rect.setAttribute('width',(psg.bb.width*t).toFixed(2));")
        append("if(local>0&&local<1){activeTip=psg;}}")
        append("else{psg.path.style.strokeDashoffset=(psg.len*(1-t)).toFixed(2)+'px';if(local>0&&local<1){activeTip=psg;}}}")
        append("for(var si2=0;si2<svgs.length;si2++){var sv=svgs[si2];var tp=sv.querySelector('.pentip');if(!tp)continue;")
        append("var hit=null;for(var ai=0;ai<passes.length;ai++){var ap=passes[ai];if(ap.svg!==sv)continue;")
        append("var al=(elapsed-ap.start)/ap.dur;if(al>0&&al<1){hit=ap;}}")
        append("if(hit){var tt=easeDraw((elapsed-hit.start)/hit.dur);var hx=0,hy=0;")
        append("if(hit.kind==='fill'){hx=hit.bb.x+hit.bb.width*tt;hy=hit.bb.y+hit.bb.height/2;}else{try{var pt=hit.path.getPointAtLength(hit.len*tt);hx=pt.x;hy=pt.y;}catch(e){}}")
        append("tp.setAttribute('cx',hx.toFixed(1));tp.setAttribute('cy',hy.toFixed(1));tp.setAttribute('opacity','0.95');}")
        append("else{tp.setAttribute('opacity','0');}}")
        append("if(allDone){for(var di=0;di<passes.length;di++){var dp=passes[di];if(dp.kind==='fill')dp.rect.setAttribute('width',dp.bb.width.toFixed(2));else dp.path.style.strokeDashoffset='0px';}")
        append("for(var ti=0;ti<svgs.length;ti++){var tps=svgs[ti].querySelector('.pentip');if(tps)tps.setAttribute('opacity','0');}")
        append("entry.raf=0;return;}entry.raf=requestAnimationFrame(frame);}")
        append("for(var ni=0;ni<notes.length;ni++){(function(noteEl){")
        append("var tid=setTimeout(function(){noteEl.classList.add('on');},Math.max(240,totalEnd-delay+180));")
        append("entry.timers.push(tid);})(notes[ni]);}")
        append("entry.raf=requestAnimationFrame(frame);}")
        // 0.4.54：手绘笔迹工具——确定性伪随机抖动 + SVG 路径
        append("function rng(seed){var s=(seed|0)||1;return function(){s=(s*1664525+1013904223)|0;return ((s>>>0)/4294967296);};}")
        // 0.4.70：连线/箭头几何——文字框边缘交点 + 带轻微弧度的连线与箭头两撇
        append("function edgeOf(b,tx,ty){var cx=(b.left+b.right)/2,cy=(b.top+b.bottom)/2;var dx=tx-cx,dy=ty-cy;")
        append("if(Math.abs(dx)<0.01&&Math.abs(dy)<0.01)return {x:cx,y:cy};")
        append("var hw=(b.right-b.left)/2,hh=(b.bottom-b.top)/2;var ex=Math.abs(dx)>0.01?hw/Math.abs(dx):1e9;var ey=Math.abs(dy)>0.01?hh/Math.abs(dy):1e9;")
        append("var t=Math.min(ex,ey);return {x:cx+dx*t,y:cy+dy*t};}")
        append("function connPaths(x1,y1,x2,y2,r,arrow){var dx=x2-x1,dy=y2-y1,len=Math.sqrt(dx*dx+dy*dy);if(len<1)return null;")
        append("var nx=-dy/len,ny=dx/len;var bend=(r()-0.5)*Math.min(len,30)*0.10;var cx=(x1+x2)/2+nx*bend,cy=(y1+y2)/2+ny*bend;")
        append("var main='M'+x1.toFixed(1)+' '+y1.toFixed(1)+' Q'+cx.toFixed(1)+' '+cy.toFixed(1)+' '+x2.toFixed(1)+' '+y2.toFixed(1);var head='';")
        append("if(arrow){var ang=Math.atan2(y2-cy,x2-cx);var hl=8.4,w=0.52;")
        append("var ax=x2-hl*Math.cos(ang-w),ay=y2-hl*Math.sin(ang-w);var bx2=x2-hl*Math.cos(ang+w),by2=y2-hl*Math.sin(ang+w);")
        append("head='M'+ax.toFixed(1)+' '+ay.toFixed(1)+' L'+x2.toFixed(1)+' '+y2.toFixed(1)+' L'+bx2.toFixed(1)+' '+by2.toFixed(1);}")
        append("return {main:main,head:head};}")
        append("function mkSvg(x,y,w,h){var s=document.createElementNS(NS,'svg');s.setAttribute('class','mk');")
        append("s.style.left=x+'px';s.style.top=y+'px';s.style.width=w+'px';s.style.height=h+'px';return s;}")
        append("function addPath(svg,d,stroke,sw,op,fill,role){var p=document.createElementNS(NS,'path');p.setAttribute('d',d);")
        append("if(role)p.setAttribute('data-role',role);")
        append("if(fill){p.setAttribute('fill',PEN);p.setAttribute('fill-opacity',String(op));}")
        append("else{p.setAttribute('fill','none');p.setAttribute('stroke',stroke||PEN);p.setAttribute('stroke-width',String(sw||1.7));")
        append("p.setAttribute('stroke-linecap','round');p.setAttribute('stroke-linejoin','round');p.setAttribute('opacity',String(op==null?1:op));}")
        append("svg.appendChild(p);return p;}")
        append("function segWobble(parts,x1,y1,x2,y2,r,amp){var dx=x2-x1,dy=y2-y1;var len=Math.sqrt(dx*dx+dy*dy);")
        append("if(len<0.5){parts.push('L'+x2.toFixed(1)+' '+y2.toFixed(1));return;}")
        append("var nx=-dy/len,ny=dx/len;var n=Math.max(2,Math.round(len/9));")
        append("for(var i=1;i<=n;i++){var t=i/n;var j=i===n?0:(r()-0.5)*2*amp;")
        append("parts.push('L'+(x1+dx*t+nx*j).toFixed(1)+' '+(y1+dy*t+ny*j).toFixed(1));}}")
        append("function wavyPath(x0,x1,y,r){var p=[];var amp=1.9+r()*0.8;var up=r()<0.5;var drift=0;")
        append("var sx=x0-(1+r()*1.5);p.push('M'+sx.toFixed(1)+' '+y.toFixed(1));var x=sx;")
        append("while(x<x1+1){var seg=4.5+r()*4;var nx=Math.min(x+seg,x1+2);var cp=(x+nx)/2;")
        append("drift=(drift*0.5+(r()-0.5)*1.1);var cy=y+drift+(up?-amp*(0.6+r()*0.8):amp*(0.6+r()*0.8));")
        append("p.push('Q'+cp.toFixed(1)+' '+cy.toFixed(1)+' '+nx.toFixed(1)+' '+(y+drift*0.4).toFixed(1));")
        append("x=nx;up=!up;}return p.join(' ');}")
        append("function underPath(x0,x1,y,r,tilt){var p=[];var sx=x0-(1+r()*1.5);var ex=x1+(1+r()*2);")
        append("p.push('M'+sx.toFixed(1)+' '+(y-tilt*0.5).toFixed(1));var x=sx;")
        append("while(x<ex){var nx=Math.min(x+7+r()*6,ex);var t=(x-x0)/Math.max(1,x1-x0);")
        append("p.push('L'+nx.toFixed(1)+' '+(y+tilt*(t-0.5)+(r()-0.5)*0.9).toFixed(1));x=nx;}return p.join(' ');}")
        append("function boxPath(l,t,r,b,rand,tilt){var p=[];var amp=1.2;")
        append("p.push('M'+(l-1.2).toFixed(1)+' '+(t+1.5-tilt*0.5).toFixed(1));")
        append("segWobble(p,l,t-tilt*0.5,r,t+tilt*0.5,rand,amp);")
        append("p.push('L'+(r+1.2+rand()*1.3).toFixed(1)+' '+(t+1.8+tilt*0.5).toFixed(1));")
        append("segWobble(p,r,t+tilt*0.5,r,b-tilt*0.5,rand,amp);")
        append("p.push('L'+(r-1-rand()*1.3).toFixed(1)+' '+(b+1.4-tilt*0.5).toFixed(1));")
        append("segWobble(p,r,b-tilt*0.5,l,b+tilt*0.5,rand,amp);")
        append("p.push('L'+(l-1.4).toFixed(1)+' '+(b-1+tilt*0.5).toFixed(1));")
        append("segWobble(p,l,b+tilt*0.5,l,t-0.8,rand,amp);return p.join(' ');}")
        append("function circlePath(cx,cy,rx,ry,rand){var p=[];var a0=-0.45+rand()*0.45;")
        append("var sweep=Math.PI*2*(1.05+rand()*0.06);var steps=36;var rot=(rand()-0.5)*0.12;")
        append("var cr=Math.cos(rot),sr=Math.sin(rot);")
        append("for(var i=0;i<=steps;i++){var f=i/steps;var a=a0+sweep*f;var wob=1+(rand()-0.5)*0.07;")
        append("var ex=Math.cos(a)*rx*wob;var ey=Math.sin(a)*ry*wob;")
        append("var px=cx+ex*cr-ey*sr+(rand()-0.5)*0.6;var py=cy+ex*sr+ey*cr+(rand()-0.5)*0.6;")
        append("p.push((i===0?'M':'L')+px.toFixed(1)+' '+py.toFixed(1));}return p.join(' ');}")
        append("function highPath(l,t,r,b,rand,tilt){var p=[];var l2=l-2.5,r2=r+2.5;")
        append("var t2=t+0.8-tilt*0.5,b2=b-0.3+tilt*0.5;function j(){return (rand()-0.5)*1.6;}")
        append("p.push('M'+(l2+j()).toFixed(1)+' '+t2.toFixed(1));")
        append("p.push('L'+(r2+j()).toFixed(1)+' '+(t2+tilt).toFixed(1));")
        append("p.push('L'+(r2+j()).toFixed(1)+' '+(b2+tilt).toFixed(1));")
        append("p.push('L'+(l2+j()).toFixed(1)+' '+b2.toFixed(1));p.push('Z');return p.join(' ');}")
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
                var closeIdx = -1
                while (j < lines.size) {
                    val l = lines[j]
                    val idx = l.indexOf(closeTag)
                    if (idx >= 0) {
                        closed = true
                        closeIdx = idx
                        break
                    } else {
                        j++
                    }
                }
                if (closed) {
                    for (k in (i + 1) until j) sb.append('\n').append(lines[k])
                    sb.append('\n').append(lines[j].substring(0, closeIdx))
                    appendDisplay(out, sb.toString().trim())
                    i = j + 1
                } else {
                    // 0.4.64：模型漏写闭合 $$ 时只把首行剩余内容当公式，后续行继续按正文解析，
                    // 不再把整段讲解吞进一个渲染失败的公式块
                    if (firstRest.isNotBlank()) appendDisplay(out, firstRest.trim())
                    i++
                }
                continue
            }

            // 0.4.70：Markdown 表格——| 表头 | … | + | --- | --- | 分隔行 + 数据行，渲染为真实表格
            if (trimmed.startsWith("|") && i + 1 < lines.size && isTableSeparator(lines[i + 1].trim())) {
                val headerCells = splitTableRow(trimmed)
                val bodyRows = ArrayList<List<String>>()
                var j = i + 2
                while (j < lines.size && lines[j].trim().startsWith("|")) {
                    bodyRows += splitTableRow(lines[j].trim())
                    j++
                }
                if (headerCells.isNotEmpty()) {
                    out.append("<table class=\"tbl\"><thead><tr>")
                    headerCells.forEach { out.append("<th>").append(inlineHtml(it)).append("</th>") }
                    out.append("</tr></thead><tbody>")
                    bodyRows.forEach { row ->
                        out.append("<tr>")
                        row.forEach { cell -> out.append("<td>").append(inlineHtml(cell)).append("</td>") }
                        out.append("</tr>")
                    }
                    out.append("</tbody></table>")
                }
                i = j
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

    /** 0.4.70：Markdown 表格分隔行（| --- | :---: | ---: |，至少含一个 - 与一个 |） */
    internal fun isTableSeparator(line: String): Boolean {
        if (line.isEmpty() || !line.contains('-') || !line.contains('|')) return false
        return line.all { it == '|' || it == '-' || it == ':' || it == ' ' }
    }

    /** 0.4.70：拆一行 Markdown 表格单元格 */
    internal fun splitTableRow(line: String): List<String> {
        val s = line.trim().trim('|')
        return s.split('|').map { it.trim() }
    }

    private fun appendDisplay(out: StringBuilder, tex: String) {
        val fixed = repairTex(tex)
        if (fixed.isEmpty()) return
        out.append("<div class=\"display\" data-display=\"1\" data-tex=\"")
            .append(escapeAttr(fixed)).append("\"></div>")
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
                    // 0.4.65：显式定界里是纯中文/标点（如 $当x=2$时）时按普通文本输出，
                    // 否则 KaTeX 报 Unknown character 渲染成红码；含 \text{中文} 的仍走公式
                    if (tex.isNotEmpty() && (!hasPlainCjk(tex) || tex.contains("\\text"))) {
                        flushPlain()
                        out.append("<span class=\"im\" data-tex=\"").append(escapeAttr(repairTex(tex))).append("\"></span>")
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
                    if (tex.isNotEmpty() && (!hasPlainCjk(tex) || tex.contains("\\text"))) {
                        flushPlain()
                        out.append("<span class=\"im\" data-tex=\"").append(escapeAttr(repairTex(tex))).append("\"></span>")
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
        for (span in findMathSpans(text)) {
            val raw = text.substring(span)
            val core = raw.trim().trimEnd { it in ".,;:!" }
            if (!looksLikeMath(core)) continue
            val lead = raw.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            val start = span.first + lead
            val end = start + core.length
            if (start > last) sb.append(escapeHtml(text.substring(last, start)))
            sb.append("<span class=\"im\" data-tex=\"").append(escapeAttr(repairTex(core))).append("\"></span>")
            last = end
        }
        if (last < text.length) sb.append(escapeHtml(text.substring(last)))
        return sb.toString()
    }

    /** 把模型给出的纯 LaTeX 核心公式包成块级公式；若看起来是 Markdown/整段板书则原样返回。 */
    fun formulaMarkdown(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val unwrapped = trimmed
            .removeSurrounding("$$")
            .removeSurrounding("$")
            .removeSurrounding("\\(", "\\)")
            .removeSurrounding("\\[", "\\]")
            .trim()
        if (unwrapped.isEmpty()) return trimmed
        val hasMarkdownBlock = unwrapped.contains("**") ||
            Regex("""(^|\n)\s*(?:[-*•]|#{1,3})\s""").containsMatchIn(unwrapped)
        if (hasMarkdownBlock) return trimmed
        val cjk = Regex("""[\u4e00-\u9fff]""")
        val hasCjk = cjk.containsMatchIn(unwrapped)
        val hasTexCommand = unwrapped.contains('\\')
        val pureMath = hasTexCommand || (!hasCjk && unwrapped.length <= 100 && Regex("""[=^_]""").containsMatchIn(unwrapped))
        if (!pureMath) return trimmed
        // 公式里若出现中文但没有任何 \text{...} 包裹，KaTeX 仍可能报错；直接按行内文本+公式渲染
        if (hasCjk && !Regex("""\\text\s*\{""").containsMatchIn(unwrapped)) return trimmed
        return "$$\n$unwrapped\n$$"
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun escapeAttr(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("\n", "&#10;").replace("\r", "")
}
