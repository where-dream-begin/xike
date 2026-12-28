package com.tomato.clock.data.repository

import android.content.Context
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.service.health.HealthSnapshotStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 数据初始化（2026-12-27）：
 * 清空 Room 全部表（目标 / 待办 / 番茄 / 睡眠 / 报告 / 复习卡 / 笔记 / 对话 / 知识库文档 / 规划）
 * + 删除笔记照片文件 + 清空健康快照。
 *
 * 明确保留：DataStore 中的 AI 配置（Base URL / 模型 / API Key）与授权开关——
 * 用户要求「所有数据初始化，但不要改 API Key」。
 */
class DataResetRunner(
    private val context: Context,
    private val database: AppDatabase,
    private val healthSnapshotStore: HealthSnapshotStore
) {

    suspend fun resetAllKeepAiKey() = withContext(Dispatchers.IO) {
        database.clearAllTables()
        File(context.filesDir, "photos").deleteRecursively()
        healthSnapshotStore.clear()
    }
}
