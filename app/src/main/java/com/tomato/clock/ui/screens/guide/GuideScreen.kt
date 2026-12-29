package com.tomato.clock.ui.screens.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.di.appContainer
import com.tomato.clock.ui.components.GlassHairline
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassSectionHead
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.GlassTag
import com.tomato.clock.ui.components.GlassTopbar
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette

/**
 * 0.4.27 用户指引：新用户三步上手 + 功能地图 + 常见问题。
 * 与「权限中心」配对——功能不生效时先来这边看原因，再去权限中心统一授权。
 */
@Composable
fun GuideScreen(
    onClose: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenHome: (() -> Unit)? = null
) {
    val p = rememberGlassPalette()
    val context = androidx.compose.ui.platform.LocalContext.current
    // 0.4.27：看过一次指引即标记完成，避免每次启动都自动弹出
    androidx.compose.runtime.LaunchedEffect(Unit) {
        runCatching {
            context.applicationContext.appContainer.settingsRepository.markOnboardingDone()
        }
    }

    Column(Modifier.fillMaxSize()) {
        GlassTopbar(
            title = "使用指引",
            subtitle = "三步上手 · 功能地图 · 常见问题",
            onBack = onClose,
            trailing = { GlassPillButton(text = "关闭", onClick = onClose) }
        )
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // —— 快速上手 ——
            GlassSectionHead("三步上手")
            GuideStep(
                index = "1",
                title = "把要做的事丢进来",
                body = "在待办页底部输入框直接打字（AI 会自动拆成可执行的小任务，信息不全会先追问）；" +
                    "长任务可点「拆成番茄循环」。也可以点 + 手动添加。"
            )
            GuideStep(
                index = "2",
                title = "开一个番茄专注",
                body = "点待办进入专注页开始计时；期间切走会被拉回，严格模式还会屏蔽通知。" +
                    "专注结束自动勾选待办并记录学习时长。"
            )
            GuideStep(
                index = "3",
                title = "每天看一眼总结",
                body = "每日总结会自动汇总当天的待办完成、专注时长、复习与消费情况；" +
                    "次日早上 7 点会补生成昨天缺失的总结。"
            )

            // —— 功能地图 ——
            GlassSectionHead("功能地图")
            GuideModule("番茄钟", "计时、循环番茄、专注胶囊与后台下一轮")
            GuideModule("目标与计划", "设定目标，AI 自动拆解成待办与阶段计划")
            GuideModule("AI 讲题", "拍照/选图 → 自动预裁与透视矫正 → 确认题干 → 讲解；可调 0.75–3 倍速")
            GuideModule("复习卡片", "遗忘曲线排期，待办完成后可一键建卡")
            GuideModule("健康", "睡眠/步数/心率同步、起床识别与作息分析")
            GuideModule("预算记账", "手动记账 + 支付通知自动记账，周报与 AI 管家")
            GuideModule("工作空间", "Markdown 文档与笔记照片，支持 AI 讲题与复习联动")
            GuideModule("备份恢复", "导出/导入全部数据；导出时可设置口令加密")

            // —— 权限 ——
            GlassSectionHead("授权")
            GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "习刻用到的系统授权（通知、悬浮窗、无障碍、健康连接、相机等）已全部集中在「权限中心」，" +
                            "未授权的功能会静默降级——提醒不响、自动记账失效都可以在那里一眼排查。",
                        fontSize = 12.sp, lineHeight = 18.sp, color = p.muted
                    )
                    GlassPillButton(text = "打开权限中心", onClick = onOpenPermissions)
                }
            }

            // —— FAQ ——
            GlassSectionHead("常见问题")
            GuideFaq(
                q = "AI 没反应 / 拆解失败？",
                a = "到 设置 → AI 配置 添加服务商地址与密钥并勾选模型；网络受限可开启镜像优先。"
            )
            GuideFaq(
                q = "讲题把数字看错了？",
                a = "识别后会先弹「确认题干」页，模型看不清的地方会标出来，改好再开始讲解。"
            )
            GuideFaq(
                q = "提醒不响 / 后台被杀？",
                a = "打开权限中心，把通知、精确闹钟、电池豁免、自启动全部点亮。"
            )
            GuideFaq(
                q = "自动记账一直没记录？",
                a = "权限中心确认「通知使用权」或「无障碍」至少一个已授权，并在预算页打开自动记账开关。"
            )
            GuideFaq(
                q = "数据会不会丢？",
                a = "设置 → 导出备份（可加密），换机后在设置里导入即可恢复全部数据。"
            )

            if (onOpenHome != null) {
                Spacer(Modifier.height(4.dp))
                GlassPillButton(text = "开始使用", onClick = onOpenHome)
            }
        }
    }
}

@Composable
private fun GuideStep(index: String, title: String, body: String) {
    val p = rememberGlassPalette()
    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassTag(index, InkToneKind.Accent)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Text(body, fontSize = 11.5.sp, lineHeight = 17.sp, color = p.muted)
            }
        }
    }
}

@Composable
private fun GuideModule(name: String, desc: String) {
    val p = rememberGlassPalette()
    GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(name, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Text(desc, fontSize = 11.5.sp, lineHeight = 17.sp, color = p.muted)
        }
    }
}

@Composable
private fun GuideFaq(q: String, a: String) {
    val p = rememberGlassPalette()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(q, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.text)
        Text(a, fontSize = 11.5.sp, lineHeight = 17.sp, color = p.muted)
        Spacer(Modifier.height(6.dp))
        GlassHairline()
    }
}
