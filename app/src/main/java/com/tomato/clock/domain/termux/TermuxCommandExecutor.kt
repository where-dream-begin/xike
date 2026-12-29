package com.tomato.clock.domain.termux

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 024 §3.1 单次命令执行结果；status ∈ ok|failed|termux_missing|timeout|rejected */
data class ExecResult(
    val status: String,
    val output: String,
    val durationMs: Long,
    val error: String? = null
)

/**
 * 024 §3.1 Termux 执行器：经 com.termux.RUN_COMMAND 意图调用 RunCommandService，
 * 以 PendingIntent 广播取回 [result] Bundle（stdout/stderr/exitCode），超时 15s。
 * 未安装 Termux → status=termux_missing（引导安装，不崩溃）。
 */
open class TermuxCommandExecutor(private val context: Context) {

    /** 经 <queries><package android:name="com.termux"/></queries> 可见性解析 */
    open fun isTermuxInstalled(): Boolean = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    } catch (e: Exception) {
        false
    }

    open suspend fun execute(command: String): ExecResult = execute(command, TIMEOUT_MS)

    /** 0.4.50：支持自定义超时（安装 adb / adb pair / pm grant 需要更长时间） */
    open suspend fun execute(command: String, timeoutMs: Long): ExecResult = withContext(Dispatchers.IO) {
        if (command.isBlank()) {
            return@withContext ExecResult("rejected", "", 0, "命令为空")
        }
        if (!isTermuxInstalled()) {
            return@withContext ExecResult(
                "termux_missing", "", 0,
                "未安装 Termux：请先在 F-Droid 或 GitHub 安装 Termux，并开启 allow-external-apps"
            )
        }
        val startedAt = SystemClock.elapsedRealtime()
        val action = RESULT_ACTION + "." + System.nanoTime()
        val deferred = CompletableDeferred<Bundle?>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val bundle: Bundle? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent?.getParcelableExtra(EXTRA_RESULT_BUNDLE, Bundle::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent?.getParcelableExtra(EXTRA_RESULT_BUNDLE)
                }
                if (!deferred.isCompleted) deferred.complete(bundle)
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // PendingIntent 由本应用签发；Termux 代发结果广播
                context.applicationContext.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_EXPORTED)
            } else {
                context.applicationContext.registerReceiver(receiver, IntentFilter(action))
            }
        } catch (e: Exception) {
            return@withContext ExecResult("failed", "", 0, "无法监听 Termux 结果：${e.message}")
        }
        try {
            val pending = PendingIntent.getBroadcast(
                context.applicationContext,
                action.hashCode(),
                Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val intent = Intent(ACTION_RUN_COMMAND).apply {
                setClassName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
                putExtra(EXTRA_COMMAND_PATH, TERMUX_BASH)
                putExtra(EXTRA_COMMAND_ARGUMENTS, arrayOf("-c", command))
                putExtra(EXTRA_WORKDIR, TERMUX_HOME)
                putExtra(EXTRA_BACKGROUND, true)
                putExtra(EXTRA_SESSION_ACTION, "0")
                putExtra(EXTRA_PENDING_INTENT, pending)
            }
            try {
                context.startService(intent)
            } catch (e: SecurityException) {
                return@withContext ExecResult(
                    "failed", "", SystemClock.elapsedRealtime() - startedAt,
                    "Termux 未授权 RUN_COMMAND：请在 Termux 中设置 allow-external-apps=true 并授予本应用 Termux 权限"
                )
            } catch (e: Exception) {
                return@withContext ExecResult(
                    "failed", "", SystemClock.elapsedRealtime() - startedAt,
                    "无法启动 Termux 服务：${e.message}"
                )
            }
            val bundle = withTimeoutOrNull(timeoutMs) { deferred.await() }
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            if (bundle == null) {
                ExecResult("timeout", "", elapsed, "等待 Termux 执行结果超时（${timeoutMs / 1000}s）")
            } else {
                val stdout = bundle.getString("stdout").orEmpty()
                val stderr = bundle.getString("stderr").orEmpty()
                val exitCode = bundle.getInt("exitCode", -1)
                val errmsg = bundle.getString("errmsg")
                val ok = exitCode == 0
                val out = listOf(stdout, stderr).filter { it.isNotBlank() }.joinToString("\n").trim()
                ExecResult(
                    status = if (ok) "ok" else "failed",
                    output = out.take(MAX_OUTPUT_CHARS),
                    durationMs = elapsed,
                    error = if (ok) null else friendlyTermuxError(errmsg, exitCode)
                )
            }
        } finally {
            try { context.applicationContext.unregisterReceiver(receiver) } catch (_: Exception) { }
        }
    }

    private fun friendlyTermuxError(errmsg: String?, exitCode: Int): String {
        val raw = errmsg.orEmpty()
        if (raw.contains("allow-external-apps", ignoreCase = true)) {
            return "Termux 未开启 allow-external-apps。请在 Termux 里执行：\nmkdir -p ~/.termux && echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings\n然后回到这里重新发送任务。"
        }
        return raw.takeIf { it.isNotBlank() } ?: "退出码 $exitCode"
    }

    companion object {
        const val TERMUX_PACKAGE = "com.termux"
        const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        const val EXTRA_COMMAND_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
        const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"
        const val EXTRA_RESULT_BUNDLE = "result"
        const val RESULT_ACTION = "com.tomato.clock.action.TERMUX_RESULT"
        const val TERMUX_BASH = "/data/data/com.termux/files/usr/bin/bash"
        const val TERMUX_HOME = "/data/data/com.termux/files/home"
        const val TIMEOUT_MS = 15_000L
        const val MAX_OUTPUT_CHARS = 4000
    }
}
