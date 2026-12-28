package com.tomato.clock.service.budget

import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.repository.BudgetRepository
import com.tomato.clock.domain.budget.PaymentCapture
import com.tomato.clock.domain.budget.PaymentCaptureParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

/**
 * 0.4.2 支付后自动记账的落库出口：通知监听与无障碍服务共用。
 *
 * 两条去重保险：
 *  1. 内存键（渠道+金额+商户）60 秒内不重复写（同一条通知可能反复回调）；
 *  2. 库里最近 10 分钟已有同金额同备注的记录就跳过（通知与无障碍会同时看到同一笔）。
 */
class PaymentRecorder(
    private val budgetRepository: BudgetRepository,
    private val settingsRepository: SettingsRepository,
    private val now: () -> Long
) {

    private val mutex = Mutex()
    private var lastKey: String? = null
    private var lastAt: Long = 0

    suspend fun record(capture: PaymentCapture): Boolean = mutex.withLock {
        if (!settingsRepository.currentSnapshot().autoRecordEnabled) return false
        val ts = now()
        val key = "${capture.channel}|${capture.amountCents}|${capture.merchant}|${capture.isExpense}"
        if (key == lastKey && ts - lastAt < 60_000L) return false
        val note = PaymentCaptureParser.noteOf(capture)
        val recent = budgetRepository.observeEntries(ts - 600_000L, ts + 60_000L).first()
        val duplicated = recent.any {
            it.amountCents == capture.amountCents && it.note == note && abs(it.spentAt - ts) < 600_000L
        }
        if (duplicated) return false
        budgetRepository.addEntry(
            amountCents = capture.amountCents,
            isExpense = capture.isExpense,
            category = capture.category,
            note = note,
            spentAt = ts
        )
        // 0.4.23：记录最近捕获时间/渠道/脱敏摘要，供自动记账通道健康度看板展示
        runCatching { settingsRepository.markPaymentCapture(capture.channel, note, ts) }
        lastKey = key
        lastAt = ts
        true
    }
}
