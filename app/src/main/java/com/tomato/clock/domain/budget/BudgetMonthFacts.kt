package com.tomato.clock.domain.budget

import com.tomato.clock.data.db.BudgetEntryEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 0.4.9：预算 AI 的月度账单事实。
 * 与以前「只截最近 25 笔」不同：这里把当月的每一笔账单都按时间倒序列出，
 * 不截断备注，供预算 AI / @预算AI 查找任意一笔流水。
 */
object BudgetMonthFacts {

    /** 纯函数：给定本月账单与限额，渲染完整事实文本（不含末尾的【任务】段）。 */
    fun details(monthKey: String, entries: List<BudgetEntryEntity>, limitCents: Long): String {
        val ordered = entries.sortedByDescending { it.spentAt }
        val expense = ordered.filter { it.isExpense }.sumOf { it.amountCents }
        val income = ordered.filter { !it.isExpense }.sumOf { it.amountCents }
        val sb = StringBuilder()
        sb.append("【预算 AI 当前数据 · $monthKey】")
        sb.append("\n本月支出 ¥${BudgetCalc.centsToYuanDisplay(expense)}，收入 ¥${BudgetCalc.centsToYuanDisplay(income)}，共 ${ordered.size} 笔记录")
        if (limitCents > 0) {
            val remaining = (limitCents - expense).coerceAtLeast(0L)
            sb.append("；月度限额 ¥${BudgetCalc.centsToYuanDisplay(limitCents)}，剩余 ¥${BudgetCalc.centsToYuanDisplay(remaining)}")
            if (expense > limitCents) sb.append("；已超支 ¥${BudgetCalc.centsToYuanDisplay(expense - limitCents)}")
        } else {
            sb.append("；尚未设置月度限额")
        }
        val byCat = ordered.filter { it.isExpense }.groupBy { it.category.ifBlank { "未分类" } }
            .map { (cat, list) -> Triple(cat, list.sumOf { it.amountCents }, list.size) }
            .sortedByDescending { it.second }
        sb.append("\n本月支出分类：")
        sb.append(if (byCat.isEmpty()) "暂无" else byCat.joinToString("；") { "${it.first} ¥${BudgetCalc.centsToYuanDisplay(it.second)}（${it.third} 笔）" })
        sb.append("\n本月全部账单明细（按时间倒序，共 ${ordered.size} 笔，全部列出无省略）：")
        if (ordered.isEmpty()) {
            sb.append("\n暂无记录")
        } else {
            val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
            ordered.forEach { e ->
                sb.append("\n").append(fmt.format(Date(e.spentAt)))
                sb.append("｜").append(if (e.isExpense) "支出" else "收入")
                sb.append("｜¥").append(BudgetCalc.centsToYuanDisplay(e.amountCents))
                sb.append("｜").append(e.category.ifBlank { "未分类" })
                if (e.note.isNotBlank()) sb.append("｜").append(e.note.replace("\n", " ").replace("｜", "/"))
            }
        }
        return sb.toString()
    }
}
