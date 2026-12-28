package com.tomato.clock.domain.goal

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 2026-12-27 v9 学习周报（纯函数，可单测）：
 * 数据层（完成率 / 时长偏差 / 掌握度 / 重排次数）已经齐全，这里只做聚合与展示文案。
 */
object WeeklyReportBuilder {

    /** 本周统计口径的一行待办 */
    data class TodoStat(
        val status: Int,
        val estimatedMinutes: Int,
        val startTime: Long?,
        val completedAt: Long?
    )

    data class PointStat(
        val name: String,
        val mastery: Int,
        val effective: Int,
        val lastReviewedAt: Long
    )

    data class Stats(
        val weekStart: Long,
        val weekEnd: Long,
        val plannedCount: Int,
        val doneCount: Int,
        val estimatedMinutes: Int,
        val actualMinutes: Int,
        val focusCount: Int,
        val focusMinutes: Int,
        val avgMastery: Int,
        val reviewedCount: Int,
        val weakPoints: List<String>,
        val replanCount: Int
    ) {
        val completionRate: Int
            get() = if (plannedCount == 0) 0 else doneCount * 100 / plannedCount
        /** 时长偏差（分钟，正数=比预估更久） */
        val deviationMinutes: Int
            get() = actualMinutes - estimatedMinutes
    }

    fun build(
        weekStart: Long,
        weekEnd: Long,
        todos: List<TodoStat>,
        sessions: List<Int>,                 // 每段番茄的实际分钟数
        points: List<PointStat>,
        replanCount: Int
    ): Stats {
        val inWeek = todos.filter { t ->
            (t.startTime != null && t.startTime in weekStart until weekEnd) ||
                (t.completedAt != null && t.completedAt in weekStart until weekEnd)
        }
        val done = inWeek.filter { it.status == 2 }
        val estimated = inWeek.sumOf { it.estimatedMinutes.coerceAtLeast(0) }
        val actual = inWeek.sumOf { t ->
            val start = t.startTime
            val end = t.completedAt
            if (start != null && end != null && end > start) {
                ((end - start) / 60_000L).toInt().coerceIn(1, 480)
            } else {
                t.estimatedMinutes.coerceAtLeast(0)
            }
        }
        val focusMinutes = sessions.sumOf { it.coerceIn(0, 240) }
        val avgMastery = if (points.isEmpty()) 0 else points.sumOf { it.effective } / points.size
        val reviewed = points.count { it.lastReviewedAt in weekStart until weekEnd }
        val weak = points.filter { it.effective < 40 }.sortedBy { it.effective }
            .map { it.name }.take(3)
        return Stats(
            weekStart = weekStart,
            weekEnd = weekEnd,
            plannedCount = inWeek.size,
            doneCount = done.size,
            estimatedMinutes = estimated,
            actualMinutes = actual,
            focusCount = sessions.size,
            focusMinutes = focusMinutes,
            avgMastery = avgMastery,
            reviewedCount = reviewed,
            weakPoints = weak,
            replanCount = replanCount
        )
    }

    /** 本地模板（AI 不可用时直接展示 / 保存） */
    fun toMarkdown(stats: Stats, title: String = "学习周报"): String {
        val fmt = SimpleDateFormat("MM-dd", Locale.CHINA)
        val range = "${fmt.format(Date(stats.weekStart))} ~ ${fmt.format(Date(stats.weekEnd - 1))}"
        val dev = stats.deviationMinutes
        val devText = when {
            dev > 30 -> "实际耗时比预估多 $dev 分钟，预估偏乐观，下周可给同类任务留出缓冲。"
            dev < -30 -> "实际耗时比预估少 ${-dev} 分钟，说明掌握度比预期好，可以适当加量。"
            else -> "时长与预估基本吻合，计划颗粒度是合适的。"
        }
        return buildString {
            appendLine("# $title（$range）")
            appendLine()
            appendLine("## 一、完成情况")
            appendLine("- 计划任务 ${stats.plannedCount} 项，完成 ${stats.doneCount} 项，完成率 ${stats.completionRate}%")
            appendLine("- 番茄专注 ${stats.focusCount} 段，共 ${stats.focusMinutes} 分钟")
            appendLine("- $devText")
            appendLine()
            appendLine("## 二、知识点掌握度")
            appendLine("- 知识点平均有效掌握度 ${stats.avgMastery} 分，本周复习 ${stats.reviewedCount} 个")
            if (stats.weakPoints.isNotEmpty()) {
                appendLine("- 仍偏薄弱：${stats.weakPoints.joinToString("、")}，建议下周优先安排自测")
            } else {
                appendLine("- 暂无低于 40 分的薄弱知识点，节奏稳定。")
            }
            appendLine()
            appendLine("## 三、计划调整")
            appendLine("- 本周计划重排 ${stats.replanCount} 次")
            appendLine()
            appendLine("## 四、下周建议")
            when {
                stats.completionRate >= 80 -> appendLine("- 完成率很高，可以把每日预算提高 10-20 分钟，或挑战更难的知识点。")
                stats.completionRate >= 50 -> appendLine("- 完成率中等，建议把每日任务数减少 1 项，保证每项都做完。")
                else -> appendLine("- 完成率偏低，先把每日预算砍到一半，用「完成」代替「安排满」。")
            }
            if (stats.weakPoints.isNotEmpty()) appendLine("- 每天开头 10 分钟先做「${stats.weakPoints.first()}」的快速自测。")
        }
    }
}
