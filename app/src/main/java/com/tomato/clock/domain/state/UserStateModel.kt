package com.tomato.clock.domain.state

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class GoalStateJson(
    val active: Int = 0,
    val nearestDeadlineDays: Int = -1,
    val atRisk: List<String> = emptyList()
)

@Serializable
data class TodoStateJson(
    val done7d: Int = 0,
    val overdue: List<String> = emptyList(),
    val repeatedSkip: List<String> = emptyList()
)

@Serializable
data class FocusStateJson(
    val dailyAvgMinutes: Int = 0,
    val completionRate: Double = 0.0,
    val peakHours: List<String> = emptyList(),
    val planVsActual: Double = 0.0
)

@Serializable
data class PerformanceStateJson(
    val weakPoints: List<String> = emptyList(),
    val strongPoints: List<String> = emptyList()
)

@Serializable
data class AbilityStateJson(
    val tooHard: List<String> = emptyList(),
    val tooEasy: List<String> = emptyList(),
    /** 0.4.12：知识点平均掌握度 0-100（0 = 暂无知识点数据） */
    val knowledgeMastery: Int = 0,
    /** 0.4.12：近 30 天复习正确率（Good/Easy 占比） */
    val recallRate: Int = 0,
    /** 0.4.12：综合能力分 0-100 */
    val score: Int = 0,
    val level: String = "",
    /** 评分依据（如「知识点掌握 52」「专注完成率 50%」），给用户可解释的评分理由 */
    val basis: List<String> = emptyList()
)

/** 0.4.12 记忆维度：长期记忆 / FSRS 记忆卡片 / 复习准确率 / 知识点掌握 / 遗忘 */
@Serializable
data class MemoryStateJson(
    val longTermCount: Int = 0,
    val memoryTopics: List<String> = emptyList(),
    val memorySnippets: List<String> = emptyList(),
    val cardCount: Int = 0,
    val dueCount: Int = 0,
    val reviewLogs30d: Int = 0,
    val recallRate: Int = 0,
    val avgStabilityDays: Double = 0.0,
    val totalLapses: Int = 0,
    val knowledgeCount: Int = 0,
    val knowledgeMastery: Int = 0,
    val weakKnowledge: List<String> = emptyList(),
    val strongKnowledge: List<String> = emptyList(),
    val lastReviewAt: Long = 0,
    val score: Int = 0,
    val level: String = ""
)

/** 0.4.12 多维度综合评定：把专注 / 执行 / 记忆 / 能力 / 目标 / 节律合成一个总分与分项分 */
@Serializable
data class EvaluationStateJson(
    val overallScore: Int = 0,
    val level: String = "",
    val confidence: Int = 0,
    val dimensionScores: Map<String, Int> = emptyMap(),
    val highlights: List<String> = emptyList(),
    val weakSpots: List<String> = emptyList(),
    val summary: String = ""
)

@Serializable
data class ConstraintsStateJson(
    val sleepHours: Double = 0.0,
    val budgetMonthCents: Long = 0,
    val deviceLimits: List<String> = emptyList()
)

/** 022 §3.1 六维度用户画像（stateJson，version=1） */
@Serializable
data class UserStateJson(
    val version: Int = 1,
    val goalState: GoalStateJson = GoalStateJson(),
    val todoState: TodoStateJson = TodoStateJson(),
    val focus: FocusStateJson = FocusStateJson(),
    val performance: PerformanceStateJson = PerformanceStateJson(),
    val ability: AbilityStateJson = AbilityStateJson(),
    val constraints: ConstraintsStateJson = ConstraintsStateJson(),
    /** 0.4.12：记忆维度（旧 JSON 无此字段时按默认值反序列化） */
    val memory: MemoryStateJson = MemoryStateJson(),
    /** 0.4.12：多维度综合评定 */
    val evaluation: EvaluationStateJson = EvaluationStateJson(),
    val updatedAt: Long = 0
) {
    fun toJson(): String = wire.encodeToString(serializer(), this)

    companion object {
        private val wire = Json {
            encodeDefaults = true; ignoreUnknownKeys = true; isLenient = true
        }

        fun parseOrNull(json: String): UserStateJson? =
            runCatching { wire.decodeFromString(serializer(), json) }.getOrNull()

        fun empty(): UserStateJson = UserStateJson()
    }
}