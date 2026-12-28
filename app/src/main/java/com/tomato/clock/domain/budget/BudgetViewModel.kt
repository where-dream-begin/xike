package com.tomato.clock.domain.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.ai.AiResult
import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.repository.BudgetRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BudgetViewModel(
    private val budgetRepository: BudgetRepository,
    private val settingsRepository: SettingsRepository,
    private val advisor: BudgetAiAdvisor,
    private val nlParser: BudgetNlParser,        // 0.4.2「说一句就记账」解析（AI 失败回退本地规则）
    private val onAlert: () -> Unit,          // UI 层注入：触发本地通知（经 BudgetAlertReceiver 通道或直接 NotificationManager）
    private val now: () -> Long
) : ViewModel() {

    val entries = budgetRepository.observeEntries(0L, Long.MAX_VALUE)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val advice = MutableStateFlow("")
    val adviceText: StateFlow<String> = advice

    private val adviceLoading = MutableStateFlow(false)
    val isAdviceLoading: StateFlow<Boolean> = adviceLoading

    // E-043：002 getMonthlyPlan 为 suspend，规格漏标 suspend（逐字落盘编译失败）
    suspend fun monthPlan(month: String) = budgetRepository.getMonthlyPlan(month)

    fun observePlan(month: String) = budgetRepository.observeAllPlans()

    /** 记账：金额字符串经 BudgetCalc 校验；类目白名单外自定义 ≤10 字 */
    fun addEntry(yuanInput: String, isExpense: Boolean, category: String, note: String) {
        val cents = BudgetCalc.parseYuanToCents(yuanInput) ?: return
        viewModelScope.launch {
            budgetRepository.addEntry(
                amountCents = cents, isExpense = isExpense,
                category = category.trim().take(10).ifBlank { "其他" },
                note = note.trim().take(100), spentAt = now()
            )
            checkAndNotify(cents, isExpense)
        }
    }

    /** 月度限额幂等写入（002 契约 setMonthlyLimit） */
    fun setMonthlyLimit(yuanInput: String) {
        val cents = BudgetCalc.parseYuanToCents(yuanInput) ?: return
        viewModelScope.launch {
            budgetRepository.setMonthlyLimit(
                month = BudgetCalc.monthRange(now()).let {
                    java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.CHINA).format(java.util.Date(it.first))
                },
                monthlyLimitCents = cents, createdAt = now()
            )
        }
    }

    fun removeEntry(id: Long) {
        viewModelScope.launch { budgetRepository.removeEntry(id) }
    }

    // —— 0.4.2 自然语言记账：先解析成草稿给用户确认，再落库 ——

    private val draftState = MutableStateFlow<BudgetDraft?>(null)
    val draft: StateFlow<BudgetDraft?> = draftState

    private val draftLoading = MutableStateFlow(false)
    val isDraftLoading: StateFlow<Boolean> = draftLoading

    private val draftErrorText = MutableStateFlow("")
    val draftError: StateFlow<String> = draftErrorText

    /** 解析「午饭 32 元 昨天」这类一句话；AI 开着用 AI，失败自动回退本地规则 */
    fun parseDraft(text: String) {
        val input = text.trim()
        if (input.isEmpty() || draftLoading.value) return
        draftLoading.value = true
        draftErrorText.value = ""
        viewModelScope.launch {
            val enabled = settingsRepository.currentSnapshot().aiEnabled
            val result = nlParser.parse(input, now(), enabled)
            draftState.value = result
            if (result == null) draftErrorText.value = "没听出金额，试试「午饭 32 元」这样的说法"
            draftLoading.value = false
        }
    }

    fun clearDraft() {
        draftState.value = null
        draftErrorText.value = ""
    }

    /** 用户确认草稿后落库（日期用草稿里的「昨天/前天」换算结果） */
    fun confirmDraft(draft: BudgetDraft) {
        viewModelScope.launch {
            budgetRepository.addEntry(
                amountCents = draft.amountCents,
                isExpense = draft.isExpense,
                category = draft.category.take(10).ifBlank { "其他" },
                note = draft.note.take(100),
                spentAt = draft.spentAt
            )
            draftState.value = null
            checkAndNotify(draft.amountCents, draft.isExpense)
        }
    }

    /** 账单导入：按「金额 + 同分钟 + 备注」跳过库里已有的记录，返回真正写入的笔数 */
    fun importBills(bills: List<ImportedBill>, onDone: (imported: Int, duplicated: Int) -> Unit) {
        if (bills.isEmpty()) {
            onDone(0, 0)
            return
        }
        viewModelScope.launch {
            val existing = entries.value.map { Triple(it.amountCents, it.spentAt / 60_000L, it.note) }.toMutableSet()
            var imported = 0
            var duplicated = 0
            var expenseTotal = 0L
            bills.forEach { bill ->
                val key = Triple(bill.amountCents, bill.spentAt / 60_000L, bill.note)
                if (!existing.add(key)) {
                    duplicated++
                    return@forEach
                }
                budgetRepository.addEntry(
                    amountCents = bill.amountCents,
                    isExpense = bill.isExpense,
                    category = bill.category.take(10).ifBlank { "其他" },
                    note = bill.note.take(100),
                    spentAt = bill.spentAt
                )
                imported++
                if (bill.isExpense) expenseTotal += bill.amountCents
            }
            onDone(imported, duplicated)
            if (expenseTotal > 0) checkAndNotify(expenseTotal, true)
        }
    }

    /** AI 月度分析；失败回退本地文案（不落库，Dialog 展示） */
    fun requestAdvice(byCategory: List<BudgetAiAdvisor.BudgetCalcCategory>,
                      totalExpenseCents: Long, limitCents: Long?) {
        if (adviceLoading.value) return
        adviceLoading.value = true
        viewModelScope.launch {
            val month = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.CHINA)
                .format(java.util.Date(now()))
            val facts = BudgetAiAdvisor.MonthFacts(month, totalExpenseCents, limitCents, byCategory)
            advice.value = when {
                !settingsRepository.currentSnapshot().aiEnabled -> advisor.localFallback(facts)
                else -> when (val r = advisor.analyze(facts)) {
                    is AiResult.Success -> r.data
                    is AiResult.Failure -> advisor.localFallback(facts)
                }
            }
            adviceLoading.value = false
        }
    }

    /** 记账后超支检查：同日最多提醒一次（budget_alert_date 去重） */
    private fun checkAndNotify(justAddedCents: Long, isExpense: Boolean) {
        if (!isExpense) return
        viewModelScope.launch {
            val nowMillis = now()
            val (monthStart, monthEnd) = BudgetCalc.monthRange(nowMillis)
            val month = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.CHINA)
                .format(java.util.Date(monthStart))
            val expense = budgetRepository.sumByType(true, monthStart, monthEnd)
            val limit = budgetRepository.getMonthlyPlan(month)?.monthlyLimitCents
            if (BudgetCalc.statusOf(expense, limit) != BudgetCalc.BudgetStatus.OVER) return@launch
            val today = BudgetCalc.todayDateString(nowMillis)
            if (settingsRepository.currentSnapshot().budgetAlertDate == today) return@launch
            settingsRepository.setBudgetAlertDate(today)
            onAlert()
        }
    }
}
