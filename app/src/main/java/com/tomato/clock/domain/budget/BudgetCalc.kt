package com.tomato.clock.domain.budget

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BudgetCalc {

    /** 预设类目（000 §4.2 category 枚举字符串来源；自定义类目允许任意 ≤10 字字符串） */
    val DEFAULT_CATEGORIES = listOf("餐饮", "学习资料", "交通", "日用", "娱乐", "其他")

    /**
     * 元字符串 → 分（Long）。非法/负数/超 3 位小数返回 null；"12.5"→1250、"12.50"→1250、"0.01"→1。
     * 0.4.68（E-231）：按字符串段解析，不再经 toDouble()*100——二进制浮点表示略小于真值时
     * toLong() 向下截断，"4.35"→434、"2.05"→204、"0.29"→28，金额系统性少记 1 分。
     */
    fun parseYuanToCents(input: String): Long? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val regex = Regex("""^\d+(\.\d{1,2})?$""")
        if (!regex.matches(trimmed)) return null
        val dot = trimmed.indexOf('.')
        val cents: Long = if (dot < 0) {
            (trimmed.toLongOrNull() ?: return null) * 100
        } else {
            val intPart = trimmed.substring(0, dot).toLongOrNull() ?: return null
            val frac = trimmed.substring(dot + 1)
            val fracCents = if (frac.length == 1) frac.toLong() * 10 else frac.toLong()
            // 12 位整数 × 100 在 Long 范围内（≤ 9.2e18），超长输入直接视为非法
            if (intPart > 9_000_000_000_000L) return null
            intPart * 100 + fracCents
        }
        return if (cents > 0) cents else null
    }

    /** 分 → 元显示字符串（"12.50"） */
    fun centsToYuanDisplay(cents: Long): String = "%.2f".format(cents / 100.0)

    /** 超支三态：OVER（支出≥限额）、NEAR（≥80%）、OK */
    enum class BudgetStatus { OVER, NEAR, OK }

    fun statusOf(expenseCents: Long, limitCents: Long?): BudgetStatus = when {
        limitCents == null || limitCents <= 0 -> BudgetStatus.OK
        expenseCents >= limitCents -> BudgetStatus.OVER
        expenseCents * 5 >= limitCents * 4 -> BudgetStatus.NEAR
        else -> BudgetStatus.OK
    }

    fun todayDateString(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(millis))

    /** 月起止（本地时区） */
    fun monthRange(millis: Long): Pair<Long, Long> {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(java.util.Calendar.DAY_OF_MONTH, 1)
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
        val start = cal.timeInMillis
        cal.add(java.util.Calendar.MONTH, 1)
        return start to cal.timeInMillis
    }
}
