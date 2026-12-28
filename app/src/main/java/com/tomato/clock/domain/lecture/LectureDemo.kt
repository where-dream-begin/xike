package com.tomato.clock.domain.lecture

/**
 * AI 讲题的内置示例课：一道完整的「二次函数在闭区间上的最值」。
 *
 * 不依赖网络/AI，可离线真机演示与截图验收：5–7 个分镜，旁白为纯口语朗读稿，
 * 板书为 Markdown + LaTeX，visual 交给本地播放器绘制函数图像与数轴。
 * 数学上：f(x)=x^2-4x+3=(x-2)^2-1，在 [0,3] 上最小值 f(2)=-1、最大值 f(0)=3。
 */
object LectureDemo {
    const val TITLE = "二次函数在闭区间上的最值"
    const val SUBJECT = "高中数学"

    /** 示例课原始题干（与 problem.normalizedText 一致，无 LaTeX 定界符）。 */
    const val ORIGINAL_TEXT = "已知函数 f(x)=x^2-4x+3，x∈[0,3]，求 f(x) 的最大值和最小值。"

    private const val ANSWER = "最小值 -1（x=2 时取得），最大值 3（x=0 时取得）"
    private const val KEY_METHOD = "配方求顶点与对称轴，结合区间上的单调性，再比较端点函数值。"
    private const val RETRIEVAL_NOTE = "示例课 · 本地教案，无需联网"

    private val KNOWLEDGE_POINTS = listOf(
        "二次函数的配方法",
        "闭区间上的最值",
        "对称轴与单调性",
        "端点值比较"
    )

    private const val GRAPH_EXPRESSION = "x^2-4x+3"
    private const val X_MIN = -0.5
    private const val X_MAX = 3.5
    private const val Y_MIN = -2.0
    private const val Y_MAX = 4.0

    private val problem = LectureProblem(
        title = TITLE,
        subject = SUBJECT,
        normalizedText = ORIGINAL_TEXT,
        knowledgePoints = KNOWLEDGE_POINTS,
        answer = ANSWER,
        keyMethod = KEY_METHOD,
        difficulty = "中等"
    )

    /** 内置演示课；[now] 用于 createdAt，便于测试固定时间。 */
    fun lesson(now: Long = 0L): LectureLesson {
        val built = steps()
        return LectureLesson(
            title = TITLE,
            subject = SUBJECT,
            originalText = ORIGINAL_TEXT,
            problem = problem.copy(),
            sources = emptyList(),
            outline = built.map { LectureOutlineItem(it.title, it.estimatedSeconds) },
            steps = built,
            retrievalNote = RETRIEVAL_NOTE,
            createdAt = now,
            demo = true
        )
    }

    private fun graph(
        markers: List<LectureMarker> = emptyList(),
        caption: String = ""
    ): LectureVisual = LectureVisual(
        type = "graph",
        expression = GRAPH_EXPRESSION,
        xMin = X_MIN,
        xMax = X_MAX,
        yMin = Y_MIN,
        yMax = Y_MAX,
        markers = markers,
        caption = caption
    )

    private fun steps(): List<LectureStep> = listOf(
        LectureStep(
            title = "读题：先看开口与区间",
            narration = "先别急着算。题目给的函数是 f(x) 等于 x 平方减四 x 加三，要求在零到三这个闭区间上求最大值和最小值。先看二次项系数是一，开口向上，所以函数有最小值；再看区间，两端都取得到。",
            board = md(
                """
                ## 第一步：读题标条件

                - 函数：§f(x)=x^2-4x+3§
                - 定义域：§x\in[0,3]§（闭区间）
                - 所求：§f(x)§ 的最大值与最小值
                - 二次项系数 §a=1>0§，抛物线开口向上

                > 求闭区间上的最值：先看顶点，再看端点。
                """
            ),
            formula = "f(x)=x^2-4x+3,\\quad x\\in[0,3]",
            visual = graph(
                markers = listOf(
                    LectureMarker(x = 0.0, label = "(0,3)"),
                    LectureMarker(x = 2.0, label = "(2,-1)"),
                    LectureMarker(x = 3.0, label = "(3,0)")
                ),
                caption = "f(x)=x^2-4x+3 在 [0,3] 上的图像"
            ),
            estimatedSeconds = 22,
            keyPoint = "先圈出函数、闭区间与所求，判断开口方向"
        ),
        LectureStep(
            title = "配方：化成顶点式",
            narration = "看到二次三项式，第一反应就是配方。x 平方减四 x 加三，先配成 x 减二的平方，多加了四就要减掉四，再加三，得到 x 减二的平方减一。于是顶点坐标是二，负一，对称轴是 x 等于二。",
            board = md(
                """
                ## 第二步：配方，找顶点

                $$
                f(x)=x^2-4x+3=(x^2-4x+4)-1=(x-2)^2-1
                $$

                - 顶点：§(2,-1)§
                - 对称轴：§x=2§
                - 开口向上，所以 §x=2§ 时取得最小值 §-1§
                """
            ),
            formula = "f(x)=(x-2)^2-1",
            visual = graph(
                markers = listOf(LectureMarker(x = 2.0, label = "顶点 (2,-1)")),
                caption = "配方后：顶点 (2,-1)，对称轴 x=2"
            ),
            estimatedSeconds = 28,
            keyPoint = "配成 (x-2)^2-1，顶点 (2,-1)、对称轴 x=2"
        ),
        LectureStep(
            title = "看对称轴：顶点在区间内吗",
            narration = "顶点落在区间里面吗？对称轴 x 等于二，正好在零到三之间。因为开口向上，函数在对称轴左边单调递减，在右边单调递增。也就是说，在二处由减转增，最小值一定在顶点取到。",
            board = md(
                """
                ## 第三步：对称轴与单调性

                - 区间：§[0,3]§
                - 对称轴：§x=2\in[0,3]§，顶点在区间内
                - 开口向上：§[0,2]§ 上单调递减，§[2,3]§ 上单调递增

                > 顶点在区间内，最小值就在顶点：§f(2)=-1§。
                """
            ),
            formula = "x=2\\in[0,3]",
            visual = LectureVisual(
                type = "number_line",
                xMin = X_MIN,
                xMax = X_MAX,
                markers = listOf(
                    LectureMarker(x = 0.0, label = "0"),
                    LectureMarker(x = 2.0, label = "对称轴 x=2"),
                    LectureMarker(x = 3.0, label = "3")
                ),
                ranges = listOf(
                    LectureRange(from = 0.0, to = 2.0, label = "f 递减"),
                    LectureRange(from = 2.0, to = 3.0, label = "f 递增")
                ),
                caption = "对称轴 x=2 落在区间 [0,3] 内"
            ),
            estimatedSeconds = 22,
            keyPoint = "对称轴 x=2 在区间内，开口向上决定先减后增"
        ),
        LectureStep(
            title = "最小值：在顶点处取得",
            narration = "既然在二处由减转增，那么最小值就在顶点取到。把 x 等于二代回原函数，四减八加三，等于负一。注意，这里不用再和端点比大小，因为顶点已经在区间里，而且开口向上，负一就是整个区间上的最小值。",
            board = md(
                """
                ## 第四步：求最小值

                $$
                f(2)=2^2-4\times 2+3=4-8+3=-1
                $$

                - 顶点在区间内，且开口向上
                - §[0,2]§ 递减、§[2,3]§ 递增，所以 §x=2§ 处取得最小值

                **最小值：§f(2)=-1§**
                """
            ),
            formula = "f(2)=2^2-4\\times 2+3=-1",
            visual = graph(
                markers = listOf(LectureMarker(x = 2.0, label = "最低点 (2,-1)")),
                caption = "f 在 x=2 处取得最小值 -1"
            ),
            estimatedSeconds = 26,
            keyPoint = "顶点在区间内：最小值 f(2)=-1"
        ),
        LectureStep(
            title = "最大值：比较两个端点",
            narration = "接下来找最大值。区间是闭的，两个端点都得算。f 零等于零减零加三，等于三；f 三等于九减十二加三，等于零。三比零大，所以最大值是三，在 x 等于零处取到。可别想当然地以为最大值一定在右端点。",
            board = md(
                """
                ## 第五步：最大值要比较端点

                $$
                f(0)=3,\quad f(3)=3^2-4\times 3+3=0
                $$

                - 最大值只可能在顶点或端点取得
                - §f(2)=-1§，§f(0)=3§，§f(3)=0§
                - §3>0>-1§

                **最大值：§f(0)=3§**
                """
            ),
            formula = "f(0)=3,\\quad f(3)=0",
            visual = graph(
                markers = listOf(
                    LectureMarker(x = 0.0, label = "最大值 3"),
                    LectureMarker(x = 2.0, label = "最小值 -1"),
                    LectureMarker(x = 3.0, label = "f(3)=0")
                ),
                caption = "比较端点 f(0)=3、f(3)=0 与顶点 f(2)=-1"
            ),
            estimatedSeconds = 26,
            keyPoint = "闭区间看端点：最大值 f(0)=3，不是 f(3)=0"
        ),
        LectureStep(
            title = "收束：最值题的固定套路",
            narration = "最后把过程收一收：读题、配方、看单调、比端点。闭区间上的二次函数最值，顶点在区间里就要比顶点和端点；顶点不在区间里，就只看端点。这道题的答案是：最小值负一，最大值三。记住这套流程，下次遇到同类题就能稳稳拿下。",
            board = md(
                """
                ## 第六步：方法收束

                **闭区间上二次函数最值四步法**

                1. 配方，求出顶点与对称轴
                2. 判断顶点是否落在区间内
                3. 用单调性确定最小值（或最大值）
                4. 比较两个端点，确定另一侧的最值

                **本题答案**：最小值 §-1§（§x=2§），最大值 §3§（§x=0§）。
                """
            ),
            formula = "f_{\\min}=-1,\\quad f_{\\max}=3",
            visual = graph(
                markers = listOf(
                    LectureMarker(x = 0.0, label = "f(0)=3"),
                    LectureMarker(x = 2.0, label = "f(2)=-1"),
                    LectureMarker(x = 3.0, label = "f(3)=0")
                ),
                caption = "三个候选值：f(0)=3，f(2)=-1，f(3)=0"
            ),
            estimatedSeconds = 24,
            keyPoint = "读题、配方、看单调、比端点；答案：min=-1，max=3"
        ),
        LectureStep(
            title = "拓展：拖动 a 看开口变化",
            narration = "最后做个实验。把二次项系数 a 变成可以拖动，你再看看顶点、对称轴和 x 轴交点会怎么变。a 变号的时候，开口方向就翻过来了。",
            board = md(
                """
                ## 拓展：参数与图像联动

                $$
                f(x)=a x^2-4x+3
                $$

                - 拖动 §a§：开口方向、顶点、判别式同时变化
                - §a>0§ 开口向上有最小值，§a<0§ 开口向下有最大值
                - 判别式 §\Delta=16-12a§，§a>\frac{4}{3}§ 时与 §x§ 轴无交点
                """
            ),
            formula = "\\Delta = 16-12a",
            visual = LectureVisual(
                type = "graph",
                expression = "a*x^2-4*x+3",
                xMin = X_MIN,
                xMax = X_MAX,
                markers = listOf(LectureMarker(x = 2.0, label = "顶点")),
                caption = "拖动滑块改变 a，图像与数据卡片实时刷新"
            ),
            params = listOf(LectureParam(name = "a", value = 1.0, min = -3.0, max = 3.0, step = 0.5)),
            estimatedSeconds = 20,
            keyPoint = "参数变化 → 图像与顶点/Δ/交点同步变化"
        )
    )

    /** 用 § 作为 $ 的占位符，避免 Kotlin 原始字符串把 $ 当模板；去掉公共缩进后替换回来。 */
    private fun md(src: String): String = src.trimIndent().replace("§", "$")
}
