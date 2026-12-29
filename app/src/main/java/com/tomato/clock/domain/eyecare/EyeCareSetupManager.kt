package com.tomato.clock.domain.eyecare

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.tomato.clock.MainActivity
import com.tomato.clock.domain.termux.TermuxCommandExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 0.4.50：Termux 自动授权系统级灰度的进度状态（供设置卡片展示） */
data class EyeCareSetupState(
    val running: Boolean = false,
    val message: String = "",
    val success: Boolean = false,
    val failed: Boolean = false,
    /** 没有 Termux / 系统过低：已明确降级为遮罩模式（不算失败） */
    val fallback: Boolean = false
)

/**
 * 0.4.50：护眼「系统级真灰度」一键授权自动化。
 *
 * 流程（用户只点开启 + 同意系统弹窗）：
 *   Termux 检查/安装 android-tools → 打开开发者选项（无障碍服务自动进入无线调试并点配对）
 *   → 无障碍服务读取配对码与端口 → Termux `adb pair` → 读无线调试主端口
 *   → `adb connect` + `pm grant WRITE_SECURE_SETTINGS` → 写入 Settings.Secure 系统级灰度。
 * 任意一步失败或未安装 Termux 时，`eyeCareEnabled` 仍为 true，自动降级到现有遮罩方案。
 */
class EyeCareSetupManager(
    private val context: Context,
    private val executor: TermuxCommandExecutor
) {
    enum class Phase {
        IDLE, PREPARING_TERMUX, OPENING_SETTINGS, NAVIGATING,
        WAITING_PAIR, PAIRING, WAITING_CONNECT, CONNECTING, SUCCESS, FAILED
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(EyeCareSetupState())
    val state: StateFlow<EyeCareSetupState> = _state

    @Volatile
    var phase: Phase = Phase.IDLE
        private set

    @Volatile
    var isRunning: Boolean = false
        private set

    /** 无障碍服务可据此判断当前该抓配对码 / 连接端口，避免平时读取界面 */
    @Volatile
    var waitingPairInfo: Boolean = false
        private set

    @Volatile
    var waitingConnectInfo: Boolean = false
        private set

    /** 配对成功后通知无障碍服务退出配对弹窗，回到无线调试主页面 */
    @Volatile
    var pairDialogShouldClose: Boolean = false
        private set

    private var job: Job? = null
    private var pairingDeferred: CompletableDeferred<Pair<String, String>>? = null
    private var connectDeferred: CompletableDeferred<String>? = null

    /** 开始一键授权；已获得权限时直接开启系统灰度 */
    fun start() {
        if (isRunning) return
        if (EyeCareSystemGray.hasPermission(context)) {
            val ok = EyeCareSystemGray.setSystemGrayscale(context, true)
            _state.value = EyeCareSetupState(
                running = false, success = ok, failed = !ok,
                message = if (ok) "系统级真灰度已开启（全设备生效）" else "写入系统灰度失败"
            )
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            _state.value = EyeCareSetupState(
                fallback = true,
                message = "当前系统低于 Android 11，无法使用无线调试自动授权；已使用遮罩降级方案"
            )
            return
        }
        if (!executor.isTermuxInstalled()) {
            _state.value = EyeCareSetupState(
                fallback = true,
                message = "未检测到 Termux：已使用遮罩降级方案"
            )
            return
        }
        val perm = runCatching {
            context.checkSelfPermission("com.termux.permission.RUN_COMMAND") ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!perm) {
            _state.value = EyeCareSetupState(
                fallback = true,
                message = "未授予习刻「Termux 命令」权限：已使用遮罩降级方案"
            )
            return
        }
        isRunning = true
        pairDialogShouldClose = false
        setPhase(Phase.PREPARING_TERMUX, "正在检查 Termux 的 adb 工具（首次安装约 1–2 分钟）…")
        job?.cancel()
        job = scope.launch { runFlow() }
    }

    fun cancel() {
        job?.cancel()
        job = null
        isRunning = false
        phase = Phase.IDLE
        waitingPairInfo = false
        waitingConnectInfo = false
        pairDialogShouldClose = false
        pairingDeferred?.cancel()
        pairingDeferred = null
        connectDeferred?.cancel()
        connectDeferred = null
        _state.value = EyeCareSetupState()
    }

    /** 无障碍服务识别到配对弹窗中的地址与 6 位配对码 */
    fun onPairingDetected(address: String, code: String) {
        if (!isRunning || phase != Phase.WAITING_PAIR) return
        val deferred = pairingDeferred ?: return
        if (!deferred.isCompleted) {
            phase = Phase.PAIRING
            _state.value = _state.value.copy(message = "已识别配对码，正在配对（$address）…")
            deferred.complete(address to code)
        }
    }

    /** 无障碍服务识别到无线调试主页面的连接地址（IP:端口） */
    fun onConnectDetected(address: String) {
        if (!isRunning || phase != Phase.WAITING_CONNECT) return
        val deferred = connectDeferred ?: return
        if (!deferred.isCompleted) {
            phase = Phase.CONNECTING
            _state.value = _state.value.copy(message = "配对成功，正在连接并授权（$address）…")
            deferred.complete(address)
        }
    }

    /** 无障碍服务在系统页面发现问题（如未连接 WLAN）时立即失败降级 */
    fun failFromUi(message: String) = fail(message)

    private fun setPhase(next: Phase, message: String) {
        phase = next
        _state.value = _state.value.copy(running = true, message = message, success = false, failed = false, fallback = false)
    }

    private fun fail(message: String) {
        if (phase == Phase.SUCCESS) return
        isRunning = false
        phase = Phase.FAILED
        waitingPairInfo = false
        waitingConnectInfo = false
        pairDialogShouldClose = false
        pairingDeferred?.cancel()
        pairingDeferred = null
        connectDeferred?.cancel()
        connectDeferred = null
        _state.value = EyeCareSetupState(
            running = false, failed = true,
            message = "$message（已自动降级为遮罩模式，可连接 Wi-Fi 后重试）"
        )
    }

    private suspend fun runFlow() {
        try {
            // 1) Termux 里确保 adb 可用（没有就安装 android-tools）
            val adbCheck = executor.execute(
                "if command -v adb >/dev/null 2>&1; then echo ADB_READY; " +
                    "else pkg update -y >/dev/null 2>&1; pkg install -y android-tools >/dev/null 2>&1; " +
                    "command -v adb >/dev/null 2>&1 && echo ADB_READY || echo ADB_MISSING; fi",
                300_000L
            )
            if (adbCheck.status != "ok" || !adbCheck.output.contains("ADB_READY")) {
                fail("Termux 安装 adb 失败：${adbCheck.error ?: adbCheck.output.take(160).ifBlank { adbCheck.status }}")
                return
            }

            // 2) 打开开发者选项 → 无障碍服务自动进入无线调试并打开配对弹窗
            setPhase(Phase.OPENING_SETTINGS, "正在打开开发者选项，请按系统提示点「同意 / 允许」…")
            val open = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val opened = runCatching { context.startActivity(open) }.isSuccess
            if (!opened) {
                fail("无法打开开发者选项，请确认已开启开发者选项")
                return
            }
            phase = Phase.NAVIGATING
            waitingPairInfo = true
            setPhase(Phase.WAITING_PAIR, "等待系统无线调试配对码（请按系统提示开启无线调试并同意配对）…")
            val pairDeferred = CompletableDeferred<Pair<String, String>>()
            pairingDeferred = pairDeferred
            val pairInfo = withTimeoutOrNull(120_000L) { pairDeferred.await() }
            waitingPairInfo = false
            if (pairInfo == null) {
                fail("等待配对码超时：请连接 Wi-Fi 后重试，并在无线调试页打开「输入配对码配对设备」")
                return
            }

            // 3) Termux 执行 adb pair
            setPhase(Phase.PAIRING, "正在配对（${pairInfo.first}）…")
            val pairRes = executor.execute("adb pair ${pairInfo.first} ${pairInfo.second}", 60_000L)
            val pairOk = pairRes.status == "ok" &&
                !pairRes.output.contains("Failed", ignoreCase = true) &&
                !pairRes.output.contains("失败")
            if (!pairOk) {
                fail("adb pair 失败：${pairRes.error ?: pairRes.output.take(160).ifBlank { pairRes.status }}")
                return
            }

            // 4) 退出配对弹窗，从无线调试主页面读取连接端口
            pairDialogShouldClose = true
            waitingConnectInfo = true
            setPhase(Phase.WAITING_CONNECT, "配对成功，正在读取无线调试连接端口…")
            val connectDeferredLocal = CompletableDeferred<String>()
            connectDeferred = connectDeferredLocal
            val connectAddr = withTimeoutOrNull(45_000L) { connectDeferredLocal.await() }
            waitingConnectInfo = false
            if (connectAddr == null) {
                fail("未读取到无线调试连接端口，请回到无线调试页面后重试")
                return
            }

            // 5) adb connect + pm grant WRITE_SECURE_SETTINGS
            setPhase(Phase.CONNECTING, "正在连接并授予系统灰度权限（${connectAddr}）…")
            val grantCmd = "adb connect $connectAddr >/dev/null 2>&1; sleep 1; " +
                "adb -s $connectAddr shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS " +
                "&& echo GRANT_OK"
            val grantRes = executor.execute(grantCmd, 120_000L)
            if (grantRes.status != "ok" || !grantRes.output.contains("GRANT_OK")) {
                // 有些 ROM 会先弹出授权确认，输出可能为空；仍尝试写入一次
                delay(500)
            }

            // 6) 写入系统级灰度并校验（权限变更需要极短传播时间）
            var applied = EyeCareSystemGray.setSystemGrayscale(context, true)
            var tries = 0
            while (!applied && tries < 10) {
                delay(300)
                applied = EyeCareSystemGray.setSystemGrayscale(context, true)
                tries++
            }
            if (!applied) {
                fail("授权未生效：${grantRes.error ?: grantRes.output.take(160).ifBlank { grantRes.status }}")
                return
            }

            isRunning = false
            phase = Phase.SUCCESS
            waitingPairInfo = false
            waitingConnectInfo = false
            pairDialogShouldClose = false
            _state.value = EyeCareSetupState(
                running = false, success = true,
                message = "系统级真灰度已开启（全设备生效）"
            )
            // 授权完成自动回到习刻（若系统限制后台启动失败则忽略，用户返回即可）
            val back = Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            runCatching { context.startActivity(back) }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            fail("自动授权异常：${t.message ?: t.javaClass.simpleName}")
        } finally {
            waitingPairInfo = false
            waitingConnectInfo = false
        }
    }
}
