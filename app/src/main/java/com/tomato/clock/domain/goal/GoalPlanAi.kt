package com.tomato.clock.domain.goal

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 2026-12-27 目标规划 AI（三步）：
 * 1) [probeQuestions] 生成逐级变难的能力测评题；
 * 2) [assess] 结合回答与历史记录估算当前/目标能力与总投入时长；
 * 3) [allocate] 按每日可投入时间把知识点与任务拆到每天。
 * 所有解析失败返回 Parse，由 GoalPlanner 统一回退本地规则。
 */
class GoalPlanAi(private val aiClient: AiClient) {

    suspend fun probeQuestions(goalTitle: String, description: String, history: String): AiResult<List<ProbeQuestion>> {
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(PROBE_SYSTEM)),
                ChatMessage(ChatRole.USER, ChatContent.Text(
                    "目标：$goalTitle\n描述：${description.ifBlank { "（无）" }}\n历史记录：${history.ifBlank { "无" }}"
                ))
            ),
            jsonMode = true
        )
        return when (val r = requestJson(request)) {
            is AiResult.Success -> parseQuestions(r.data)
            is AiResult.Failure -> r
        }
    }

    /**
     * 2026-12-27 容错重试：模型偶尔返回 null / 非 JSON（尤其长提示词），
     * 解析失败时补一条强约束后重试一次，仍失败再交给上层回退。
     */
    private suspend fun requestJson(request: ChatRequest): AiResult<JsonObject> {
        val first = aiClient.completeJsonObject(request)
        if (first !is AiResult.Failure.Parse) return first
        // 部分中转/推理模型对 response_format=json_object 返回 null；重试时关闭 JSON 模式，
        // 改用自然语言强约束 + 抽取首个 JSON 片段（AiClient 已做围栏/前后缀容错）。
        val retry = request.copy(
            messages = request.messages + ChatMessage(
                ChatRole.USER,
                ChatContent.Text("请只输出一个合法 JSON 对象，不要输出 null、解释文字或 Markdown 代码围栏。")
            ),
            jsonMode = false,
            maxTokens = (request.maxTokens + 2048).coerceAtMost(8192)
        )
        return aiClient.completeJsonObject(retry)
    }

    suspend fun assess(
        goalTitle: String,
        description: String,
        answers: List<ProbeAnswer>,
        history: String
    ): AiResult<AbilityAssessment> {
        val ans = answers.joinToString("\n") { "${it.level}. ${it.question}\n答：${it.answer.ifBlank { "（未作答）" }}" }
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(ASSESS_SYSTEM)),
                ChatMessage(ChatRole.USER, ChatContent.Text(
                    "目标：$goalTitle\n描述：${description.ifBlank { "（无）" }}\n历史记录：${history.ifBlank { "无" }}\n\n测评回答：\n$ans"
                ))
            ),
            jsonMode = true
        )
        return when (val r = requestJson(request)) {
            is AiResult.Success -> parseAssessment(r.data, history)
            is AiResult.Failure -> r
        }
    }

    /**
     * 2026-12-27 知识点调研：把联网检索资料（[webContext]，可为空）交给模型，
     * 产出「知识点 + 每个知识点建议学习分钟数 + 来源」。
     */
    suspend fun researchKnowledge(
        goalTitle: String,
        description: String,
        assessment: AbilityAssessment,
        webContext: String,
        online: Boolean
    ): AiResult<List<KnowledgePoint>> {
        val system = if (online) "$KNOWLEDGE_SYSTEM\n当前已提供联网检索资料，请优先以这些资料为准，source 填资料标题。" else KNOWLEDGE_SYSTEM
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(system)),
                ChatMessage(ChatRole.USER, ChatContent.Text(
                    "目标：$goalTitle\n描述：${description.ifBlank { "（无）" }}\n" +
                        "当前能力：${assessment.currentScore}/100，目标能力：${assessment.targetScore}/100\n" +
                        "能力短板：${assessment.gaps.joinToString("、").ifBlank { "无" }}\n" +
                        if (webContext.isBlank()) "\n（无联网资料，请基于权威教材/考纲的通用大纲作答）"
                        else "\n联网检索资料：\n$webContext"
                ))
            ),
            jsonMode = true,
            // 推理模型需为 reasoning 预留预算，否则 content 可能为 null
            maxTokens = 3072
        )
        return when (val r = requestJson(request)) {
            is AiResult.Success -> parseKnowledge(r.data)
            is AiResult.Failure -> r
        }
    }

    /**
     * 2026-12-27 对话式需求收集：在正式测评前让 AI 追问 2-3 个关键细节，
     * 帮助澄清目标边界、现有基础与可交付成果。失败由调用方回退本地问题。
     */
    suspend fun clarify(goalTitle: String, description: String): AiResult<List<ClarifyQuestion>> {
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(CLARIFY_SYSTEM)),
                ChatMessage(ChatRole.USER, ChatContent.Text(
                    "目标：$goalTitle\n描述：${description.ifBlank { "（无）" }}"
                ))
            ),
            jsonMode = true
        )
        return when (val r = requestJson(request)) {
            is AiResult.Success -> parseClarify(r.data)
            is AiResult.Failure -> r
        }
    }

    suspend fun allocate(
        goalTitle: String,
        description: String,
        assessment: AbilityAssessment,
        knowledge: List<KnowledgePoint>,
        dailyMinutes: Int,
        deadlineAt: Long?,
        now: Long
    ): AiResult<AllocatedPlan> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        val kpText = knowledge.joinToString("\n") { "- ${it.name}（建议 ${it.suggestedMinutes} 分钟）" }
            .ifBlank { "（未提供知识点，请自行拆分）" }
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(ALLOCATE_SYSTEM)),
                ChatMessage(ChatRole.USER, ChatContent.Text(
                    "目标：$goalTitle\n描述：${description.ifBlank { "（无）" }}\n" +
                        "当前能力：${assessment.currentScore}/100，目标能力：${assessment.targetScore}/100\n" +
                        "能力短板：${assessment.gaps.joinToString("、").ifBlank { "无" }}\n" +
                        "已估总投入：${assessment.estimatedTotalMinutes} 分钟\n" +
                        "每日可投入：$dailyMinutes 分钟\n" +
                        "截止：${deadlineAt?.let { fmt.format(Date(it)) } ?: "无明确截止"}\n" +
                        "今天：${fmt.format(Date(now))}\n\n" +
                        "知识点及建议学习时长（请按此顺序分配，并尽量贴合建议时长）：\n$kpText"
                ))
            ),
            jsonMode = true,
            maxTokens = 3072
        )
        return when (val r = requestJson(request)) {
            is AiResult.Success -> parsePlan(r.data, now)
            is AiResult.Failure -> r
        }
    }

    private fun parseKnowledge(obj: JsonObject): AiResult<List<KnowledgePoint>> {
        val arr = obj["knowledgePoints"]?.jsonArray ?: return AiResult.Failure.Parse("缺少 knowledgePoints")
        if (arr.size !in 3..20) return AiResult.Failure.Parse("知识点数量越界 ${arr.size}")
        val out = arr.mapNotNull { e ->
            val o = e.jsonObject
            val name = o["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            val minutes = (o["suggestedMinutes"]?.jsonPrimitive?.intOrNull ?: 30).coerceIn(5, 600)
            KnowledgePoint(
                name = name,
                suggestedMinutes = minutes,
                source = o["source"]?.jsonPrimitive?.contentOrNull.orEmpty().take(120),
                note = o["note"]?.jsonPrimitive?.contentOrNull.orEmpty().take(120),
                // 2026-12-27 v9：前置知识点（名称），落库时映射为 id
                prerequisites = o["prerequisites"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
                    ?.filter { it.isNotEmpty() && it != name }
                    ?.take(3)
                    .orEmpty()
            )
        }
        if (out.isEmpty()) return AiResult.Failure.Parse("知识点为空")
        return AiResult.Success(out)
    }

    private fun parseQuestions(obj: JsonObject): AiResult<List<ProbeQuestion>> {
        val arr = obj["questions"]?.jsonArray ?: return AiResult.Failure.Parse("缺少 questions")
        if (arr.size !in 3..8) return AiResult.Failure.Parse("题目数量越界 ${arr.size}")
        val out = arr.mapIndexed { i, e ->
            val o = e.jsonObject
            val q = o["question"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (q.isEmpty()) return AiResult.Failure.Parse("空题目")
            ProbeQuestion(
                level = (o["level"]?.jsonPrimitive?.intOrNull ?: (i + 1)).coerceIn(1, 8),
                question = q,
                hint = o["hint"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }.sortedBy { it.level }
        return AiResult.Success(out)
    }

    private fun parseAssessment(obj: JsonObject, history: String): AiResult<AbilityAssessment> {
        fun str(k: String) = obj[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        fun list(k: String) = obj[k]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        val current = obj["currentScore"]?.jsonPrimitive?.intOrNull ?: return AiResult.Failure.Parse("缺少 currentScore")
        val target = obj["targetScore"]?.jsonPrimitive?.intOrNull ?: 100
        val total = obj["estimatedTotalMinutes"]?.jsonPrimitive?.intOrNull ?: 0
        if (total < 0) return AiResult.Failure.Parse("estimatedTotalMinutes 非法")
        return AiResult.Success(
            AbilityAssessment(
                currentScore = current.coerceIn(0, 100),
                targetScore = target.coerceIn(current, 100),
                summary = str("summary").ifBlank { "已完成能力评估" },
                strengths = list("strengths"),
                gaps = list("gaps"),
                estimatedTotalMinutes = total,
                historyNote = history
            )
        )
    }

    private fun parsePlan(obj: JsonObject, now: Long): AiResult<AllocatedPlan> {
        val days = obj["days"]?.jsonArray ?: return AiResult.Failure.Parse("缺少 days")
        if (days.isEmpty() || days.size > 120) return AiResult.Failure.Parse("days 越界 ${days.size}")
        val dayBase = startOfDay(now)
        val out = mutableListOf<PlannedTodo>()
        val dayMeta = mutableListOf<PlanDay>()
        days.forEach { d ->
            val dayObj = d.jsonObject
            val offset = (dayObj["dayOffset"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
            val tasks = dayObj["tasks"]?.jsonArray ?: return@forEach
            if (tasks.size > 8) return AiResult.Failure.Parse("单日任务过多 ${tasks.size}")
            tasks.forEach { t ->
                val o = t.jsonObject
                val title = o["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val minutes = o["minutes"]?.jsonPrimitive?.intOrNull ?: 25
                if (title.isEmpty()) return AiResult.Failure.Parse("任务标题为空")
                if (minutes !in 5..480) return AiResult.Failure.Parse("minutes 越界 $minutes")
                val diff = (o["difficulty"]?.jsonPrimitive?.intOrNull ?: 2).coerceIn(1, 3)
                out += PlannedTodo(
                    title = title,
                    estimatedMinutes = minutes,
                    startAt = dayBase + offset * DAY_MS,
                    priority = 4 - diff,
                    difficulty = diff,
                    knowledgePoint = o["knowledgePoint"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    dayOffset = offset,
                    subGoal = o["subGoal"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
                    project = o["project"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                )
            }
            val resources = dayObj["resources"]?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            val kps = dayObj["knowledgePoints"]?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                .orEmpty()
            dayMeta += PlanDay(
                dayOffset = offset,
                dateAt = dayBase + offset * DAY_MS,
                minutes = dayObj["minutes"]?.jsonPrimitive?.intOrNull ?: 0,
                focus = dayObj["focus"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                knowledgePoints = kps,
                resources = resources.take(3),
                milestone = dayObj["milestone"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            )
        }
        if (out.isEmpty()) return AiResult.Failure.Parse("计划为空")
        val limited = if (out.size > GoalDecomposer.MAX_SUBTASKS) {
            out.subList(0, GoalDecomposer.MAX_SUBTASKS).toList()
        } else out
        return AiResult.Success(
            AllocatedPlan(
                todos = limited,
                days = dayMeta.filter { it.dayOffset in limited.map { t -> t.dayOffset }.toSet() },
                rationale = obj["rationale"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            )
        )
    }

    /**
     * 2026-12-27 v10：多轮追问后重新生成剩余待办。
     * 输入未完成任务 + 知识点掌握度 + 用户补充回答，输出新的待办（含 dayOffset 与知识点），
     * 由上层落库并重排；失败时上层用 [LocalReplan] 兜底。
     */
    suspend fun replan(
        goalTitle: String,
        currentScore: Int,
        dailyMinutes: Int,
        deadlineAt: Long?,
        remaining: List<ReplanCandidate>,
        knowledge: List<Pair<String, Int>>,
        answers: List<com.tomato.clock.domain.clarify.ClarifyAnswer>,
        now: Long
    ): AiResult<ReplanResult> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        val remainText = remaining.joinToString("\n") { "- ${it.title}（${it.minutes} 分钟）" }
            .ifBlank { "（无）" }
        val kpText = knowledge.joinToString("\n") { "- ${it.first}：有效掌握度 ${it.second}" }
            .ifBlank { "（无）" }
        val request = ChatRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, ChatContent.Text(REPLAN_SYSTEM)),
                ChatMessage(ChatRole.USER, ChatContent.Text(
                    "目标：$goalTitle\n当前能力：$currentScore/100\n每日可投入：$dailyMinutes 分钟\n" +
                        "截止：${deadlineAt?.let { fmt.format(Date(it)) } ?: "无明确截止"}\n" +
                        "今天：${fmt.format(Date(now))}\n\n" +
                        "未完成任务：\n$remainText\n\n知识点（有效掌握度越低越薄弱）：\n$kpText\n\n" +
                        "用户补充回答：\n${LocalReplan.answersText(answers)}\n\n" +
                        "请重新生成接下来 7 天的待办并排序：dayOffset 从 0 开始，单日总时长不超过每日可投入；" +
                        "薄弱知识点优先且遵守前置顺序；总时长尽量贴近原未完成总量。"
                ))
            ),
            jsonMode = true,
            maxTokens = 3072
        )
        return when (val r = requestJson(request)) {
            is AiResult.Success -> parseReplan(r.data, knowledge.map { it.first }.toSet())
            is AiResult.Failure -> r
        }
    }

    /** 解析重排结果：标题/时长/dayOffset/priority 全部钳制，知识点必须属于已知集合（public 便于单测） */
    fun parseReplan(obj: JsonObject, knowledgeNames: Set<String>): AiResult<ReplanResult> {
        val arr = obj["todos"]?.jsonArray ?: return AiResult.Failure.Parse("缺少 todos")
        if (arr.isEmpty() || arr.size > 24) return AiResult.Failure.Parse("todos 越界 ${arr.size}")
        val out = mutableListOf<ReplanDraft>()
        arr.forEach { e ->
            val o = runCatching { e.jsonObject }.getOrNull() ?: return@forEach
            val title = o["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (title.isEmpty() || title.length > 50) return@forEach
            val minutes = (o["minutes"]?.jsonPrimitive?.intOrNull ?: 30).coerceIn(5, 240)
            val dayOffset = (o["dayOffset"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 14)
            val priority = (o["priority"]?.jsonPrimitive?.intOrNull ?: 2).coerceIn(1, 3)
            val kpRaw = o["knowledgePoint"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            out += ReplanDraft(
                title = title,
                minutes = minutes,
                dayOffset = dayOffset,
                priority = priority,
                knowledgePoint = if (kpRaw in knowledgeNames) kpRaw else "",
                detail = o["detail"]?.jsonPrimitive?.contentOrNull.orEmpty().take(120)
            )
        }
        if (out.isEmpty()) return AiResult.Failure.Parse("重排结果为空")
        return AiResult.Success(
            ReplanResult(
                note = obj["note"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
                drafts = out.sortedBy { it.dayOffset }
            )
        )
    }

    private fun parseClarify(obj: JsonObject): AiResult<List<ClarifyQuestion>> {
        val arr = obj["questions"]?.jsonArray ?: return AiResult.Failure.Parse("缺少 questions")
        val out = arr.mapNotNull { e ->
            when {
                e is kotlinx.serialization.json.JsonPrimitive ->
                    e.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { ClarifyQuestion(it) }
                else -> {
                    val o = e.jsonObject
                    val q = o["question"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (q.isEmpty()) null else ClarifyQuestion(
                        question = q,
                        options = o["options"]?.jsonArray
                            ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
                            ?.filter { it.isNotEmpty() }
                            ?.take(4)
                            .orEmpty()
                    )
                }
            }
        }.take(3)
        if (out.isEmpty()) return AiResult.Failure.Parse("追问为空")
        return AiResult.Success(out)
    }

    companion object {
        private const val DAY_MS = 86_400_000L

        const val PROBE_SYSTEM =
            "你是学习能力测评官。围绕用户的宏观目标，出 5 道难度逐级提高的开放题，用于判断其当前能力与目标能力的差距。" +
                "输出 JSON：{\"questions\":[{\"level\":1,\"question\":\"...\",\"hint\":\"考察点\"}]}。" +
                "要求：level 从 1 到 5 严格递增；题目从概念记忆 → 应用 → 分析 → 综合逐步变难；每题一句话；只输出 JSON。"

        const val ASSESS_SYSTEM =            "你是能力评估师。依据用户对测评题的回答，并参考其历史学习记录，估算：当前能力分(0-100)、目标能力分(0-100)、" +
                "能力短板、以及从当前到达标大致需要投入的总分钟数。输出 JSON：" +
                "{\"currentScore\":0,\"targetScore\":100,\"summary\":\"一句话结论\"," +
                "\"strengths\":[\"...\"],\"gaps\":[\"...\"],\"estimatedTotalMinutes\":0}。" +
                "总分钟数按 60-3000 分钟/能力差的合理区间估算，不要给出天数。只输出 JSON。"

        const val KNOWLEDGE_SYSTEM =
            "你是学科教研专家，熟悉权威教材、考纲与主流课程大纲。请列出达成用户目标必须掌握的知识点，" +
                "并为每个知识点给出建议学习分钟数（按难度与重要度，5-600）。输出 JSON：" +
                "{\"knowledgePoints\":[{\"name\":\"知识点\",\"suggestedMinutes\":45," +
                "\"source\":\"来源教材/课程/链接，无则空串\",\"note\":\"为什么学、学到什么程度\"," +
                "\"prerequisites\":[\"必须先学会的知识点名称，没有则空数组\"]}]}。" +
                "要求：6-16 个知识点，按学习先后顺序排列，名称具体到可学习的小节，不要写「复习」「练习」这类空话；" +
                "prerequisites 必须使用本列表里已出现过的知识点名称；只输出 JSON。"

        const val CLARIFY_SYSTEM =
            "你是学习规划顾问。用户刚写下学习目标，你会主动提问以澄清：目标边界与可交付成果、现有基础、时间与资源限制。" +
                "每个问题给出 4 个互斥的具体选项，用户也可以选「其他」自行填写。输出 JSON：" +
                "{\"questions\":[{\"question\":\"问题\",\"options\":[\"选项A\",\"选项B\",\"选项C\",\"选项D\"]}]}。" +
                "要求：2-3 个问题；选项具体、口语化、覆盖常见情况；不要输出 E 选项（由客户端提供「其他」）；只输出 JSON。"

        /** 2026-12-27 v10：多轮追问后重新生成剩余待办 */
        const val REPLAN_SYSTEM =
            "你是学习计划重排助手。根据未完成任务、知识点掌握度、每日可投入时间与用户的补充回答，" +
                "重新生成接下来几天的待办并排序。只输出 JSON：" +
                "{\"note\":\"一句说明为什么这样排\",\"todos\":[{\"title\":\"不超过50字的具体任务\"," +
                "\"minutes\":25,\"dayOffset\":0,\"priority\":1,\"knowledgePoint\":\"必须是给出的知识点之一，否则空串\"," +
                "\"detail\":\"可选补充\"}]}。" +
                "要求：1-20 条；minutes 为 5-240 整数；dayOffset 为非负整数（0=今天）；priority 1/2/3；" +
                "薄弱（掌握度低）知识点优先，遵守前置依赖顺序；单日总量不超过每日可投入；只输出 JSON。"

        const val ALLOCATE_SYSTEM =
            "你是学习计划编排师，采用「分层 + 项目式」方式编排：先把目标拆成 3-6 个递进子目标，" +
                "每个子目标下安排具体任务，并把部分任务组织成可交付的小项目。" +
                "输出 JSON：{\"rationale\":\"总体思路\",\"subGoals\":[\"子目标\"]," +
                "\"days\":[{\"dayOffset\":0,\"minutes\":60,\"focus\":\"当日主题\"," +
                "\"milestone\":\"当天要达成的可检验里程碑\",\"knowledgePoints\":[\"知识点\"]," +
                "\"resources\":[\"推荐资源：书名/课程/链接，1-3 条\"]," +
                "\"tasks\":[{\"title\":\"任务\",\"minutes\":30,\"difficulty\":1到3," +
                "\"knowledgePoint\":\"本任务对应的知识点\",\"subGoal\":\"所属子目标\"," +
                "\"project\":\"所属实践项目，无则空串\"}]}]}。" +
                "要求：dayOffset 从 0 连续递增，总天数不超过截止剩余天数；单日任务 1-6 个且总量不超过每日可投入；" +
                "minutes 为 5-480 整数；任务要具体到可执行的知识点，不要笼统写「复习」；" +
                "subGoal 必须来自 subGoals 列表；只输出 JSON。"

        fun startOfDay(millis: Long): Long {
            val cal = java.util.Calendar.getInstance()
            cal.timeInMillis = millis
            cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
            cal.set(java.util.Calendar.MINUTE, 0)
            cal.set(java.util.Calendar.SECOND, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }
    }
}
