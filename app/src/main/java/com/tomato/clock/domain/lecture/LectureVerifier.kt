package com.tomato.clock.domain.lecture

import com.tomato.clock.ai.AiClient
import com.tomato.clock.ai.AiModelSelection
import com.tomato.clock.ai.AiResult
import com.tomato.clock.ai.AiTaskProfile
import com.tomato.clock.ai.ChatContent
import com.tomato.clock.ai.ChatMessage
import com.tomato.clock.ai.ChatRequest
import com.tomato.clock.ai.ChatRole
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** 0.4.34：独立复算器抽象——生产环境用 AI 独立解一遍，单测可注入假实现。 */
fun interface LectureAnswerChecker {
    suspend fun solveAgain(problem: LectureProblem, model: AiModelSelection?): String?
}

/** 让模型不看参考答案独立求解一次，用于与教案参考答案比对。 */
class AiAnswerChecker(private val aiClient: AiClient) : LectureAnswerChecker {
    override suspend fun solveAgain(problem: LectureProblem, model: AiModelSelection?): String? {
        val prompt = buildString {
            appendLine("你是一位严谨的学科老师。请独立解出下面这道题，不要依赖任何外部答案。")
            appendLine("【题目】" + problem.normalizedText.take(1800))
            appendLine("【要求】")
            appendLine("1. 自己完整推演一遍，确保计算/推理正确。")
            appendLine("2. answer 只写最终答案，简短、可直接核对；若多解用逗号分隔；若题目条件不足请在 answer 写「条件不足，无法确定」。")
            appendLine("3. 只输出合法 JSON：{\"answer\":\"最终答案\"}")
        }
        val request = ChatRequest(
            messages = listOf(ChatMessage(ChatRole.USER, ChatContent.Text(prompt))),
            jsonMode = true,
            temperature = 0.1,
            maxTokens = 700,
            profile = AiTaskProfile.REASONING,
            modelSelection = model
        )
        return when (val r = runCatching { aiClient.completeJsonObject(request) }.getOrNull()) {
            is AiResult.Success -> r.data["answer"]?.jsonPrimitive?.contentOrNull?.trim()
            else -> null
        }
    }
}

/**
 * 0.4.34：答案独立复算校验。
 * 主流程先用模型独立解一遍（不看参考答案），再用这里的纯规则与教案参考答案比对：
 *  - 归一化文本完全一致 → MATCH
 *  - 数值集合一致（容差）、选择题字母一致、表达式在多个采样点取值一致 → MATCH
 *  - 数值或表达式取值明确冲突 → MISMATCH
 *  - 其他无法判断的表述差异 → UNKNOWN（不误报）
 */
enum class LectureVerifyStatus { MATCH, MISMATCH, UNKNOWN }

data class LectureVerifyResult(
    val status: LectureVerifyStatus,
    val note: String = "",
    val secondAnswer: String = ""
)

object LectureVerifier {

    private val NUM = Regex("""-?\d+(?:\.\d+)?""")
    private val EXPR_CHARS = Regex("""^[0-9a-zA-Z+\-*/^().\s]+$""")

    fun verify(reference: String, second: String): LectureVerifyResult {
        val a = reference.trim()
        val b = second.trim()
        if (a.isBlank() || b.isBlank()) {
            return LectureVerifyResult(LectureVerifyStatus.UNKNOWN, "缺少答案，未完成校验", b)
        }
        val na = normalize(a)
        val nb = normalize(b)
        if (na == nb) {
            return LectureVerifyResult(LectureVerifyStatus.MATCH, "独立复算与参考答案一致", b)
        }
        // 选择题字母
        if (na.length == 1 && nb.length == 1 && na[0] in 'a'..'d' && nb[0] in 'a'..'d') {
            return LectureVerifyResult(LectureVerifyStatus.MISMATCH, "复算得到选项 ${nb.uppercase()}，参考答案为 ${na.uppercase()}", b)
        }
        // 无解类同义表述
        val noSolution = setOf("无解", "无实数解", "没有解", "空集", "无实根", "没有实数解")
        if (na in noSolution && nb in noSolution) return LectureVerifyResult(LectureVerifyStatus.MATCH, "独立复算与参考答案一致", b)
        if ((na in noSolution) xor (nb in noSolution)) {
            return LectureVerifyResult(LectureVerifyStatus.MISMATCH, "一方认为无解，另一方给出有解，请核对", b)
        }
        // 函数/表达式等价性（含 x 的表达式多点采样比较）
        if (expressionsEquivalent(a, b)) {
            return LectureVerifyResult(LectureVerifyStatus.MATCH, "独立复算与参考答案等价", b)
        }
        // 数值集合比较（容差）
        val fa = NUM.findAll(a.replace(" ", "")).mapNotNull { it.value.toDoubleOrNull() }.toList()
        val fb = NUM.findAll(b.replace(" ", "")).mapNotNull { it.value.toDoubleOrNull() }.toList()
        if (fa.isNotEmpty() && fb.isNotEmpty()) {
            if (fa.size == fb.size && sameNumbers(fa.sorted(), fb.sorted())) {
                return LectureVerifyResult(LectureVerifyStatus.MATCH, "独立复算数值与参考答案一致", b)
            }
            if (fa.size == fb.size) {
                return LectureVerifyResult(LectureVerifyStatus.MISMATCH, "复算得 $b，参考答案为 $a，请核对", b)
            }
            // 数值个数不同也可能是 ±、集合等写法差异：当无法判断，不误报
            if (fa.size == 1 && fb.size == 1) {
                return LectureVerifyResult(LectureVerifyStatus.MISMATCH, "复算得 $b，参考答案为 $a，请核对", b)
            }
        }
        return LectureVerifyResult(LectureVerifyStatus.UNKNOWN, "答案表述不同，未能自动比对，请结合推导核对", b)
    }

    internal fun normalize(raw: String): String {
        var s = raw.trim().lowercase()
        s = s.replace(Regex("""^(最终)?答案\s*[:：]?"""), "")
        s = s.replace(Regex("""^(答)\s*[:：]?"""), "")
        s = s.replace("$", "").replace("\\", "")
        s = s.replace("−", "-").replace("－", "-").replace("×", "*").replace("÷", "/")
        s = s.replace("（", "(").replace("）", ")").replace("，", ",").replace("、", ",")
        s = s.replace("；", ";").replace("：", ":")
        s = s.replace(Regex("""\s+"""), "")
        s = s.trimEnd('.', '。', ';', '；', ',', '，')
        return s
    }

    internal fun expressionsEquivalent(a: String, b: String): Boolean {
        val ea = stripXPrefix(a)
        val eb = stripXPrefix(b)
        if (ea.isBlank() || eb.isBlank()) return false
        if (!EXPR_CHARS.matches(ea) || !EXPR_CHARS.matches(eb)) return false
        if (!ea.any { it.isLetter() } && !eb.any { it.isLetter() }) return false
        val samples = doubleArrayOf(-2.0, -0.5, 0.7, 1.3, 2.1, 3.7)
        var compared = 0
        for (x in samples) {
            val va = MathExpression.evaluate(ea, x) ?: return false
            val vb = MathExpression.evaluate(eb, x) ?: return false
            if (!va.isFinite() || !vb.isFinite()) continue
            if (Math.abs(va - vb) > 1e-4 * maxOf(1.0, Math.abs(va), Math.abs(vb))) return false
            compared++
        }
        return compared >= 4
    }

    private fun stripXPrefix(s: String): String = s.removePrefix("x=").trim()

    private fun sameNumbers(a: List<Double>, b: List<Double>): Boolean =
        a.zip(b).all { (x, y) -> Math.abs(x - y) <= 1e-6 * maxOf(1.0, Math.abs(x), Math.abs(y)) }
}
