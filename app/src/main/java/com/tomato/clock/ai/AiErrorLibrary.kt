package com.tomato.clock.ai

import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.pow

/**
 * 0.4.61：AI 错误库（按「任务 + 错误类型」去重持久化）。
 *
 * 备课等长耗时步骤每次失败都会触发自动重试，同类错误反复出现会白白占用大量时间。
 * 这里把每次可识别的错误（JSON 解析失败、schema 校验失败、输出需自动修复、超时）
 * 归类成稳定的 errorKey 存入错误库：
 *  - 同一任务下的同一类错误只保留一条记录，重复出现只累加次数，不重复入库；
 *  - 下次执行同一任务前先读取错误库，把「历史易错提醒」注入提示词，让模型先规避；
 *  - 记录同时写入 filesDir/ai_error_library.jsonl，重启后仍生效。
 *
 * 0.4.62 淘汰与进化机制：
 *  - 时间衰减：按 90 天半衰期对久未命中的指纹自动降权（排序靠后、权重过低或长期已修复会被清理）；
 *  - 已修复标记：模型升级后连续多次注入提示仍未再出现 → 标记 repaired，不再前置拦截；若再次出现自动复活；
 *  - 原始样本：同类错误保留最近 1–2 条不同的原始样本，方便后续分析；
 *  - 反向优化提示词：错误库积累到一定量后，统计最容易出错的字段，在提示词里主动预防。
 */
class AiErrorLibrary(
    private val file: File? = null,
    private val now: () -> Long = { System.currentTimeMillis() }
) {

    @Serializable
    data class Entry(
        val task: String,
        val key: String,
        val label: String,
        val hint: String,
        val count: Int = 1,
        val lastAt: Long = 0L,
        /** 兼容旧字段：最近一条原始错误样本 */
        val sample: String = "",
        /** 0.4.62：保留最近 1–2 条不同的原始错误样本，方便后续分析 */
        val samples: List<String> = emptyList(),
        /** 0.4.62：最近一次出现时的模型 */
        val model: String = "",
        /** 0.4.62：模型升级后连续注入但未再出现的次数；达到阈值标记已修复 */
        val missStreak: Int = 0,
        /** 0.4.62：模型升级后不再出现 → 已修复，不再前置拦截 */
        val repaired: Boolean = false
    )

    /** 一次错误识别的结果：稳定 key + 可读标签 + 下次如何规避 */
    data class Detection(val key: String, val label: String, val hint: String)

    private data class FieldRule(val field: String, val advice: String)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val entries = LinkedHashMap<String, Entry>()
    private var loaded = false

    private fun Entry.normalized(): Entry {
        val merged = (samples.ifEmpty { if (sample.isNotBlank()) listOf(sample) else emptyList() })
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .takeLast(MAX_SAMPLES)
        return copy(samples = merged, sample = merged.lastOrNull().orEmpty())
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val f = file ?: return
        if (!f.exists()) return
        runCatching {
            f.readLines().forEach { line ->
                if (line.isBlank()) return@forEach
                val e = runCatching { json.decodeFromString<Entry>(line) }.getOrNull() ?: return@forEach
                if (e.task.isNotBlank() && e.key.isNotBlank()) entries[e.task + "|" + e.key] = e.normalized()
            }
        }
    }

    private fun saveLocked() {
        val f = file ?: return
        // 0.4.65：落盘（序列化 + 写文件）移到后台单线程执行——写按序排队、最后快照生效，
        // record/promptHints 在主线程只操作内存，生成期间不再反复同步写整库文件
        val snapshot = entries.values.toList()
        ioExecutor.execute {
            runCatching {
                f.parentFile?.mkdirs()
                f.writeText(snapshot.joinToString("\n") { json.encodeToString(it) })
            }
        }
    }

    private val ioExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "AiErrorLibrary-IO").apply { isDaemon = true }
    }

    /** 0.4.65：等待排队中的落盘写全部完成（测试与进程退出前调用）。 */
    fun flush() {
        runCatching { ioExecutor.submit({}).get() }
    }

    /** 单个条目的时间衰减权重：90 天半衰期，越久未命中权重越低。 */
    fun weightOf(entry: Entry, nowMs: Long = now()): Double =
        decayedWeight(entry.count, entry.lastAt, nowMs)

    /** 清理：已修复且 30 天未再出现、或衰减权重过低（久远小样本）的条目物理淘汰，避免只进不出。 */
    private fun pruneLocked(nowMs: Long) {
        val drop = entries.values.filter { e ->
            val age = nowMs - e.lastAt
            val weight = decayedWeight(e.count, e.lastAt, nowMs)
            (e.repaired && age > REPAIRED_KEEP_MS) || weight < MIN_RETAIN_WEIGHT
        }.map { it.task + "|" + it.key }.toSet()
        if (drop.isEmpty()) return
        drop.forEach { entries.remove(it) }
    }

    /** 入库；同一任务 + key 视为同一类错误，只累加次数，不新增条目。 */
    fun record(
        task: String,
        key: String,
        label: String,
        hint: String,
        sample: String = "",
        model: String = ""
    ) {
        if (task.isBlank() || key.isBlank()) return
        val model = normalizeModel(model)
        val count: Int
        synchronized(this) {
            ensureLoaded()
            val id = task + "|" + key
            val old = entries[id]
            val clean = sample.replace(Regex("\\s+"), " ").trim().take(400)
            val mergedSamples = (old?.samples.orEmpty() + if (clean.isNotEmpty()) listOf(clean) else emptyList())
                .map { it.trim() }.filter { it.isNotEmpty() }.distinct().takeLast(MAX_SAMPLES)
            count = (old?.count ?: 0) + 1
            entries[id] = Entry(
                task = task,
                key = key,
                label = label,
                hint = hint,
                count = count,
                lastAt = now(),
                sample = mergedSamples.lastOrNull().orEmpty(),
                samples = mergedSamples,
                // 模型升级后首次复现 → 更新为当前模型并复活，missStreak 清零
                model = model.ifBlank { old?.model.orEmpty() },
                missStreak = 0,
                repaired = false
            )
            pruneLocked(now())
            if (entries.size > MAX_ENTRIES) {
                val keep = entries.values
                    .sortedWith(
                        compareBy<Entry> { if (it.repaired) 1 else 0 }
                            .thenByDescending { decayedWeight(it.count, it.lastAt, now()) }
                            .thenByDescending { it.lastAt }
                    )
                    .take(KEEP_ENTRIES)
                entries.clear()
                keep.forEach { entries[it.task + "|" + it.key] = it }
            }
            saveLocked()
        }
        runCatching { Log.w("AiErrorLibrary", "record task=$task type=$key count=$count") }
    }

    /** 智能识别一组 schema 校验问题（同一次里重复的同类问题只记一次）。 */
    fun recordIssues(task: String, issues: List<String>, sample: String = "", model: String = "") {
        issues.mapNotNull { detectIssue(it) }.distinctBy { it.key }.forEach {
            record(task, it.key, it.label, it.hint, sample, model)
        }
    }

    fun recordParseFailure(task: String, errorKind: String, sample: String = "", model: String = "") {
        val d = detectParse(errorKind)
        record(task, d.key, d.label, d.hint, sample, model)
    }

    fun recordTimeout(task: String, sample: String = "", model: String = "") {
        val d = detectParse("timeout")
        record(task, d.key, d.label, d.hint, sample, model)
    }

    fun recordRepairs(task: String, repairs: List<String>, sample: String = "", model: String = "") {
        repairs.mapNotNull { detectRepair(it) }.distinctBy { it.key }.forEach {
            record(task, it.key, it.label, it.hint, sample, model)
        }
    }

    /** 0.4.64：哨兵模型名（auto / 「自动选择模型」）不落库、不参与已修复判定——它不是真实模型。 */
    private fun normalizeModel(model: String): String =
        model.trim().takeUnless { it.isBlank() || it.equals("自动选择模型", ignoreCase = true) }.orEmpty()

    /**
     * 某任务的历史易错提醒（按衰减权重、最近时间排序）；
     * 错误库积累到一定量后，额外附带「高频易错字段·主动预防」段落。无内容返回空串。
     */
    fun promptHints(task: String, model: String = "", max: Int = 4): String {
        val nowMs = now()
        val realModel = normalizeModel(model)
        return synchronized(this) {
            ensureLoaded()
            var mutated = false
            // 0.4.62：模型升级后连续注入仍未复发 → 标记已修复，不再前置拦截
            // 0.4.64：只有拿到真实模型名才做已修复判定；auto（哨兵名）不再把历史条目误标为已修复
            if (realModel.isNotBlank()) {
                entries.keys.toList().forEach { id ->
                    val e = entries[id] ?: return@forEach
                    if (e.task != task || e.repaired) return@forEach
                    if (e.model.isNotBlank() && !e.model.equals(realModel, ignoreCase = true)) {
                        val streak = e.missStreak + 1
                        entries[id] = if (streak >= REPAIR_CONFIRM_RUNS) {
                            e.copy(missStreak = streak, repaired = true)
                        } else {
                            e.copy(missStreak = streak)
                        }
                        mutated = true
                    }
                }
            }
            pruneLocked(nowMs)
            if (mutated) saveLocked()

            val active = entries.values.filter { !it.repaired }
            val taskEntries = active.filter { it.task == task }
                .map { it to weightOf(it, nowMs) }
                .filter { it.second >= MIN_HINT_WEIGHT }
                .sortedWith(compareByDescending<Pair<Entry, Double>> { it.second }.thenByDescending { it.first.lastAt })
                .take(max)
                .map { it.first }
            val prevention = preventionBlock(active, nowMs)
            buildString {
                if (taskEntries.isNotEmpty()) {
                    append("\n\n【历史易错库提醒·").append(taskLabel(task)).append("（同类错误已去重，共 ")
                        .append(taskEntries.size).append(" 类）】\n")
                    append("以下错误在以前同类任务中反复出现，本次开始前先逐条规避，不要重复犯错：\n")
                    taskEntries.forEachIndexed { i, e ->
                        val weight = weightOf(e, nowMs)
                        append(i + 1).append(". ").append(e.label)
                            .append("（已出现 ").append(e.count).append(" 次")
                        if (weight < e.count - 0.05) {
                            append("；90 天未命中已降权至 ").append(round1(weight))
                        }
                        append("）：").append(e.hint).append("\n")
                    }
                }
                if (prevention.isNotBlank()) {
                    if (isNotEmpty()) append("\n")
                    append(prevention)
                }
            }
        }
    }

    /** 高频易错字段统计（按衰减权重降序），供测试与后续分析使用。 */
    fun fieldStats(nowMs: Long = now()): List<Pair<String, Double>> = synchronized(this) {
        ensureLoaded()
        entries.values.filter { !it.repaired }
            .groupBy { fieldRuleFor(it.key).field }
            .map { (field, list) -> field to list.sumOf { weightOf(it, nowMs) } }
            .sortedByDescending { it.second }
    }

    /** 错误库积累到一定量后，反向统计高频易错字段并输出「主动预防」提示。 */
    private fun preventionBlock(active: List<Entry>, nowMs: Long): String {
        if (active.isEmpty()) return ""
        val totalWeight = active.sumOf { weightOf(it, nowMs) }
        if (totalWeight < PREVENTION_MIN_WEIGHT) return ""
        data class Agg(val field: String, val advice: String, var weight: Double = 0.0, var count: Int = 0)
        val map = LinkedHashMap<String, Agg>()
        active.forEach { e ->
            val rule = fieldRuleFor(e.key)
            val agg = map.getOrPut(rule.field) { Agg(rule.field, rule.advice) }
            agg.weight += weightOf(e, nowMs)
            agg.count += e.count
        }
        val top = map.values
            .sortedWith(compareByDescending<Agg> { it.weight }.thenByDescending { it.count })
            .take(3)
        return buildString {
            append("【高频易错字段·主动预防（按错误库历史统计）】\n")
            append("以下字段历史上最容易出错，输出前请优先逐项自检：\n")
            top.forEachIndexed { i, a ->
                append(i + 1).append(". ").append(a.field).append("（累计 ").append(a.count)
                    .append(" 次）：").append(a.advice).append("\n")
            }
        }
    }

    fun entries(task: String? = null): List<Entry> = synchronized(this) {
        ensureLoaded()
        entries.values.filter { task == null || it.task == task }
            .sortedWith(
                compareByDescending<Entry> { decayedWeight(it.count, it.lastAt, now()) }
                    .thenByDescending { it.lastAt }
            )
    }

    /** 测试 / 重置用：清空内存与磁盘记录。 */
    fun clear() {
        synchronized(this) {
            entries.clear()
            loaded = true
            val f = file
            if (f != null) {
                // 0.4.65：先等挂起的后台落盘写完成再删文件，避免队列里的旧快照把文件复活
                flush()
                if (f.exists()) runCatching { f.delete() }
            }
        }
    }

    companion object {
        /** 90 天半衰期：超过 90 天未命中的指纹权重减半，继续变久继续衰减 */
        const val DECAY_PERIOD_MS: Long = 90L * 24 * 60 * 60 * 1000
        /** 模型升级后连续注入 N 次仍未复发 → 标记为「已修复」 */
        const val REPAIR_CONFIRM_RUNS: Int = 2
        /** 已修复条目保留观察 30 天后再淘汰（仍保留样本便于分析） */
        const val REPAIRED_KEEP_MS: Long = 30L * 24 * 60 * 60 * 1000
        /** 加权权重低于该值视为久远小样本，物理淘汰 */
        const val MIN_RETAIN_WEIGHT: Double = 0.08
        /** 低于该权重的条目不再注入提示词（只留在库里做样本分析） */
        const val MIN_HINT_WEIGHT: Double = 0.1
        /** 错误库累计加权次数达到该阈值，开始输出高频字段主动预防 */
        const val PREVENTION_MIN_WEIGHT: Double = 4.0
        private const val MAX_SAMPLES = 2
        private const val MAX_ENTRIES = 80
        private const val KEEP_ENTRIES = 60

        /** 90 天半衰期衰减权重（纯函数便于单测） */
        fun decayedWeight(count: Int, lastAt: Long, nowMs: Long): Double {
            if (count <= 0) return 0.0
            val age = (nowMs - lastAt).coerceAtLeast(0L).toDouble()
            if (age <= 0.0) return count.toDouble()
            return count * 0.5.pow(age / DECAY_PERIOD_MS)
        }

        private fun round1(v: Double): String {
            val r = kotlin.math.round(v * 10.0) / 10.0
            return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
        }

        fun fileIn(context: android.content.Context): File =
            File(context.applicationContext.filesDir, "ai_error_library.jsonl")

        fun taskLabel(task: String): String = when (task) {
            "normalize" -> "规范题"
            "outline" -> "整课大纲"
            "stepOne" -> "第 1 步分镜"
            "continue" -> "续写分镜"
            else -> task
        }

        private val FIELD_RULES: List<Pair<String, FieldRule>> = listOf(
            "outline" to FieldRule(
                "outline",
                "outline 数组至少 5 步，每步 title 非空且不重复，并带 seconds、keyPoint。"
            ),
            "step_title" to FieldRule("title", "每个 step 的 title 必填且与大纲对应标题一致。"),
            "outline_title" to FieldRule("title", "大纲与分镜的 title 互不重复、清晰概括本步。"),
            "step_narration" to FieldRule("narration", "每个 step 的 narration 必填，60–140 字口语稿。"),
            "steps_" to FieldRule("steps", "steps 按本次要求的步数与标题完整输出，不能为空或漏步。"),
            "parse_" to FieldRule(
                "JSON 格式",
                "只输出合法 JSON 对象：双引号、无尾逗号、完整闭合，不要解释或 Markdown 围栏。"
            ),
            "repair_" to FieldRule(
                "JSON 格式",
                "直接输出干净 JSON，避免尾逗号 / 单引号 / Python 字面量 / 未转义换行。"
            ),
            "timeout" to FieldRule("输出篇幅", "精简措辞、避免重复，控制单次输出长度防止超时。"),
            "normalize_" to FieldRule("normalizedText", "规范题必须给出非空 normalizedText（完整题干）。"),
            "followup_" to FieldRule("say", "追问回答必须带非空 say。"),
            "variant_" to FieldRule("question/answer/hint", "变式题必须给全 question、answer、hint。")
        )

        private fun fieldRuleFor(key: String): FieldRule =
            FIELD_RULES.firstOrNull { key.startsWith(it.first) || key.contains(it.first) }?.second
                ?: FieldRule("JSON 字段", "严格按约定字段名与类型输出，不要缺字段或改字段名。")

        private val PARSE_KIND_IN_ISSUE = Regex("""无法解析为合法 JSON（([^）]+)）""")

        /** 把 schema 校验问题归类成稳定的错误类型。 */
        fun detectIssue(issue: String): Detection? {
            val s = issue.trim()
            if (s.isEmpty()) return null
            PARSE_KIND_IN_ISSUE.find(s)?.let { return detectParse(it.groupValues[1]) }
            return when {
                s.startsWith("缺少非空字段 normalizedText") || s.contains("AI 未返回规范题目") ->
                    Detection(
                        "normalize_missing_text",
                        "规范题缺少 normalizedText",
                        "必须返回非空字符串字段 normalizedText（完整规范的题干），不要把题干放到其他字段或留空。"
                    )
                s.contains("approaches 必须是数组") ->
                    Detection("normalize_approaches_type", "approaches 类型不对", "approaches 必须是数组，每项为 {name, idea, keySteps, caution} 对象。")
                s.contains("缺少 outline 数组") ->
                    Detection(
                        "outline_missing",
                        "未返回 outline 数组",
                        "必须返回 outline 数组，至少 3 步且每步有非空 title、seconds、keyPoint，不要只返回 steps 或文字说明。"
                    )
                s.contains("outline 有效步骤不足") ->
                    Detection(
                        "outline_steps_too_few",
                        "整课大纲有效步骤不足 3 条",
                        "outline 至少写 5 步，每步都要有非空的 title；不要省略步骤，不要提前结束输出。"
                    )
                s.contains("outline 步骤标题存在重复") ->
                    Detection("outline_title_duplicate", "整课大纲步骤标题重复", "每步 title 必须互不重复，按讲课顺序写出不同环节的名字。")
                s.contains("outline 必须是数组") ->
                    Detection("outline_type", "outline 不是数组", "outline 必须是数组，每项是包含 title 的对象。")
                s.contains("缺少 steps 数组") ->
                    Detection(
                        "steps_missing",
                        "未返回 steps 数组",
                        "必须返回 steps 数组，每一步都要有非空 title 与 narration；不要只输出大纲或解释。"
                    )
                s.contains("steps 有效步骤不足") || s.contains("steps 为空") || s.contains("steps 为空或每步缺少") ->
                    Detection(
                        "steps_too_few",
                        "有效分镜步骤数量不足",
                        "本次要求的每一步分镜都要完整写出（title、narration 非空），不要返回空 steps 或漏写步骤。"
                    )
                s.contains("缺少非空 title") ->
                    Detection("step_title_blank", "分镜步骤缺少 title", "每个 step 都必须带非空 title，且与大纲中该步标题一致。")
                s.contains("缺少非空 narration") ->
                    Detection("step_narration_blank", "分镜步骤缺少 narration", "每个 step 都必须带非空 narration（60–140 字可直接朗读的口语稿），不要留空。")
                s.contains("steps 必须是对象") || s.contains("steps[") && s.contains("必须是对象") ->
                    Detection("steps_type", "steps 元素不是对象", "steps 数组的每个元素都必须是 JSON 对象，不能是字符串或数组。")
                s.contains("缺少非空字段 say") ->
                    Detection("followup_missing_say", "追问缺少 say", "必须返回非空 say 字段（口语回答）。")
                s.contains("question") && s.contains("缺少非空字段") ->
                    Detection("variant_missing_field", "变式题缺字段", "必须返回非空 question、answer、hint。")
                else -> null
            }
        }

        /** 把 JSON 解析/请求错误归类成稳定的错误类型。 */
        fun detectParse(errorKind: String): Detection {
            val k = errorKind.trim().lowercase().ifBlank { "not_json" }
            return when (k) {
                "empty_content" -> Detection(
                    "parse_empty_content",
                    "输出为空（empty_content）",
                    "直接输出完整 JSON 对象；不要只返回空内容或思考过程。"
                )
                "truncated" -> Detection(
                    "parse_truncated",
                    "JSON 输出被截断（truncated）",
                    "控制篇幅、精简措辞与重复内容，确保 JSON 花括号完整闭合（尤其是 steps/cues 数组）。"
                )
                "trailing_comma" -> Detection(
                    "parse_trailing_comma",
                    "JSON 有多余尾逗号（trailing_comma）",
                    "数组/对象最后一个元素后面不要写逗号。"
                )
                "single_quote" -> Detection(
                    "parse_single_quote",
                    "JSON 使用单引号（single_quote）",
                    "所有键名和字符串都必须用双引号包裹。"
                )
                "python_literal" -> Detection(
                    "parse_python_literal",
                    "JSON 出现 Python 字面量（python_literal）",
                    "布尔/null 只能写 true、false、null，不要写 True、False、None。"
                )
                "unescaped_newline" -> Detection(
                    "parse_unescaped_newline",
                    "字符串内有未转义换行（unescaped_newline）",
                    "字符串里的换行必须写成 \\n，不要直接换行。"
                )
                "timeout" -> Detection(
                    "timeout",
                    "请求超时",
                    "输出尽量精炼、避免冗长重复与多余解释，减少单次生成耗时。"
                )
                else -> Detection(
                    "parse_not_json",
                    "输出不是合法 JSON",
                    "只输出一个合法 JSON 对象：不要解释文字、不要 Markdown 代码围栏、不要调用工具。"
                )
            }
        }

        private fun detectRepair(repair: String): Detection? {
            val r = repair.trim().lowercase()
            if (r.isEmpty() || r == "repaired") return null
            val base = detectParse(r)
            return Detection("repair_$r", "输出需要自动修复（${r}）", base.hint)
        }
    }
}
