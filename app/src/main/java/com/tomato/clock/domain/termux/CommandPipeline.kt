package com.tomato.clock.domain.termux

import com.tomato.clock.data.repository.CmdAuditRepository
import com.tomato.clock.domain.state.StateEvent
import com.tomato.clock.domain.state.StateUpdater

/**
 * 024 §3.4 命令编排：分级 → 确认 → 执行 → 审计（cmd_audit）→ CommandResult 画像信号。
 * 硬黑名单在 decide 与本类 runConfirmed 双重拦截，任何调用方都不能绕过 RiskClassifier。
 */
class CommandPipeline(
    private val executor: TermuxCommandExecutor,
    private val audit: CmdAuditRepository,
    private val stateUpdater: StateUpdater,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    sealed interface Decision {
        /** 低风险：自动执行 */
        data object AutoRun : Decision
        /** 中/高风险：分级确认卡（高需先阅读危害清单） */
        data class NeedConfirm(val risk: Int, val hazards: List<String>) : Decision
        /** 硬黑名单/注入拼接：永不执行，不弹确认 */
        data object Rejected : Decision
    }

    fun decide(command: String): Decision {
        val risk = RiskClassifier.classify(command)
        return when {
            risk == RiskClassifier.REJECTED -> Decision.Rejected
            risk == RiskClassifier.LOW -> Decision.AutoRun
            else -> Decision.NeedConfirm(risk, RiskClassifier.hazards(command))
        }
    }

    /** 确认后（或低风险自动）执行：计时 → execute → audit.record → CommandResult → 返回结果 */
    suspend fun runConfirmed(command: String, risk: Int): ExecResult {
        val classified = RiskClassifier.classify(command)
        if (classified == RiskClassifier.REJECTED) {
            recordRejected(command)
            return ExecResult("rejected", "", 0, "该命令被安全策略拒绝")
        }
        val effectiveRisk = maxOf(risk.coerceAtLeast(0), classified)
        if (risk < classified) {
            // 调用方声称的等级低于分级器判定：不得把高/中风险命令当低风险执行
            return ExecResult("rejected", "", 0, "风险等级不匹配，请按分级确认后重试")
        }
        val startedAt = now()
        val result = executor.execute(command)
        val executed = result.status == "ok" || result.status == "failed" || result.status == "timeout"
        audit.record(
            command = command,
            riskLevel = effectiveRisk,
            executed = executed,
            success = if (executed) result.status == "ok" else null,
            durationMs = if (executed) result.durationMs else null,
            now = startedAt
        )
        stateUpdater.onEvent(
            StateEvent.CommandResult(
                command = command,
                success = result.status == "ok",
                durationMs = result.durationMs,
                at = now()
            )
        )
        return result
    }

    /** 被硬黑名单拒绝的命令只记审计（executed=false），不执行、不发 CommandResult */
    suspend fun recordRejected(command: String) {
        audit.record(
            command = command,
            riskLevel = RiskClassifier.HIGH,
            executed = false,
            success = null,
            durationMs = null,
            now = now()
        )
    }

    companion object {
        /** 021 ChatScreen 直接使用的风险文案 */
        fun riskLabel(risk: Int): String = when (risk) {
            RiskClassifier.LOW -> "低风险"
            RiskClassifier.MEDIUM -> "中风险"
            RiskClassifier.HIGH -> "高风险"
            else -> "已拒绝"
        }
    }
}
