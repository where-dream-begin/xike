package com.tomato.clock.domain.analyze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.63：教练式复盘四类场景判定、模板与本地兜底规则。 */
class ReviewCoachTest {

    @Test
    fun classifiesFourScenarios() {
        // 场景 1：完成且用时接近预估
        assertEquals(
            ReviewScenario.COMPLETED_SMOOTH,
            ReviewCoach.classify(completed = true, estimatedMinutes = 30, actualMinutes = 32, failedAttempts = 0, ageDays = 0)
        )
        // 场景 2：完成但明显超出预估
        assertEquals(
            ReviewScenario.COMPLETED_DRAGGED,
            ReviewCoach.classify(completed = true, estimatedMinutes = 30, actualMinutes = 65, failedAttempts = 0, ageDays = 0)
        )
        // 完成但中途多次中断也算拖沓
        assertEquals(
            ReviewScenario.COMPLETED_DRAGGED,
            ReviewCoach.classify(completed = true, estimatedMinutes = 90, actualMinutes = 90, failedAttempts = 2, ageDays = 0)
        )
        // 场景 3：未完成但只是今天没推进
        assertEquals(
            ReviewScenario.NOT_COMPLETED,
            ReviewCoach.classify(completed = false, estimatedMinutes = 30, actualMinutes = 10, failedAttempts = 0, ageDays = 0)
        )
        // 场景 4：连续多次失败 / 长期搁置
        assertEquals(
            ReviewScenario.REPEATED_FAILURE,
            ReviewCoach.classify(completed = false, estimatedMinutes = 30, actualMinutes = 10, failedAttempts = 2, ageDays = 1)
        )
        assertEquals(
            ReviewScenario.REPEATED_FAILURE,
            ReviewCoach.classify(completed = false, estimatedMinutes = 30, actualMinutes = 0, failedAttempts = 0, ageDays = 3)
        )
    }

    @Test
    fun templatesAreSingleQuestionPerRoundAndScenarioSpecific() {
        val smooth = ctx(ReviewScenario.COMPLETED_SMOOTH)
        val dragged = ctx(ReviewScenario.COMPLETED_DRAGGED)
        val notDone = ctx(ReviewScenario.NOT_COMPLETED)
        val repeated = ctx(ReviewScenario.REPEATED_FAILURE)

        assertTrue(ReviewCoach.observation(smooth).contains("完成了"))
        assertTrue(ReviewCoach.observation(dragged).contains("多花了"))
        assertTrue(ReviewCoach.observation(notDone).contains("还没完成"))
        assertTrue(ReviewCoach.observation(repeated).contains("多次没推进"))

        assertEquals("这次完成得比预期快/慢，主要因为什么？", ReviewCoach.firstQuestion(ReviewScenario.COMPLETED_SMOOTH))
        assertTrue(ReviewCoach.firstQuestion(ReviewScenario.COMPLETED_DRAGGED).contains("开始拖延"))
        assertTrue(ReviewCoach.firstQuestion(ReviewScenario.NOT_COMPLETED).contains("优先级变了"))
        assertTrue(ReviewCoach.firstQuestion(ReviewScenario.REPEATED_FAILURE).contains("比看起来更大"))

        // 追问会根据回答轻量分支：提到「开始拖延」→ 追问第一步是否缩小
        assertTrue(
            ReviewCoach.followUpQuestion(ReviewScenario.COMPLETED_DRAGGED, "一开始就拖延，不想打开电脑", dragged)
                .contains("打开文件")
        )
        // 场景 3 追问重点问「明天最小可执行版本」
        assertTrue(
            ReviewCoach.followUpQuestion(ReviewScenario.NOT_COMPLETED, "今天太忙了", notDone)
                .contains("最小可执行版本")
        )
        // 场景 4 追问重点问「降低标准 / 放进项目计划」
        assertTrue(
            ReviewCoach.followUpQuestion(ReviewScenario.REPEATED_FAILURE, "确实太大了", repeated)
                .contains("推进 10 分钟")
        )
    }

    @Test
    fun producesActionableAdviceAndActionRule() {
        val dragged = ctx(ReviewScenario.COMPLETED_DRAGGED, actual = 65, estimated = 30)
        val advice = ReviewCoach.localAdvice(dragged, "开始阶段拖延", "可以拆成两个")
        assertTrue(advice.contains("拆成两个小待办"))
        assertTrue(advice.contains("10 分钟"))

        val rule = ReviewCoach.localRule(dragged, "开始阶段拖延", "可以拆成两个")
        assertTrue(rule.startsWith("规则："))
        assertTrue(rule.contains("拆成两个待办"))

        val repeated = ctx(ReviewScenario.REPEATED_FAILURE)
        assertTrue(ReviewCoach.localRule(repeated, "", "").contains("推进 10 分钟"))

        // 行动规则 key 稳定且带前缀，便于长期记忆读取与覆盖
        val key = ActionRuleStore.key(12L, "完成课程设计")
        assertTrue(key.startsWith(ActionRuleStore.KEY_PREFIX))
        assertTrue(key.contains("12"))
    }

    private fun ctx(
        scenario: ReviewScenario,
        estimated: Int = 30,
        actual: Int = 30
    ) = TodoReviewContext(
        todoId = 1L,
        title = "完成课程设计",
        subject = "专业课",
        estimatedMinutes = estimated,
        actualMinutes = actual,
        completed = scenario == ReviewScenario.COMPLETED_SMOOTH || scenario == ReviewScenario.COMPLETED_DRAGGED,
        failedAttempts = if (scenario == ReviewScenario.REPEATED_FAILURE) 3 else 0,
        ageDays = if (scenario == ReviewScenario.REPEATED_FAILURE) 4 else 0,
        scenario = scenario
    )
}
