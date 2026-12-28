package com.tomato.clock.domain.clarify

import com.tomato.clock.data.repository.ChatScope

/**
 * 2026-12-27 v10.1 自动触发规则（纯函数，可单测）：
 * 不是所有输入都要追问——只在「明显缺关键信息」时才弹追问卡，避免打扰。
 * 各 AI 的入口（待办 AI、学科 AI、管家 AI、目标 AI）共用同一套判定。
 */
object ClarifyTrigger {

    /** 聊天 scope → 追问场景 */
    fun sceneFor(scopeType: Int): ClarifyScene = when (scopeType) {
        ChatScope.TODO -> ClarifyScene.TODO_CREATE
        ChatScope.SUBJECT -> ClarifyScene.SUBJECT_STUDY
        ChatScope.GOAL -> ClarifyScene.GOAL_REPLAN
        ChatScope.BUDGET -> ClarifyScene.GENERAL
        else -> ClarifyScene.BUTLER_REVIEW
    }

    fun shouldAsk(scene: ClarifyScene, text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        // 已选技能/命令 token 或明确的终端指令不走追问
        if (t.startsWith("/")) return false
        return when (scene) {
            // 待办：没有时间线索且描述过短
            ClarifyScene.TODO_CREATE -> t.length < 20 && !hasTimeHint(t)
            // 学科：在求学习方案，但没说自己什么水平
            ClarifyScene.SUBJECT_STUDY -> asksForStudy(t) && !hasLevelHint(t)
            // 目标重排有专属追问对话框，这里不重复拦
            ClarifyScene.GOAL_REPLAN -> false
            // 管家：只在极短输入时追问
            ClarifyScene.BUTLER_REVIEW -> t.length < 6
            ClarifyScene.GENERAL -> false
        }
    }

    fun hasTimeHint(text: String): Boolean = TIME_HINTS.any { text.contains(it) }

    fun hasLevelHint(text: String): Boolean = LEVEL_HINTS.any { text.contains(it) }

    fun asksForStudy(text: String): Boolean = STUDY_HINTS.any { text.contains(it) }

    /** 把追问回答拼回原始输入，交给下游 AI */
    fun enrich(originalInput: String, state: ClarifyState): String {
        if (state.history.isEmpty()) return originalInput
        return buildString {
            append(originalInput.trim())
            append("\n补充信息：")
            state.history.forEach { append("\n- ${it.question} ${it.answer}") }
        }
    }

    private val TIME_HINTS = listOf(
        "今天", "明天", "后天", "本周", "这周", "下周", "周末", "周一", "周二", "周三", "周四", "周五",
        "分钟", "小时", "点钟", "截止", "之前", "每天", "上午", "下午", "晚上", "月底", "月初"
    )
    private val LEVEL_HINTS = listOf(
        "入门", "零基础", "刚学", "基础", "初级", "中级", "高级", "精通", "考试", "考研", "期末",
        "期中", "四级", "六级", "熟练", "有经验"
    )
    private val STUDY_HINTS = listOf(
        "怎么学", "如何学", "学习", "规划", "计划", "复习", "备考", "提升", "入门", "路线", "大纲"
    )
}
