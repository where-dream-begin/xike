package com.tomato.clock.data.repository

import com.tomato.clock.data.db.GoalPlanDao
import com.tomato.clock.data.db.GoalPlanEntity
import com.tomato.clock.domain.goal.AbilityAssessment
import com.tomato.clock.domain.goal.GoalPlanDraft
import com.tomato.clock.domain.goal.PlanDay
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

/** 目标规划仓储（2026-12-27）：能力评估 + 每日计划快照 */
interface GoalPlanRepository {
    fun observe(goalId: Long): Flow<GoalPlanEntity?>
    fun observeAll(): Flow<List<GoalPlanEntity>>
    suspend fun get(goalId: Long): GoalPlanEntity?
    suspend fun save(goalId: Long, draft: GoalPlanDraft, now: Long)
    suspend fun remove(goalId: Long)
    /** 2026-12-27：每日总结负反馈——按当日完成情况修正能力分 */
    suspend fun updateAbility(goalId: Long, newScore: Int, note: String, now: Long)

    /** 2026-12-27 v10：追问后调整每日可投入预算；默认空实现便于既有测试替身 */
    suspend fun updateDailyMinutes(goalId: Long, minutes: Int, now: Long) {}
}

class GoalPlanRepositoryImpl(private val dao: GoalPlanDao) : GoalPlanRepository {

    override fun observe(goalId: Long): Flow<GoalPlanEntity?> = dao.observeByGoal(goalId)

    override fun observeAll(): Flow<List<GoalPlanEntity>> = dao.observeAll()

    override suspend fun get(goalId: Long): GoalPlanEntity? = dao.getByGoal(goalId)

    override suspend fun save(goalId: Long, draft: GoalPlanDraft, now: Long) {
        dao.upsert(
            GoalPlanEntity(
                goalId = goalId,
                currentScore = draft.assessment.currentScore,
                targetScore = draft.assessment.targetScore,
                summary = draft.assessment.summary,
                gapsCsv = draft.assessment.gaps.joinToString("、"),
                strengthsCsv = draft.assessment.strengths.joinToString("、"),
                totalMinutes = draft.assessment.estimatedTotalMinutes,
                dailyMinutes = draft.dailyMinutes,
                deadlineAt = draft.deadlineAt,
                planJson = encodeDays(draft.days),
                planVersion = CURRENT_PLAN_VERSION,
                updatedAt = now
            )
        )
    }

    override suspend fun remove(goalId: Long) = dao.deleteByGoal(goalId)

    override suspend fun updateAbility(goalId: Long, newScore: Int, note: String, now: Long) {
        val old = dao.getByGoal(goalId) ?: return
        dao.upsert(
            old.copy(
                currentScore = newScore.coerceIn(0, 100),
                // 只保留最近一次反馈结论，避免 summary 无限增长
                summary = if (note.isBlank()) old.summary else note.take(120),
                updatedAt = now
            )
        )
    }

    override suspend fun updateDailyMinutes(goalId: Long, minutes: Int, now: Long) {
        val old = dao.getByGoal(goalId) ?: return
        dao.upsert(old.copy(dailyMinutes = minutes.coerceIn(15, 480), updatedAt = now))
    }

    companion object {
        /** 2026-12-27：planJson 结构版本（2 = 每日资源/里程碑；1 = 旧版仅知识点） */
        const val CURRENT_PLAN_VERSION = 2
        fun encodeDays(days: List<PlanDay>): String {
            val arr = JSONArray()
            days.forEach { d ->
                arr.put(
                    JSONObject().apply {
                        put("dayOffset", d.dayOffset)
                        put("dateAt", d.dateAt)
                        put("minutes", d.minutes)
                        put("focus", d.focus)
                        put("knowledgePoints", JSONArray(d.knowledgePoints))
                        put("resources", JSONArray(d.resources))
                        put("milestone", d.milestone)
                    }
                )
            }
            return arr.toString()
        }

        fun decodeDays(json: String, version: Int = CURRENT_PLAN_VERSION): List<PlanDay> {
            // 未知的更高版本不强行解析，避免结构变更后读出错乱计划
            if (version > CURRENT_PLAN_VERSION) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    val kps = o.optJSONArray("knowledgePoints")?.let { a ->
                        (0 until a.length()).map { a.optString(it) }
                    }.orEmpty()
                    // v1 无 resources/milestone，缺省为空即兼容
                    val resources = o.optJSONArray("resources")?.let { a ->
                        (0 until a.length()).map { a.optString(it) }
                    }.orEmpty()
                    PlanDay(
                        dayOffset = o.optInt("dayOffset"),
                        dateAt = o.optLong("dateAt"),
                        minutes = o.optInt("minutes"),
                        focus = o.optString("focus"),
                        knowledgePoints = kps,
                        resources = resources,
                        milestone = o.optString("milestone")
                    )
                }
            }.getOrDefault(emptyList())
        }
    }
}

/** 供 UI 复用：把评估结果转为展示用一句话 */
fun AbilityAssessment.headline(): String =
    "当前 $currentScore 分 → 目标 $targetScore 分 · 预计需投入 ${estimatedTotalMinutes} 分钟"
