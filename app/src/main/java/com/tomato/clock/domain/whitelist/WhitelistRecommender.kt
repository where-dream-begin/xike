package com.tomato.clock.domain.whitelist

/**
 * 需求 #14：按任务类型推荐白名单。设计约束：
 * 不硬编码任何厂商包名（包名易失效且无法覆盖新应用）——
 * 推荐 = 任务类型关键词命中的「应用名关键词」与已安装应用 label 的交集。
 */
object WhitelistRecommender {

    /** 任务类型关键词 → 应用名关键词组（首元素为该任务类型的规范名，写入 taskTypeHint） */
    private val ruleBook: List<Pair<List<String>, List<String>>> = listOf(
        listOf("背单词", "单词", "英语", "听力", "口语", "词汇")
            to listOf("词典", "dictionary", "单词", "eudic", "anki", "百词斩", "扇贝", "墨墨"),
        listOf("阅读", "读书", "精读", "文章", "文献")
            to listOf("读书", "阅读", "微信读书", "kindle", "掌阅", "藏书馆"),
        listOf("写作", "作文", "论文", "笔记", "总结")
            to listOf("笔记", "memo", "notion", "obsidian", "备忘录", "word", "印象", "语雀"),
        listOf("数学", "计算", "刷题", "错题")
            to listOf("计算器", "calculator", "geogebra", "刷题", "错题"),
        listOf("编程", "代码", "算法", "刷题")
            to listOf("termux", "aide", "code", "ide", "编译")
    )

    /**
     * 纯函数（单测覆盖）：
     * 输入 subject + 任务标题 → 命中的任务类型（含其应用名关键词组）→
     * 已安装应用中 label（小写化）包含任一应用名关键词且不在白名单中的条目。
     * 返回按推荐优先级（先按规则书顺序，再按 label 升序）排序的去重结果。
     */
    fun recommend(
        installed: List<InstalledApp>,
        subject: String,
        taskTitle: String,
        whitelistedPackages: Set<String>
    ): List<RecommendedApp> {
        val haystack = "${subject}${taskTitle}".lowercase()
        if (haystack.isBlank()) return emptyList()
        val out = mutableListOf<RecommendedApp>()
        val seen = mutableSetOf<String>()
        ruleBook.forEach { (taskKeywords, appKeywords) ->
            if (taskKeywords.any { haystack.contains(it) }) {
                installed.filter { candidate ->
                    candidate.packageName !in whitelistedPackages &&
                        candidate.packageName !in seen &&
                        appKeywords.any { candidate.label.lowercase().contains(it) }
                }.sortedBy { it.label.lowercase() }.forEach { candidate ->
                    seen.add(candidate.packageName)
                    out.add(RecommendedApp(app = candidate, taskTypeHint = taskKeywords.first()))
                }
            }
        }
        return out
    }
}

data class RecommendedApp(val app: InstalledApp, val taskTypeHint: String)
