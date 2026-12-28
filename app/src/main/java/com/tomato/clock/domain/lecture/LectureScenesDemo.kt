package com.tomato.clock.domain.lecture

/**
 * 0.4.0 新增两节内置示例课，用来离线验收「动态几何 / 3D 立体」两条新链路：
 * - [midline]：三角形中位线，讲到哪就把辅助线画到哪（延长、全等、平行四边形）
 * - [dihedral]：直三棱柱里的二面角，可以拖动旋转、逐面高亮
 */
object LectureScenesDemo {

    const val MIDLINE_TITLE = "三角形的中位线"
    const val DIHEDRAL_TITLE = "直三棱柱中的二面角"

    // ------------------------------------------------------------------
    // 一、平面几何：中位线（讲到哪画到哪）
    // ------------------------------------------------------------------

    fun midline(now: Long = 0L): LectureLesson {
        val scene = LectureScene(
            dim = 2,
            points = listOf(
                ScenePoint("A", 0.0, 4.0, label = "A"),
                ScenePoint("B", -4.0, 0.0, label = "B"),
                ScenePoint("C", 4.0, 0.0, label = "C")
            ),
            lines = listOf(
                SceneLine("AB", "A", "B"),
                SceneLine("BC", "B", "C"),
                SceneLine("CA", "C", "A")
            )
        )
        val steps = normalize(listOf(
            LectureStep(
                title = "读题：看清三角形",
                narration = "先把图看清楚。三角形 ABC 的三个顶点都标出来了，底边 BC 长八。题目说 D、E 分别是两条边的中点，让我们求中位线 DE 的长。",
                board = md(
                    """
                    ## 第一步：读题标条件

                    - 三角形 §ABC§，§BC=8§
                    - §D§ 是 §AB§ 的中点，§E§ 是 §AC§ 的中点
                    - 所求：中位线 §DE§ 的长度

                    > 遇到中点、中位线，第一反应是「定理」和「构造全等」。
                    """
                ),
                formula = "D\\in AB,\\ E\\in AC,\\ BC=8",
                cues = listOf(
                    LectureCue(
                        say = "先把图看清楚，这是三角形 ABC，三个顶点都在图上。",
                        focus = listOf("A", "B", "C")
                    ),
                    LectureCue(
                        say = "底边 BC 的长是八，先记住这个数。",
                        focus = listOf("BC")
                    ),
                    LectureCue(
                        say = "题目又说 D 和 E 分别是两条边的中点，要求中位线 DE 的长。",
                        focus = listOf("D", "E")
                    )
                ),
                estimatedSeconds = 20,
                keyPoint = "已知两边中点与底边 BC=8，求中位线 DE"
            ),
            LectureStep(
                title = "标出两个中点",
                narration = "先取 AB 的中点 D，再取 AC 的中点 E。取完中点，把 D 和 E 连起来，这条线段就叫中位线。它到底多长，我们现在还不知道。",
                board = md(
                    """
                    ## 第二步：作中点，连中位线

                    - §D§：§AB§ 的中点
                    - §E§：§AC§ 的中点
                    - 连接 §DE§，得到中位线

                    **观察**：§DE§ 看起来平行于 §BC§，长度也差不多是一半。
                    """
                ),
                formula = "DE\\parallel BC?",
                cues = listOf(
                    LectureCue(
                        say = "先取 AB 的中点 D。",
                        ops = listOf(
                            SceneOp(op = "midpoint", id = "D", of = listOf("A", "B")),
                            SceneOp(op = "segment", id = "AD", from = "A", to = "D"),
                            SceneOp(op = "segment", id = "DB", from = "D", to = "B")
                        ),
                        focus = listOf("D")
                    ),
                    LectureCue(
                        say = "再取 AC 的中点 E，同样把两条边补齐。",
                        ops = listOf(
                            SceneOp(op = "midpoint", id = "E", of = listOf("A", "C")),
                            SceneOp(op = "segment", id = "AE", from = "A", to = "E"),
                            SceneOp(op = "segment", id = "EC", from = "E", to = "C")
                        ),
                        focus = listOf("E")
                    ),
                    LectureCue(
                        say = "把 D 和 E 连起来，这条线段就是中位线。",
                        ops = listOf(SceneOp(op = "segment", id = "DE", from = "D", to = "E")),
                        focus = listOf("DE")
                    )
                ),
                estimatedSeconds = 26,
                keyPoint = "取中点 D、E，连接得到中位线 DE"
            ),
            LectureStep(
                title = "构造辅助线：延长一倍",
                narration = "要证明它等于底边的一半，我们延长 DE 到 F，让 EF 等于 DE，再连接 CF。这样就把一条边搬到了别处，出现了两个三角形。",
                board = md(
                    """
                    ## 第三步：构造辅助线

                    - 延长 §DE§ 到 §F§，使 §EF=DE§
                    - 连接 §CF§
                    - 得到 §\triangle ADE§ 与 §\triangle CEF§

                    > 遇到中点，常用「倍长中线」构造全等。
                    """
                ),
                formula = "EF=DE,\\quad CF",
                cues = listOf(
                    LectureCue(
                        say = "我们延长 DE 到 F，让 EF 等于 DE。",
                        ops = listOf(
                            SceneOp(op = "extend", id = "F", of = listOf("D", "E")),
                            SceneOp(op = "segment", id = "EF", from = "E", to = "F", style = "dashed")
                        ),
                        focus = listOf("F", "EF")
                    ),
                    LectureCue(
                        say = "再连接 CF，图上就多出一条虚线。",
                        ops = listOf(SceneOp(op = "segment", id = "CF", from = "C", to = "F", style = "dashed")),
                        focus = listOf("CF")
                    ),
                    LectureCue(
                        say = "现在出现了两个三角形，一个是 ADE，一个是 CEF。",
                        ops = listOf(
                            SceneOp(op = "polygon", id = "t1", ids = listOf("A", "D", "E")),
                            SceneOp(op = "polygon", id = "t2", ids = listOf("C", "E", "F"))
                        ),
                        focus = listOf("t1", "t2")
                    )
                ),
                estimatedSeconds = 28,
                keyPoint = "倍长 DE 到 F，连接 CF 构造全等"
            ),
            LectureStep(
                title = "证全等，得平行四边形",
                narration = "因为对顶角相等，AE 等于 CE，又 EF 等于 DE，所以这两个三角形全等。于是 CF 平行且等于 AD，而 AD 又等于 DB，所以四边形 DBCF 是平行四边形。",
                board = md(
                    """
                    ## 第四步：全等 → 平行四边形

                    - §\angle AED=\angle CEF§（对顶角）
                    - §AE=CE§（§E§ 是中点），§DE=EF§（作图）
                    - 所以 §\triangle ADE\cong\triangle CEF§

                    $$
                    CF\parallel AD,\quad CF=AD=DB
                    $$

                    四边形 §DBCF§ 是平行四边形，故 §DF\parallel BC§。
                    """
                ),
                formula = "\\triangle ADE\\cong\\triangle CEF",
                cues = listOf(
                    LectureCue(
                        say = "先看这两个三角形，它们在对顶角上相遇，这时候对顶角是相等的。",
                        ops = listOf(
                            SceneOp(op = "angle", id = "angE", vertex = "E", of = listOf("A", "F"), label = "对顶角")
                        ),
                        focus = listOf("angE", "t1", "t2")
                    ),
                    LectureCue(
                        say = "AE 等于 CE，因为 E 是中点；EF 又等于 DE，是我们刚才作出来的。",
                        focus = listOf("AE", "EC", "DE", "EF")
                    ),
                    LectureCue(
                        say = "所以这两个三角形全等，于是 CF 平行且等于 AD。",
                        focus = listOf("CF", "AD")
                    ),
                    LectureCue(
                        say = "而 D 是 AB 的中点，AD 等于 DB，所以四边形 DBCF 是平行四边形。",
                        ops = listOf(
                            SceneOp(op = "polygon", id = "pDBCF", ids = listOf("D", "B", "C", "F")),
                            SceneOp(op = "segment", id = "DF", from = "D", to = "F", style = "dashed")
                        ),
                        focus = listOf("pDBCF", "DF")
                    )
                ),
                estimatedSeconds = 32,
                keyPoint = "△ADE≌△CEF，四边形 DBCF 是平行四边形"
            ),
            LectureStep(
                title = "收束：中位线定理",
                narration = "平行四边形对边相等，所以 DF 等于 BC，等于八。而 DE 只有 DF 的一半，也就是四。这就是中位线定理：中位线平行于第三边，并且等于它的一半。",
                board = md(
                    """
                    ## 第五步：中位线定理

                    $$
                    DE=\frac{1}{2}DF=\frac{1}{2}BC=4
                    $$

                    **中位线定理**：三角形的中位线平行于第三边，且等于第三边的一半。

                    **本题答案**：§DE=4§
                    """
                ),
                formula = "DE=\\frac{1}{2}BC=4",
                cues = listOf(
                    LectureCue(
                        say = "平行四边形的对边相等，所以 DF 等于 BC，也就是八。",
                        focus = listOf("DF", "BC")
                    ),
                    LectureCue(
                        say = "而 DE 只有 DF 的一半，所以 DE 等于四。",
                        focus = listOf("DE")
                    ),
                    LectureCue(
                        say = "总结一句：中位线平行于第三边，并且等于第三边的一半。",
                        focus = listOf("DE", "BC")
                    )
                ),
                estimatedSeconds = 24,
                keyPoint = "中位线平行于第三边且等于其一半，答案 DE=4"
            )
        ))
        return LectureLesson(
            title = MIDLINE_TITLE,
            subject = "初中数学",
            originalText = "在△ABC中，BC=8，D、E分别是AB、AC的中点，求DE的长。",
            problem = LectureProblem(
                title = MIDLINE_TITLE,
                subject = "初中数学",
                normalizedText = "在△ABC中，BC=8，D、E分别是AB、AC的中点，求中位线DE的长。",
                knowledgePoints = listOf("三角形中位线定理", "倍长中线构造全等", "平行四边形的判定"),
                answer = "DE = 4",
                keyMethod = "倍长中位线构造全等三角形，再用平行四边形对边相等得出中位线等于底边的一半。",
                difficulty = "中等"
            ),
            sources = emptyList(),
            outline = steps.map { LectureOutlineItem(it.title, it.estimatedSeconds) },
            steps = steps,
            retrievalNote = "示例课 · 本地教案，无需联网",
            createdAt = now,
            demo = true,
            scene = scene
        )
    }

    // ------------------------------------------------------------------
    // 二、立体几何：直三棱柱二面角（可拖动旋转）
    // ------------------------------------------------------------------

    fun dihedral(now: Long = 0L): LectureLesson {
        val scene = LectureScene(
            dim = 3,
            points = listOf(
                ScenePoint("C", 0.0, 0.0, 0.0, "C"),
                ScenePoint("A", 2.0, 0.0, 0.0, "A"),
                ScenePoint("B", 0.0, 2.0, 0.0, "B"),
                ScenePoint("C1", 0.0, 0.0, 2.0, "C₁"),
                ScenePoint("A1", 2.0, 0.0, 2.0, "A₁"),
                ScenePoint("B1", 0.0, 2.0, 2.0, "B₁")
            ),
            lines = listOf(
                SceneLine("CA", "C", "A"),
                SceneLine("CB", "C", "B"),
                SceneLine("AB", "A", "B"),
                SceneLine("C1A1", "C1", "A1"),
                SceneLine("C1B1", "C1", "B1"),
                SceneLine("A1B1", "A1", "B1"),
                SceneLine("CC1", "C", "C1"),
                SceneLine("AA1", "A", "A1"),
                SceneLine("BB1", "B", "B1")
            )
        )
        val steps = normalize(listOf(
            LectureStep(
                title = "读题：先把立体图画出来",
                narration = "直三棱柱的意思是侧棱垂直于底面。这里 AC 垂直于 BC，两条直角边都是二，侧棱也是二。要求的是二面角 A1 杠 BC 杠 A 的大小，你可以拖动图形，从不同角度观察。",
                board = md(
                    """
                    ## 第一步：读题标条件

                    - 直三棱柱 §ABC\text{-}A_1B_1C_1§，侧棱垂直底面
                    - §AC\perp BC§，§AC=BC=2§，§AA_1=2§
                    - 所求：二面角 §A_1\text{-}BC\text{-}A§

                    > 拖动画布可以旋转视角，看清「棱」与「面」的位置关系。
                    """
                ),
                formula = "AC\\perp BC,\\ AC=BC=AA_1=2",
                cues = listOf(
                    LectureCue(say = "这是一个直三棱柱，侧棱垂直于底面。", focus = listOf("CC1", "AA1", "BB1")),
                    LectureCue(say = "底面 AC 垂直于 BC，两条直角边都是二。", focus = listOf("CA", "CB")),
                    LectureCue(say = "侧棱也是二，接下来要求二面角 A 一杠 BC 杠 A。", focus = listOf("BC", "A1", "B1", "C1"))
                ),
                estimatedSeconds = 22,
                keyPoint = "直三棱柱 + 底面直角，求二面角 A₁-BC-A"
            ),
            LectureStep(
                title = "找棱：二面角的棱是 BC",
                narration = "二面角的两条边都从棱 BC 出发，所以先把这个棱找出来。它同时在底面 ABC 和侧面 A1BC 里。",
                board = md(
                    """
                    ## 第二步：认清棱与两个半平面

                    - 棱：§BC§
                    - 半平面一：底面 §ABC§
                    - 半平面二：侧面 §A_1BC§

                    > 二面角 = 过棱上一点，在两个半平面内分别作棱的垂线，两垂线的夹角。
                    """
                ),
                formula = "\\text{棱}=BC",
                cues = listOf(
                    LectureCue(say = "二面角的两条边都从棱 BC 出发，先把它找出来。", focus = listOf("BC")),
                    LectureCue(say = "这条棱既在底面 ABC 里，也在侧面 A 一 BC 里。", focus = listOf("BC", "CA", "CB", "A1")),
                    LectureCue(
                        say = "我们把这个侧面用半透明颜色铺出来，看得更清楚。",
                        ops = listOf(SceneOp(op = "polygon", id = "faceA1BC", ids = listOf("A1", "B", "C"))),
                        focus = listOf("faceA1BC")
                    )
                ),
                estimatedSeconds = 26,
                keyPoint = "棱 BC，半平面 ABC 与 A₁BC"
            ),
            LectureStep(
                title = "作平面角：∠A₁CA",
                narration = "在底面里，AC 垂直于 BC；在侧面里，因为 AA1 垂直底面，A1C 也垂直于 BC。所以角 A1CA 就是二面角的平面角。",
                board = md(
                    """
                    ## 第三步：找到平面角

                    - 底面内：§AC\perp BC§
                    - 侧面内：§AA_1\perp§ 底面 §\Rightarrow A_1C\perp BC§
                    - 所以平面角为 §\angle A_1CA§

                    > 三垂线定理：斜线在平面内的射影垂直于棱，则斜线垂直于棱。
                    """
                ),
                formula = "\\angle A_1CA",
                cues = listOf(
                    LectureCue(say = "在底面里，AC 垂直于 BC，这是题目给的。", focus = listOf("CA", "CB")),
                    LectureCue(say = "在侧面里，因为侧棱垂直底面，A 一 C 也垂直于 BC。", focus = listOf("AA1", "A1")),
                    LectureCue(
                        say = "所以角 A 一 C A 就是二面角的平面角。",
                        ops = listOf(SceneOp(op = "segment", id = "A1C", from = "A1", to = "C", style = "dashed")),
                        focus = listOf("A1C", "A1", "C", "A")
                    )
                ),
                estimatedSeconds = 28,
                keyPoint = "平面角就是 ∠A₁CA"
            ),
            LectureStep(
                title = "计算：45 度",
                narration = "把注意力放到直角三角形 A1AC 上。AC 等于二，AA1 也等于二，所以它是等腰直角三角形，正切值等于一，角 A1CA 就是四十五度。",
                board = md(
                    """
                    ## 第四步：算出角度

                    在 §\mathrm{Rt}\triangle A_1AC§ 中：

                    $$
                    \tan\angle A_1CA=\frac{AA_1}{AC}=\frac{2}{2}=1
                    $$

                    $$
                    \therefore \angle A_1CA=45^\circ
                    $$

                    **二面角 §A_1\text{-}BC\text{-}A§ 的大小为 §45^\circ§。**
                    """
                ),
                formula = "\\tan\\angle A_1CA=1\\Rightarrow 45^\\circ",
                cues = listOf(
                    LectureCue(say = "把注意力放到直角三角形 A 一 A C 上。", focus = listOf("A1", "A", "C")),
                    LectureCue(say = "AC 等于二，AA 一也等于二，它是等腰直角三角形。", focus = listOf("CA", "AA1")),
                    LectureCue(say = "所以正切值等于一，二面角就是四十五度。", focus = listOf("A1C", "faceA1BC"))
                ),
                estimatedSeconds = 24,
                keyPoint = "tan∠A₁CA=1，二面角为 45°"
            )
        ))
        return LectureLesson(
            title = DIHEDRAL_TITLE,
            subject = "高中数学",
            originalText = "直三棱柱ABC-A₁B₁C₁中，AC⊥BC，AC=BC=AA₁=2，求二面角A₁-BC-A的大小。",
            problem = LectureProblem(
                title = DIHEDRAL_TITLE,
                subject = "高中数学",
                normalizedText = "直三棱柱 ABC-A₁B₁C₁ 中，AC⊥BC，AC=BC=AA₁=2，求二面角 A₁-BC-A 的大小。",
                knowledgePoints = listOf("直棱柱的性质", "二面角的平面角", "三垂线定理"),
                answer = "二面角 A₁-BC-A = 45°",
                keyMethod = "找棱 BC，在两个半平面内分别作 BC 的垂线，得到平面角 ∠A₁CA，再在直角三角形中求正切。",
                difficulty = "中等"
            ),
            sources = emptyList(),
            outline = steps.map { LectureOutlineItem(it.title, it.estimatedSeconds) },
            steps = steps,
            retrievalNote = "示例课 · 本地教案，无需联网",
            createdAt = now,
            demo = true,
            scene = scene
        )
    }

    /** 朗读稿就是各句台词连起来：保证字幕、语音与画面说的是同一句话 */
    private fun normalize(steps: List<LectureStep>): List<LectureStep> = steps.map { s ->
        if (s.cues.isEmpty()) s else s.copy(narration = s.cues.joinToString("") { it.say })
    }

    private fun md(src: String): String = src.trimIndent().replace("§", "$")
}
