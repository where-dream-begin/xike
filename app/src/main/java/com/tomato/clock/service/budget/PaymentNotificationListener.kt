package com.tomato.clock.service.budget

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.budget.PaymentCaptureParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 0.4.2 自动记账通道一：通知监听。
 *
 * 只在支付宝 / 微信的通知里找「支付成功 ¥xx」这类文案；用户在系统里授予「通知使用权」后才生效。
 * 读到的文字不出设备，也不落库，只做本地解析。
 */
class PaymentNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (PaymentCaptureParser.channelOf(pkg) == null) return
        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val text = buildString {
            listOf(
                Notification.EXTRA_TITLE, Notification.EXTRA_TEXT,
                Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT,
                Notification.EXTRA_SUMMARY_TEXT
            ).forEach { key ->
                extras.getCharSequence(key)?.let { if (it.isNotBlank()) append(it).append(' ') }
            }
        }
        val capture = PaymentCaptureParser.parse(pkg, text) ?: return
        val recorder = applicationContext.appContainer.budgetAutoRecorder
        scope.launch { recorder.record(capture) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
