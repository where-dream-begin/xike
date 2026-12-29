package com.tomato.clock.service.chat

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.domain.chat.tools.AlarmGateway
import com.tomato.clock.domain.chat.tools.CalendarCreateResult
import com.tomato.clock.domain.chat.tools.CalendarEvent
import com.tomato.clock.domain.chat.tools.CalendarGateway
import com.tomato.clock.domain.chat.tools.WidgetRefresher
import com.tomato.clock.domain.chat.tools.DeviceStatus
import com.tomato.clock.domain.chat.tools.DeviceStatusProvider
import com.tomato.clock.domain.chat.tools.FocusStarter
import com.tomato.clock.domain.chat.tools.PomodoroController
import com.tomato.clock.domain.chat.tools.HealthFacts
import com.tomato.clock.domain.chat.tools.HealthFactsProvider
import com.tomato.clock.service.focus.FocusForegroundService
import com.tomato.clock.service.health.HealthConnectGateway
import androidx.glance.appwidget.updateAll
import com.tomato.clock.widget.TomatoWidget
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 2026-12-27 0.2.11 工具桥接的 Android 实现。
 * 只做系统能力适配，业务判断与文案格式化留在 domain/chat/tools。
 */
class AndroidDeviceStatusProvider(private val context: Context) : DeviceStatusProvider {

    override fun read(): DeviceStatus {
        val battery = context.getSystemService(BatteryManager::class.java)
        val percent = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
        val state = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = state == BatteryManager.BATTERY_STATUS_CHARGING ||
            state == BatteryManager.BATTERY_STATUS_FULL
        return DeviceStatus(percent, charging, networkType())
    }

    private fun networkType(): String {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return "未知"
        val network = cm.activeNetwork ?: return "无网络"
        val caps = cm.getNetworkCapabilities(network) ?: return "未知"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "蜂窝网络"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "有线网络"
            else -> "其他网络"
        }
    }
}

/** Health Connect → 今日步数 / 最近睡眠 / 活动消耗 / 心率区间 */
class HealthConnectFactsProvider(
    private val gateway: HealthConnectGateway,
    private val now: () -> Long
) : HealthFactsProvider {

    override suspend fun read(): HealthFacts {
        val ts = now()
        val dayStart = Calendar.getInstance().apply {
            timeInMillis = ts
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val steps = gateway.readTodaySteps(dayStart, ts)
        val sleep = gateway.readLatestSleep(ts)?.durationMinutes
        val calories = gateway.readTodayCalories(dayStart, ts)
        val heart = gateway.readTodayHeartRate(dayStart, ts)
        return HealthFacts(
            steps = steps,
            sleepMinutes = sleep,
            calories = calories,
            heartRateAverage = heart?.average,
            heartRateLatest = heart?.latest,
            heartRateMax = heart?.max
        )
    }
}

/** 系统日历：查询需要 READ_CALENDAR；创建优先直接写入，无权限时打开系统日历新建页 */
class AndroidCalendarGateway(private val context: Context) : CalendarGateway {

    override fun canRead(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    override suspend fun query(startAt: Long, endAt: Long, limit: Int): List<CalendarEvent> {
        if (!canRead()) return emptyList()
        return runCatching {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                .appendPath(startAt.toString())
                .appendPath(endAt.toString())
                .build()
            val projection = arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END
            )
            val events = mutableListOf<CalendarEvent>()
            context.contentResolver.query(
                uri, projection, null, null, CalendarContract.Instances.BEGIN + " ASC"
            )?.use { cursor ->
                val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
                while (cursor.moveToNext() && events.size < limit) {
                    events += CalendarEvent(
                        title = cursor.getString(titleIdx).orEmpty(),
                        startAt = cursor.getLong(beginIdx),
                        endAt = cursor.getLong(endIdx)
                    )
                }
            }
            events
        }.getOrDefault(emptyList())
    }

    override suspend fun create(
        title: String,
        startAt: Long,
        endAt: Long,
        detail: String
    ): CalendarCreateResult {
        val canWrite = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
        if (!canWrite) return openSystemEditor(title, startAt, endAt, detail)
        val calendarId = primaryCalendarId()
            ?: return CalendarCreateResult.Failed("系统里没有可写入的日历账户，请先在日历 App 里登录账户。")
        return runCatching {
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, title)
                put(CalendarContract.Events.DESCRIPTION, detail)
                put(CalendarContract.Events.DTSTART, startAt)
                put(CalendarContract.Events.DTEND, endAt)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                put(CalendarContract.Events.HAS_ALARM, 0)
            }
            val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                ?: return CalendarCreateResult.Failed("写入日历失败（系统拒绝）")
            CalendarCreateResult.Created("已在系统日历创建「$title」：" + humanTime(startAt))
        }.getOrElse { CalendarCreateResult.Failed("写入日历失败：${it.message ?: "未知错误"}") }
    }

    private fun openSystemEditor(
        title: String,
        startAt: Long,
        endAt: Long,
        detail: String
    ): CalendarCreateResult = runCatching {
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startAt)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endAt)
            if (detail.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, detail)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        CalendarCreateResult.NeedPermission(
            "未授予日历写入权限，已打开系统日历新建页（已预填「$title」）；点保存即可。想让我直接写入，请到系统设置授予日历权限。"
        )
    }.getOrElse {
        CalendarCreateResult.NeedPermission(
            "未授予日历写入权限，且无法打开系统日历（${it.message ?: "未知错误"}）。请到系统设置授权。"
        )
    }

    private fun primaryCalendarId(): Long? {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.IS_PRIMARY
        )
        var fallback: Long? = null
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI, projection, null, null, null
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
            val primaryIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.IS_PRIMARY)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                if (fallback == null) fallback = id
                if (cursor.getInt(primaryIdx) == 1) return id
            }
        }
        return fallback
    }

    private fun humanTime(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(millis))
}

/** 系统闹钟：setAlarmClock；无「准时闹钟」权限时降级为普通闹钟并说明 */
class AndroidAlarmGateway(private val context: Context) : AlarmGateway {

    override fun setAlarm(at: Long, label: String): String {
        val manager = context.getSystemService(AlarmManager::class.java)
            ?: throw IllegalStateException("系统闹钟服务不可用")
        val text = label.ifBlank { "闹钟" }
        val operation = pendingIntent(at, text)
        val human = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(at))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !manager.canScheduleExactAlarms()) {
            manager.set(AlarmManager.RTC_WAKEUP, at, operation)
            return "系统未授予「准时闹钟」权限，已按普通闹钟设置：$human（$text），可能略有延迟。"
        }
        val showIntent = PendingIntent.getActivity(
            context, at.toInt(),
            Intent(context, com.tomato.clock.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, showIntent), operation)
        return "已设置闹钟：$human（$text）"
    }

    private fun pendingIntent(at: Long, label: String): PendingIntent {
        val intent = Intent(context, ChatAlarmReceiver::class.java).apply {
            action = ChatAlarmReceiver.ACTION_CHAT_ALARM
            putExtra(ChatAlarmReceiver.EXTRA_LABEL, label)
        }
        return PendingIntent.getBroadcast(
            context, at.toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

/** 应用内番茄钟：落一条会话 + 启动前台倒计时通知 */
class AndroidFocusStarter(
    private val context: Context,
    private val repository: PomodoroRepository,
    private val now: () -> Long
) : FocusStarter {

    override suspend fun start(minutes: Int, title: String): String {
        val m = minutes.coerceIn(5, 180)
        repository.getOngoing()?.let {
            return "已有正在进行的专注（计划 ${it.plannedMinutes} 分钟），先结束当前专注再开始新的。"
        }
        val startedAt = now()
        runCatching { repository.start(todoId = null, plannedMinutes = m, startedAt = startedAt) }
        val label = title.ifBlank { "专注 $m 分钟" }
        return runCatching {
            FocusForegroundService.start(context, startedAt + m * 60_000L, label, true)
            "已启动 $m 分钟番茄钟：$label（可在专注页查看倒计时）。"
        }.getOrElse {
            "计时已记录，但前台通知启动失败（${it.message ?: "未知错误"}），请手动打开专注页。"
        }
    }
}

/** 0.4.37：开始/停止待办与学习——优先驱动 Activity 共享的 PomodoroViewModel（状态机/前台通知/统计全部一致），无 VM 时退回仓储。 */
class AndroidPomodoroController(
    private val todoRepository: com.tomato.clock.data.repository.TodoRepository,
    private val pomodoroRepository: PomodoroRepository,
    private val focusStarter: FocusStarter,
    private val pomodoroVm: () -> com.tomato.clock.domain.pomodoro.PomodoroViewModel?
) : PomodoroController {

    override suspend fun startTodo(todoId: Long, minutes: Int?): String {
        val todo = todoRepository.get(todoId) ?: return "待办不存在（#$todoId）"
        if (todo.status == 2 || todo.status == 3 || todo.status == 4) {
            return "「${todo.title}」已结束，无法开始专注。"
        }
        val vm = pomodoroVm()
        val overrideMinutes = minutes?.coerceIn(1, 480)
        val planned = overrideMinutes ?: todo.estimatedMinutes.coerceAtLeast(1)
        if (vm != null) {
            if (vm.uiState.value.phase != com.tomato.clock.domain.pomodoro.PomodoroPhase.IDLE) {
                return "已有专注或休息在运行中，请先停止当前番茄钟再开始新的。"
            }
            vm.startFocus(todoId = todo.id, focusMinutesOverride = overrideMinutes)
            return "已开始待办「${todo.title}」的番茄专注（计划 $planned 分钟），可在专注页查看倒计时。"
        }
        return focusStarter.start(planned, todo.title)
    }

    override suspend fun startStudy(minutes: Int?, title: String): String {
        val overrideMinutes = minutes?.coerceIn(1, 480)
        val planned = overrideMinutes ?: 25
        val vm = pomodoroVm()
        if (vm != null) {
            if (vm.uiState.value.phase != com.tomato.clock.domain.pomodoro.PomodoroPhase.IDLE) {
                return "已有专注或休息在运行中，请先停止当前番茄钟再开始新的。"
            }
            val before = vm.uiState.value
            vm.startFocus(todoId = null, focusMinutesOverride = overrideMinutes)
            return "已开始学习专注（计划 $planned 分钟）" + (title.takeIf { it.isNotBlank() }?.let { "：$it" } ?: "") + "，可在专注页查看倒计时。"
        }
        return focusStarter.start(planned, title.ifBlank { "学习专注" })
    }

    override suspend fun stop(): String {
        val vm = pomodoroVm()
        if (vm != null) {
            val st = vm.uiState.value
            return when (st.phase) {
                com.tomato.clock.domain.pomodoro.PomodoroPhase.IDLE -> "当前没有进行中的专注。"
                com.tomato.clock.domain.pomodoro.PomodoroPhase.FOCUS -> {
                    val elapsedMs = (System.currentTimeMillis() - st.phaseStartAt).coerceAtLeast(0L)
                    val counted = com.tomato.clock.domain.pomodoro.PomodoroFinishRules.countsAsFocus(elapsedMs)
                    vm.finishFocusEarly()
                    if (counted) {
                        "已提前结束本次专注，计入 ${(elapsedMs / 60_000L).coerceAtLeast(1)} 分钟。"
                    } else {
                        "已结束本次专注（不足 1 分钟，不计入计时与统计）。"
                    }
                }
                com.tomato.clock.domain.pomodoro.PomodoroPhase.BREAK -> {
                    vm.giveUp()
                    "已结束休息。"
                }
            }
        }
        val ongoing = pomodoroRepository.getOngoing() ?: return "当前没有进行中的专注。"
        val elapsedMs = (System.currentTimeMillis() - ongoing.startedAt).coerceAtLeast(0L)
        val counted = com.tomato.clock.domain.pomodoro.PomodoroFinishRules.countsAsFocus(elapsedMs)
        if (counted) pomodoroRepository.finish(ongoing.id, System.currentTimeMillis(), completed = true)
        else pomodoroRepository.discard(ongoing.id)
        return if (counted) "已提前结束本次专注，计入 ${(elapsedMs / 60_000L).coerceAtLeast(1)} 分钟。" else "已结束本次专注（不足 1 分钟，不计入计时与统计）。"
    }
}

/** 小组件主动刷新：AI update_widget 工具 → 触发 Glance 刷新当前待办/专注状态 */
class AndroidWidgetRefresher(private val context: Context) : WidgetRefresher {
    override suspend fun refresh(): String {
        return runCatching {
            TomatoWidget.updateAll(context)
            "已刷新桌面小组件（待办列表与当前状态）。"
        }.getOrElse { "刷新小组件失败：${it.message ?: "未知错误"}" }
    }
}
