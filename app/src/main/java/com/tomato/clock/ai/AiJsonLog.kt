package com.tomato.clock.ai

import android.content.Context
import android.util.Log
import java.io.File

/**
 * 0.4.47：AI JSON 失败样本记录（降级依据）。
 * 每条记录包含：任务类型、模型、错误模式、是否降级、原始输出片段。
 * 同时写入 Logcat（tag=AiJsonLog）与 app filesDir/ai_json_failures.log，便于真机排查。
 */
object AiJsonLog {

    @Volatile
    private var logFile: File? = null

    fun init(context: Context) {
        runCatching {
            logFile = File(context.applicationContext.filesDir, "ai_json_failures.log")
        }
    }

    fun record(
        task: String,
        model: String,
        errorKind: String,
        detail: String,
        raw: String,
        degraded: Boolean = false
    ) {
        val safeRaw = raw.replace(Regex("\\s+"), " ").take(6000)
        val line = buildString {
            append("t=").append(System.currentTimeMillis())
            append(" task=").append(task)
            append(" model=").append(model.ifBlank { "unknown" })
            append(" error=").append(errorKind.ifBlank { "unknown" })
            append(" degraded=").append(degraded)
            append(" detail=").append(detail.replace(Regex("\\s+"), " ").take(300))
            append(" raw=").append(safeRaw)
        }
        runCatching { Log.w("AiJsonLog", line.take(1800)) }
        runCatching {
            val f = logFile ?: return@runCatching
            if (f.exists() && f.length() > 512 * 1024) f.writeText("")
            f.appendText(line + "\n")
        }
    }
}
