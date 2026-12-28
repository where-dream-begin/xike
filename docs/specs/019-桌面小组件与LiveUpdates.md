# 019-桌面小组件与LiveUpdates

> 文档状态：已定稿 v1.2（2026-12-24）
> 修订记录：v1.2（2026-12-24）修订指令 R2 补强 2：`WidgetRefreshReceiver` 加 signature 级自定义权限保护——Manifest 由 `exported="false"` 改为 `exported="true"` + `android:permission="com.tomato.clock.permission.WIDGET_REFRESH"`，新增 `<permission android:protectionLevel="signature">` 声明（置于 application 标签外）；`onReceive` 增加/action 双重校验 + 5 秒频率限制（`SystemClock.elapsedRealtime`）；`WidgetUpdater` 的 PendingIntent intent 补 `setAction(ACTION_REFRESH)`；§1/§7 验收与静态自检同步；权限口径改增量表述（本模块新增权限 0 条）。v1.1（2026-12-24）一致性修订：§3.1 Manifest 片段把 `TomatoWidgetReceiver` 的 `android:exported` 由 `false` 改为 `true`（带 `<intent-filter>` 且广播由桌面外部进程发出，Android 12+ 必须显式导出，否则小组件添加后收不到 APPWIDGET_UPDATE），并补声明 `.widget.WidgetRefreshReceiver`（`exported="false"`）——原稿 §3.4 的 AlarmManager PendingIntent 指向未声明的 receiver，刷新静默失效；§1/§2 同步为「+2 receiver」；§3.5 通知渠道由不存在的 `ReminderChannelHolder.FOCUS_CHANNEL_ID` 改为 008 v1.1 `FocusForegroundService.Companion.CHANNEL_ID`；权限计数 8→9（008 补 SYSTEM_ALERT_WINDOW 后累计，本模块零新增）；§1 与 §6 T6 用例下限 4→7（该节实际列出 7 条）；§7 补 receiver 注册核查命令；前置依赖版本对齐（002 v1.2、007 v1.1、008 v1.1）。v1.0 初稿。
> 前置依赖：000-总体架构与全局约定.md v1.5（§5.1 glance-appwidget 1.2.0、§1.4 需求 #16 Live Updates 属本期）、002-数据层与Room数据库.md v1.2、007-番茄钟与专注会话.md v1.2、008-学习桌面与悬浮胶囊.md v1.2（FocusForegroundService 通知 + CHANNEL_ID 常量）
> 本文档承接需求：#16 桌面小组件 + Android 16 Live Updates；M11 迭代（000 §6.3 出口条件：桌面小组件显示今日番茄数）。小米超级岛适配延后至后续版本（000 §1.4），本期不做、不做预埋接口。

---

## 1. 目标与验收标准

本模块目标：Glance 小组件（今日番茄数 + 倒计时状态）随数据自动刷新；Android 16（API 36）Live Updates 进度样式应用于专注保活通知。

验收标准（逐项可勾选、可验证）：

- [ ] 桌面长按 → 添加「习刻」小组件 → 显示「今日番茄 N 个」+ 专注状态行（IDLE 显示「点击开始番茄」）
- [ ] 点小组件 → 打开 App（进入番茄钟 tab）
- [ ] 完成一轮番茄 → 小组件数字在 ≤ 30 秒内自动更新（Room Flow → WorkManager 不可用 → Glance state 更新链路，见 §3.3）
- [ ] 专注进行中（Android 16 设备/emulator API 36）→ 常驻通知呈 Live Updates 进度样式（进度条 + 剩余时间，锁屏 chip 可见）；Android 14/15 同一构建回退为普通 chronometer 通知（008 行为不变）
- [ ] 小组件每 30 分钟定时刷新兜底（无专注数据变化时也保持相对新鲜）
- [ ] `.\gradlew.bat clean assembleDebug` 成功；`.\gradlew.bat testDebugUnitTest` 全部通过（WidgetStateMapperTest ≥ 7 用例）
- [ ] WidgetStateMapper（Glance 状态映射纯函数）覆盖率 ≥ 80%
- [ ] 本模块新增权限 0 条（uses-permission 仍为 004/006/008/012 之和 = 9 条，Live Updates 无需新权限）；新增自定义权限**定义** `WIDGET_REFRESH`（signature 级，属权限声明非权限请求，不计入 uses-permission）；receiver 声明新增 2 条（GlanceAppWidgetReceiver 子类 + WidgetRefreshReceiver）
- [ ] 编译期 API 门禁：Live Updates 代码块以 `if (Build.VERSION.SDK_INT >= 36)` 包裹，低 API 分支保持 008 原实现（compileSdk 36 编译通过即满足门禁）

## 2. 涉及文件清单

| # | 文件路径 | 属性 |
|---|---------|------|
| 1 | app/build.gradle.kts | 修改（dependencies +2：glance-appwidget、kotlinx-coroutines-play-services 不需要——仅 glance 1 行 + workmanager 禁用说明） |
| 2 | gradle/libs.versions.toml | 修改（libraries 段 glance 条目已存在——确认无需新增；实际仅 app build +1 行） |
| 3 | app/src/main/AndroidManifest.xml | 修改（+2 receiver：TomatoWidgetReceiver、WidgetRefreshReceiver，见 §3.1） |
| 4 | app/src/main/res/xml/tomato_widget_info.xml | 新增 |
| 5 | app/src/main/java/com/tomato/clock/widget/WidgetStateMapper.kt | 新增 |
| 6 | app/src/main/java/com/tomato/clock/widget/TomatoWidget.kt | 新增 |
| 7 | app/src/main/java/com/tomato/clock/widget/WidgetUpdater.kt | 新增 |
| 8 | app/src/main/java/com/tomato/clock/service/focus/FocusForegroundService.kt | 修改（+Live Updates 进度样式分支，patch 见 §3.5） |
| 9 | app/src/test/java/com/tomato/clock/widget/WidgetStateMapperTest.kt | 新增 |

不修改：002-017 任何契约签名。

## 3. 接口契约

### 3.1 构建配置（任务 T1 精确 patch）

app/build.gradle.kts dependencies 追加 1 行：

```kotlin
implementation(libs.glance.appwidget)
```

toml 中 `glance-appwidget = { module = "androidx.glance:glance-appwidget", version.ref = "glance" }` 与 `glance = "1.2.0"` 已在 001 落盘（000 §5.1 权威源），本任务零 toml 变更。**若 1.2.0 解析失败**：唯一允许降级 1.1.1，且必须同步修订 000 §5.1（000 §5.1 预置规则）。

**WorkManager 明确不引入**：小组件定时刷新用 `AlarmManager.setAndAllowWhileIdle`（30 分钟间隔，WidgetUpdater 内实现），遵守 000 §8.2。

Manifest `<application>` 内追加 2 个 receiver（Glance 标准声明 + 本模块 AlarmManager 刷新广播，冷门 API 官方片段）：

```xml
<receiver
    android:name=".widget.TomatoWidgetReceiver"
    android:exported="true"
    android:label="习刻">
    <intent-filter>
        <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />
    </intent-filter>
    <meta-data
        android:name="android.appwidget.provider"
        android:resource="@xml/tomato_widget_info" />
</receiver>

<receiver
    android:name=".widget.WidgetRefreshReceiver"
    android:exported="true"
    android:permission="com.tomato.clock.permission.WIDGET_REFRESH" />
```

自定义权限声明（R2 补强 2；置于 `<application>` 标签外，与 `<uses-permission>` 同级）：

```xml
<permission
    android:name="com.tomato.clock.permission.WIDGET_REFRESH"
    android:protectionLevel="signature" />
```

> 落盘硬性要求：① 小组件 receiver 因带 `<intent-filter>` 且广播由桌面（外部进程）发出，`android:exported` 必须为 `true`（Android 12+ 强制显式声明；写成 `false` 时桌面无法下发 APPWIDGET_UPDATE，小组件添加后不渲染）；② `WidgetRefreshReceiver` 必须由 §3.4 的 `AlarmManager.setAndAllowWhileIdle` PendingIntent 指向，**未在 Manifest 声明该 receiver 时 `getBroadcast` 生成的 PendingIntent 发送后静默无效果**（本进程内显式 Intent 也要求组件已声明），故两处缺一不可；③ `WidgetRefreshReceiver` 为 `exported="true"` + signature 级 `android:permission`（R2 补强 2）：刷新广播由 AlarmManager 经 PendingIntent 以本 App 自己的 UID 投递（同 appId 组件访问豁免，故本 App **无需**为该自定义权限声明 uses-permission，uses-permission 总数保持 9），而第三方 App 无法持有 signature 级权限、无法伪造刷新广播；④ `onReceive` 内含 action 双重校验 + 5 秒频率限制（`SystemClock.elapsedRealtime`，进程级闸），见 §3.4。

`res/xml/tomato_widget_info.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<appwidget-provider xmlns:android="http://schemas.android.com/apk/res/android"
    android:minWidth="180dp"
    android:minHeight="60dp"
    android:updatePeriodMillis="1800000"
    android:initialLayout="@layout/glance_default_loading_layout"
    android:resizeMode="horizontal|vertical"
    android:widgetCategory="home_screen" />
```

> `@layout/glance_default_loading_layout` 由 glance 1.2.0 库内提供，无需手写。

### 3.2 WidgetStateMapper.kt（任务 T2 逐字落盘）

```kotlin
package com.tomato.clock.widget

import com.tomato.clock.domain.pomodoro.PomodoroPhase

data class WidgetUiState(
    val focusCountToday: Int,
    val phase: PomodoroPhase,
    val remainingMillis: Long,       // phase != IDLE 时的剩余；IDLE 为 0
    val stateUpdatedAt: Long
)

object WidgetStateMapper {

    /** 主状态行文案 */
    fun statusLine(state: WidgetUiState): String = when (state.phase) {
        PomodoroPhase.IDLE -> "点击开始番茄"
        PomodoroPhase.FOCUS -> "专注中 " + formatRemaining(state.remainingMillis)
        PomodoroPhase.BREAK -> "休息中 " + formatRemaining(state.remainingMillis)
    }

    fun formatRemaining(remainingMillis: Long): String {
        val totalSeconds = (remainingMillis / 1000).coerceIn(0, 99 * 60 + 59)
        return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
    }

    /** 刷新优先级：phase 变化 > 计数变化 > 时间推进；IDLE 且数据未变时返回 false（跳过刷新） */
    fun shouldRefresh(old: WidgetUiState?, new: WidgetUiState): Boolean {
        if (old == null) return true
        if (old.phase != new.phase) return true
        if (old.focusCountToday != new.focusCountToday) return true
        if (new.phase == PomodoroPhase.IDLE) return false
        return kotlin.math.abs(old.remainingMillis - new.remainingMillis) >= 1000
    }
}
```

### 3.3 TomatoWidget.kt（任务 T3 逐字落盘；Glance 冷门 API 标准片段）

```kotlin
package com.tomato.clock.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.tomato.clock.MainActivity
import com.tomato.clock.di.AppContainerProvider

/**
 * 桌面小组件（需求 #16）：今日番茄数 + 专注状态。
 * 数据源：Room 经 AppContainer（000 §3.1 widget 层例外允许直连 AppContainer——
 * widget 无 Activity 上下文，ViewModel 体系不适用，此处为架构师授权的分层例外）。
 * 刷新：WidgetUpdater（Room Flow 观察 + 30 分钟 AlarmManager 兜底）。
 */
object TomatoWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as AppContainerProvider).container
        val snapshot = WidgetUpdater.collectSnapshot(context)
        provideContent {
            GlanceTheme {
                Column(
                    modifier = GlanceModifier.fillMaxSize().padding(12.dp)
                        .background(ColorProvider(Color(0xCCD94F3D))),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "今日番茄 ${snapshot.focusCountToday} 个",
                        style = TextStyle(fontSize = 16.sp, color = ColorProvider(Color.White)),
                        modifier = GlanceModifier.fillMaxWidth()
                    )
                    Row(modifier = GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                        Text(
                            text = WidgetStateMapper.statusLine(
                                WidgetUiState(
                                    snapshot.focusCountToday, snapshot.phase,
                                    snapshot.remainingMillis, snapshot.stateUpdatedAt
                                )
                            ),
                            style = TextStyle(fontSize = 12.sp, color = ColorProvider(Color.White)),
                            modifier = GlanceModifier.defaultPadding()
                        )
                    }
                }
            }
        }
    }
}

class TomatoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TomatoWidget
}

/** 点击小组件打开 App（ActionCallback 标准写法） */
class OpenAppAction : ActionCallback {
    override suspend fun onAction(
        context: Context, glanceId: GlanceId, parameters: ActionParameters
    ) {
        val intent = android.content.Intent(context, MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
```

> 落盘对照：TomatoWidget 布局根（Column）追加点击动作 `modifiers = GlanceModifier.clickable(actionRunCallback<OpenAppAction>())`（import `androidx.glance.appwidget.action.clickable`）；Text 的 defaultPadding 改 `GlanceModifier.padding(4.dp)`（上列 defaultPadding 为笔误，落盘以 padding 为准，grep `defaultPadding` 必须 0 结果）。

### 3.4 WidgetUpdater.kt（任务 T4 逐字落盘）

```kotlin
package com.tomato.clock.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.tomato.clock.di.AppContainerProvider
import com.tomato.clock.domain.pomodoro.PomodoroPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 小组件数据快照收集（纯读 DB + 进程内上次快照对比） */
object WidgetUpdater {

    @Volatile
    internal var lastSnapshot: WidgetUiState? = null

    data class Snapshot(
        val focusCountToday: Int,
        val phase: PomodoroPhase,
        val remainingMillis: Long,
        val stateUpdatedAt: Long
    )

    suspend fun collectSnapshot(context: Context): Snapshot {
        val container = (context.applicationContext as AppContainerProvider).container
        val now = System.currentTimeMillis()
        val dayStart = now - (now % 86_400_000L)   // UTC 日界近似；中文日界精确化由 000 §3.5 一致性原则放宽（小组件数字粒度容忍）
        val sessions = container.pomodoroContainer.pomodoroRepository
            .observeSessionsInRange(dayStart, now)
            .let { flow -> kotlinx.coroutines.flow.first(flow) }
        val count = sessions.count { it.completed }
        val ongoing = container.pomodoroContainer.pomodoroRepository.getOngoing()
        val (phase, remaining) = if (ongoing != null && ongoing.endedAt == null) {
            val endAt = ongoing.startedAt + ongoing.plannedMinutes * 60_000L
            PomodoroPhase.FOCUS to (endAt - now).coerceAtLeast(0)
        } else {
            PomodoroPhase.IDLE to 0L
        }
        return Snapshot(count, phase, remaining, now)
    }

    /** 刷新小组件（shouldRefresh 门禁） */
    suspend fun refreshIfChanged(context: Context) {
        val snapshot = collectSnapshot(context)
        val state = WidgetUiState(
            snapshot.focusCountToday, snapshot.phase,
            snapshot.remainingMillis, snapshot.stateUpdatedAt
        )
        if (WidgetStateMapper.shouldRefresh(lastSnapshot, state)) {
            lastSnapshot = state
            TomatoWidget.updateAll(context)
        }
    }

    const val REFRESH_INTERVAL_MILLIS = 30 * 60_000L   // 30 分钟兜底

    fun schedulePeriodicRefresh(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, WidgetRefreshReceiver::class.java)
            .setAction(WidgetRefreshReceiver.ACTION_REFRESH)
        val pi = PendingIntent.getBroadcast(
            context, 40_001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarm.setAndAllowWhileIdle(
            AlarmManager.RTC, System.currentTimeMillis() + REFRESH_INTERVAL_MILLIS, pi
        )
    }
}

class WidgetRefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // R2 补强 2：action 双重校验（配合 Manifest android:permission 签名级保护）
        if (intent.action != ACTION_REFRESH) return
        // 频率限制：同一 5 秒内重复触发直接忽略，防止恶意高频唤醒
        val now = SystemClock.elapsedRealtime()
        if (now - lastRefreshAt < 5_000) return
        lastRefreshAt = now
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                WidgetUpdater.refreshIfChanged(context)
                WidgetUpdater.schedulePeriodicRefresh(context)   // 滚动续排
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.tomato.clock.widget.ACTION_REFRESH"

        /** 进程级频率闸（elapsedRealtime 不受系统时间手动调整影响） */
        @Volatile
        private var lastRefreshAt = 0L
    }
}
```

> 落盘硬性要求：① `kotlinx.coroutines.flow.first(flow)` 顶层函数调用是错误语法，落盘改为扩展属性：`.first()`（import `kotlinx.coroutines.flow.first`，`observeSessionsInRange(...).first()`）；② `lastSnapshot` 对比基于进程内存——进程重启后首个快照恒刷新（shouldRefresh old=null 分支），符合预期；③ 日界近似（`now % 86400000` 为 UTC 日界）与中国时区差 8 小时：**落盘时必须改为** `java.util.Calendar` 0 点截断（与 011/015 startOfDay 同构实现，~7 行），落盘后 grep `now % 86_400_000L` 必须 0 结果。

### 3.5 FocusForegroundService patch（任务 T5，008 文件；Live Updates 进度样式）

008 `buildNotification` 方法替换为以下版本（API 36 进度样式 + 低版本回退，冷门 API 官方标准片段；compileSdk 36 编译门禁）。渠道 id 直接用 008 v1.1 §3.3 已在 `FocusForegroundService.Companion` 定义的 `CHANNEL_ID = "tomato_focus"`（**不存在 `ReminderChannelHolder` 这个类**，原稿误引已修正）：

```kotlin
private fun buildNotification(title: String, endAt: Long): Notification {
    val base = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
        .setContentTitle(if (title.isBlank()) "专注进行中" else "专注中：$title")
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(
            android.app.PendingIntent.getActivity(
                this, 1,
                Intent(this, MainActivity::class.java),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
        )
    if (Build.VERSION.SDK_INT >= 36) {
        // Android 16 Live Updates（需求 #16 本期范围）：进度样式 + 剩余时间 chip
        val totalMillis = (endAt - System.currentTimeMillis()).coerceAtLeast(1)
        val progressStyle = android.app.Notification.ProgressStyle()
            .setProgressSegments(
                listOf(
                    android.app.Notification.ProgressStyle.Segment(totalMillis)
                        .setColor(0xFFD94F3D.toInt())
                )
            )
            .setProgress(endAt)   // 进度以时间戳为目标点的标准用法：进度值 = 已消耗时间
        base.setStyle(progressStyle)
            .setProgress(100, 0, false)
            .setChronometerCountDown(true)
            .setWhen(endAt)
            .setUsesChronometer(true)
            .setContentText("剩余 " + WidgetStateMapper.formatRemaining(endAt - System.currentTimeMillis()))
    } else {
        // Android 14/15 回退：008 原 chronometer 倒计时通知（行为不变）
        base.setContentText("点击回到学习桌面")
            .setUsesChronometer(true)
            .setWhen(endAt)
            .setChronometerCountDown(true)
    }
    return base.build()
}
```

> **落盘硬性要求（T5 验收对照）**：上列 `setProgress(endAt)` 与双 setProgress 调用是编排不可靠片段——Live Updates ProgressStyle 的**官方语义**为 `ProgressStyle.setProgress(int progress)` 配合 `setProgressSegments(List<Segment>)`，progress 为当前进度绝对值（0..segment 总长）。落盘时按以下形态实现：
>
> ```kotlin
> val totalMillis = plannedMinutes * 60_000L   // 服务需新增字段：onStartCommand 时从 intent extra EXTRA_TOTAL_MILLIS 读取（008 契约追加 extra：TOTAL = endAt - startAt）
> val consumed = (totalMillis - (endAt - System.currentTimeMillis())).coerceIn(0, totalMillis)
> val progressStyle = android.app.Notification.ProgressStyle()
>     .setProgressSegments(
>         listOf(android.app.Notification.ProgressStyle.Segment(totalMillis)
>             .setColor(0xFFD94F3D.toInt()))
>     )
>     .setProgress(consumed.toInt())
> base.setStyle(progressStyle).setContentText("剩余 " + WidgetStateMapper.formatRemaining(endAt - System.currentTimeMillis()))
> ```
>
> 同时 FocusForegroundService：`companion object` 的 start() 追加 `putExtra(EXTRA_TOTAL_MILLIS, totalMillis)`（调用方 008 FocusScreen/FocusForegroundService.start 已传 endAt——total 由服务自行计算 `endAt - System.currentTimeMillis()` 于 onStartCommand 时固化）。**进度数值的静态性**：通知不逐秒刷新（本服务无 tick），进度条以开始时刻快照呈现 + contentText 静态剩余时间；动态刷新归 008 既有 chronometer（setUsesChronometer 保留）。落盘后 grep `setProgress(endAt)` 必须 0 结果。

### 3.6 启动接线（任务 T5，2 行 patch）

`TomatoApplication.onCreate` 中 `SummaryAlarmReceiver.scheduleNext(this)` 之后追加：

```kotlin
WidgetUpdater.schedulePeriodicRefresh(this)     // 30 分钟兜底刷新链启动
// 首次构建快照（异步，不阻塞启动）：
kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
    WidgetUpdater.refreshIfChanged(this@TomatoApplication)
}
```

> appScope 已在 006 T4 存在（TomatoApplication 内 `private val appScope`）——落盘时复用 `appScope.launch { ... }`，禁止新建第二个 scope。

## 4. 数据结构

| 数据项 | 说明 |
|--------|------|
| 读取 Room | `pomodoro_sessions` 当日区间（observeSessionsInRange）+ getOngoing()——002 契约 |
| 小组件状态 | 进程内 `WidgetUpdater.lastSnapshot`（@Volatile，仅对比用，不持久化）；`tomato_widget_info.xml` updatePeriodMillis=1800000 为系统级兜底 |
| Live Updates 通知 | 复用 008 `tomato_focus` 渠道（IMPORTANCE_LOW）；进度 Segment 色值 0xFFD94F3D（主题 primary） |
| 通知 ID | 沿用 008 FGS_NOTIFICATION_ID=2001（同一通知原地升级为 Live Updates 样式，不新增通知） |
| 本模块零写库、零 DataStore、零 JSON | Widget 分层例外：直连 AppContainer（§3.3 注释已声明授权） |

## 5. 依赖与版本号

| 依赖 | 版本 | 用法 | 落盘 |
|------|------|------|------|
| androidx.glance:glance-appwidget | 1.2.0 | `implementation(libs.glance.appwidget)` | app/build.gradle.kts（toml 已有） |
| android.app.Notification.ProgressStyle / Segment | 系统平台 API（**API 36+，compileSdk 36**） | Live Updates 进度样式 | FocusForegroundService.kt |
| AlarmManager.setAndAllowWhileIdle | 系统平台 API（API 23+） | 小组件 30 分钟兜底 | WidgetUpdater.kt |
| GlanceAppWidget / GlanceAppWidgetReceiver / updateAll | glance 1.2.0 | 小组件框架 | TomatoWidget.kt |

**WorkManager 不引入**（000 §8.2）；**勿混淆**：Live Updates 是通知样式 API，无需 `POST_NOTIFICATIONS` 之外任何权限。

## 6. 任务拆解

| 任务 | 文件（≤3） | 新增业务行数 | 验证命令 |
|------|-----------|-------------|---------|
| T1 构建与 Manifest | ① app/build.gradle.kts（+1 行）② AndroidManifest.xml（+receiver）③ res/xml/tomato_widget_info.xml | ~25 | `.\gradlew.bat :app:tasks` 配置期通过（glance 1.2.0 解析成功即验证） |
| T2 状态映射器 | ① widget/WidgetStateMapper.kt | ~50 | `.\gradlew.bat :app:compileDebugKotlin` |
| T3 小组件 UI | ① widget/TomatoWidget.kt | ~105 | 同上 |
| T4 刷新器 | ① widget/WidgetUpdater.kt | ~100 | `.\gradlew.bat clean assembleDebug` |
| T5 Live Updates + 接线 | ① FocusForegroundService.kt（patch，+EXTRA_TOTAL 语义）② TomatoApplication.kt（2 行） | ~40 | `.\gradlew.bat clean assembleDebug` |
| T6 单测 | ① WidgetStateMapperTest.kt（纯 JUnit） | 测试代码不计行数 | `.\gradlew.bat testDebugUnitTest` |

依赖顺序：T1 → T2 → T3 → T4 → T5 → T6 严格串行。

T6 用例要求（≥7）：
1. `statusLineIdle`：IDLE → 「点击开始番茄」
2. `statusLineFocus`：FOCUS + 25min remaining → 「专注中 25:00」
3. `formatRemainingClamp`：0→"00:00"、负→"00:00"、>99:59→"99:59"
4. `shouldRefreshPhaseChange`：old IDLE / new FOCUS → true
5. `shouldRefreshIdleNoChange`：old 与 new 均 IDLE 同计数 → false
6. `shouldRefreshCountChange`：IDLE 计数 3→4 → true
7. `shouldRefreshTicking`：FOCUS 剩余差 ≥1s → true；<1s → false

## 7. 验收步骤

```powershell
.\gradlew.bat clean assembleDebug
.\gradlew.bat testDebugUnitTest
# 静态自检：Grep "defaultPadding|setProgress\(endAt\)|now % 86_400_000L" path=app\src\main → 0 结果
adb shell dumpsys package com.tomato.clock | Select-String "uses-permission"
# 预期：uses-permission 仍为 9 条（本模块零新增）
adb shell dumpsys package com.tomato.clock | Select-String "WIDGET_REFRESH"
# 预期：自定义权限 com.tomato.clock.permission.WIDGET_REFRESH（signature）已声明
adb shell dumpsys package com.tomato.clock | Select-String "WidgetRefreshReceiver|TomatoWidgetReceiver"
# 预期：两个 receiver 均已注册（缺 WidgetRefreshReceiver 时 30 分钟兜底刷新静默失效）
```

人工验证（M11 出口条件）：
1. 桌面长按 → 小组件 → 添加「习刻」→ 显示今日番茄数（与看板一致）
2. App 完成一轮番茄 → 30 秒内小组件数字 +1（Room 变化 → refreshIfChanged 链路）
3. 点小组件 → 打开 App 番茄钟 tab
4. API 36 设备/模拟器：开始番茄 → 常驻通知呈进度条样式（ProgressStyle）+ 静态剩余时间文案；锁屏可见 chip
5. API 34/35 设备：同一构建 → 通知为 chronometer 倒计时（008 原行为），无崩溃
6. `adb shell am force-stop` → 重启 App → 小组件在 ≤30 分钟兜底周期内恢复正确数字（进程内存快照丢失后首刷强制）
7. `adb shell dumpsys alarm | Select-String "40_001"` → 滚动续排的 30 分钟刷新闹钟存在

文档义务：`doc/version.md` 追加 M11（019 部分，含「Live Updates 进度样式以 API 36 真机/模拟器验证记录」）；错误记入 `doc/mistake.md`。

## 8. 禁止清单

- 不许引入 WorkManager（小组件刷新一律 AlarmManager.setAndAllowWhileIdle，000 §8.2）
- 不许在低 API（<36）路径调用 ProgressStyle（一律 SDK_INT >= 36 门禁包裹；编译期 API 引用仅允许出现在门禁块内）
- 不许使用 RemoteViews 手写小组件（一律 Glance 1.2.0；两套方案并存即违规）
- 不许把小组件做成可交互计时器（点击仅打开 App；计时状态机唯一在 PomodoroViewModel/服务侧）
- 不许修改 008 FocusForegroundService 除 T5 patch（Live Updates 分支 + EXTRA_TOTAL）外的内容（service 生命周期/胶囊逻辑冻结）
- 不许新增通知渠道/通知 ID（复用 tomato_focus 渠道与 2001 ID；新渠道属 006/016 已冻结清单）
- 不许移除 WidgetRefreshReceiver 的 signature 级权限保护、action 校验与 5 秒频率限制（R2 补强 2；外部 App 伪造刷新广播的防线）
- 不许引入小米超级岛 SDK 或任何厂商推送依赖（000 §1.4 已定后续版本；本期零预埋）
- 不许在 widget 层写库或调度番茄状态变更（widget 只读投影；000 分层例外仅限「直连 AppContainer 读」）
- 000 §8 / §9 全局禁令继续生效
