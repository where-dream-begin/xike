package com.tomato.clock.service.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.ui.theme.TomatoTheme

/**
 * Health Connect 权限说明页（平台要求：Manifest 声明 ACTION_SHOW_PERMISSIONS_RATIONALE 的 Activity）。
 * 用户在 Health Connect 中查看「为什么习刻需要睡眠数据」时进入本页。
 */
class HealthPermissionActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TomatoTheme {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)
                ) {
                    Text("习刻读取睡眠数据说明", fontSize = 20.sp)
                    Text(
                        "习刻只读取你的睡眠时段（入睡 / 起床时间），用于：\n\n" +
                            "1. 自动补全作息记录，免去手动打卡；\n" +
                            "2. 在你起床后生成一份睡眠分析，并发送通知；\n" +
                            "3. 把分析写入「我的文件 · 作息」，供智能管家检索。\n\n" +
                            "数据只保存在本机，不会上传；你可以随时在 Health Connect 中撤销授权。\n\n" +
                            "使用 Gadgetbridge 时，请在 Gadgetbridge 中开启「同步到 Health Connect」，习刻即可自动读到设备睡眠数据。",
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }
        }
    }
}
