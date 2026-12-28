package com.tomato.clock.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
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

/**
 * 桌面小组件（需求 #16）：今日番茄数 + 专注状态。
 * 数据源：Room 经 AppContainer（000 §3.1 widget 层例外允许直连 AppContainer——
 * widget 无 Activity 上下文，ViewModel 体系不适用，此处为架构师授权的分层例外）。
 * 刷新：WidgetUpdater（Room 观察 + 30 分钟 AlarmManager 兜底）。
 */
object TomatoWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = WidgetUpdater.collectSnapshot(context)
        provideContent {
            GlanceTheme {
                Column(
                    modifier = GlanceModifier.fillMaxSize().padding(12.dp)
                        .background(ColorProvider(Color(0xCCB3341C)))
                        .clickable(actionRunCallback<OpenAppAction>()),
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
                            modifier = GlanceModifier.padding(4.dp)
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
