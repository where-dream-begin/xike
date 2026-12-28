package com.tomato.clock.ui.screens.analyze

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.di.appContainer
import com.tomato.clock.ui.components.InkSectionHead
import com.tomato.clock.ui.components.InkTag
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.InkTopbar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 14 天报告历史页（011 §3.4，墨刻对齐 design/inkwell/report.html）：倒序 study_reports，observeAll 流 */
@Composable
fun ReportHistoryScreen(onClose: () -> Unit, onOpenDetail: ((String) -> Unit)? = null) {
    val container = LocalContext.current.appContainer
    val reports by container.studyContainer.studyReportRepository.observeAll()
        .collectAsState(initial = emptyList())
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.CHINA) }
    val recent = reports.take(14)

    Column(Modifier.fillMaxSize()) {
        InkTopbar(title = "学习报告", onBack = onClose)
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            InkSectionHead(
                title = "近 14 天",
                trailing = {
                    Text(
                        text = "${recent.size} 条 · 倒序",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            )
            if (recent.isEmpty()) {
                Text(
                    text = "暂无报告，完成一个待办后自动生成",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(recent, key = { it.id }) { report ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenDetail?.invoke(report.date) }
                                .padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Text(
                                    text = report.date.takeLast(5),   // MM-dd
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    letterSpacing = 1.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = report.score.toString(),
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 24.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Text(
                                        " / 100",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(bottom = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = report.classification,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = report.overallSummary.ifBlank { "暂无摘要" },
                                fontSize = 13.sp,
                                lineHeight = 21.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                InkTag(
                                    if (report.aiGenerated) "AI 生成" else "本地规则",
                                    if (report.aiGenerated) InkToneKind.Info else InkToneKind.Neutral
                                )
                                Text(
                                    "生成于 ${timeFormat.format(Date(report.generatedAt))}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        }
                    }
                    item {
                        Text(
                            text = "同一天重复生成会覆盖上一版",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}