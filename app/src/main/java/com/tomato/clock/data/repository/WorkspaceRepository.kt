package com.tomato.clock.data.repository

import com.tomato.clock.data.db.WorkspaceDao
import com.tomato.clock.data.db.WorkspaceDocEntity
import kotlinx.coroutines.flow.Flow

/** 0.4.70：跨待办引用拷贝的三种结果（UI 按结果给出不同提示，不再各自拼装逻辑） */
sealed class ReferenceCopyResult {
    /** chars = 实际拷入的整篇字数 */
    data class Ok(val id: Long, val chars: Int) : ReferenceCopyResult()
    data class Duplicate(val existingId: Long) : ReferenceCopyResult()
    object SourceMissing : ReferenceCopyResult()
}

/** 分层知识空间：todospace / subjectspace / 全局 workspace 共用的文档仓储 */
interface WorkspaceRepository {
    fun observeAll(): Flow<List<WorkspaceDocEntity>>
    fun observeBySubject(subject: String): Flow<List<WorkspaceDocEntity>>
    fun observeByTodo(todoId: Long): Flow<List<WorkspaceDocEntity>>
    suspend fun getByTodo(todoId: Long): List<WorkspaceDocEntity>
    suspend fun getBySubject(subject: String): List<WorkspaceDocEntity>
    suspend fun getAll(): List<WorkspaceDocEntity>
    suspend fun getSummaries(): List<WorkspaceDocEntity>
    suspend fun getSources(): List<WorkspaceDocEntity>
    suspend fun getSummaryForTodo(todoId: Long): WorkspaceDocEntity?
    suspend fun getById(id: Long): WorkspaceDocEntity?
    /**
     * 0.4.5 分段读取正文：列表接口只返回预览（[com.tomato.clock.data.db.WORKSPACE_DOC_PREVIEW_CHARS] 字），
     * 全文必须按 [offset, offset+length) 切片读取——单行超过 CursorWindow 会抛 SQLiteBlobTooBigException。
     * @param offset 0 起的字符偏移
     */
    suspend fun contentSlice(id: Long, offset: Int, length: Int): String?
    /** 正文真实字符数 */
    suspend fun contentLength(id: Long): Int?
    /**
     * 0.4.67 分段读全文（每段 5 万字，绕开 CursorWindow 单行上限）。
     * 列表/getById 只返回预览，需要整篇正文（如跨待办引用拷贝）必须走这里。
     * 返回 null 表示文档不存在或读取失败。
     */
    suspend fun readFullContent(id: Long): String? = null
    /** 所有文档的真实长度（id → 字数），供资料索引一次性取回 */
    suspend fun contentLengths(): Map<Long, Int>
    suspend fun addSource(
        todoId: Long?, goalId: Long?, subject: String, kind: String,
        title: String, content: String, tags: String = "", sourceName: String = "", now: Long,
        refDocId: Long = 0
    ): Long

    /**
     * 0.4.70：把源文档整篇（分段读全文，绝不用 4000 字预览）拷贝为目标待办的引用副本。
     * 判重按 refDocId；拷贝后副本与源文档保持内容同步（见 [editDocument]）。
     * 源文档不存在返回 [ReferenceCopyResult.SourceMissing]。
     */
    suspend fun copyReferenceToTodo(
        sourceDocId: Long, targetTodoId: Long, targetGoalId: Long?, targetSubject: String,
        sourceLabel: String, now: Long
    ): ReferenceCopyResult = ReferenceCopyResult.SourceMissing
    suspend fun saveSummary(
        todoId: Long, goalId: Long?, subject: String, title: String,
        content: String, tags: String, now: Long
    ): Long
    suspend fun update(doc: WorkspaceDocEntity)
    suspend fun deleteById(id: Long)

    /** 0.4.9：MD 编辑器保存（只改标题/正文/标签，不会用列表预览覆盖长文档）。返回是否写入成功。 */
    suspend fun editDocument(id: Long, title: String, content: String, tags: String, now: Long): Boolean = false
}

class WorkspaceRepositoryImpl(private val dao: WorkspaceDao) : WorkspaceRepository {
    override fun observeAll(): Flow<List<WorkspaceDocEntity>> = dao.observeAll()
    override fun observeBySubject(subject: String): Flow<List<WorkspaceDocEntity>> = dao.observeBySubject(subject)
    override fun observeByTodo(todoId: Long): Flow<List<WorkspaceDocEntity>> = dao.observeByTodo(todoId)
    override suspend fun getByTodo(todoId: Long): List<WorkspaceDocEntity> = dao.getByTodo(todoId)
    override suspend fun getBySubject(subject: String): List<WorkspaceDocEntity> = dao.getBySubject(subject)
    override suspend fun getAll(): List<WorkspaceDocEntity> = dao.getAll()
    override suspend fun getSummaries(): List<WorkspaceDocEntity> = dao.getSummaries()
    override suspend fun getSources(): List<WorkspaceDocEntity> = dao.getSources()
    override suspend fun getSummaryForTodo(todoId: Long): WorkspaceDocEntity? = dao.getSummaryForTodo(todoId)
    override suspend fun getById(id: Long): WorkspaceDocEntity? = dao.getById(id)

    override suspend fun contentSlice(id: Long, offset: Int, length: Int): String? {
        if (length <= 0) return ""
        return dao.contentSlice(id, start = offset.coerceAtLeast(0) + 1, length = length)
    }

    override suspend fun contentLength(id: Long): Int? = dao.contentLength(id)

    override suspend fun readFullContent(id: Long): String? {
        val total = dao.contentLength(id) ?: return null
        if (total <= 0) return ""
        val sb = StringBuilder()
        // 0.4.70：SQLite substr/length 按「码点」计数，Kotlin length 按 UTF-16 单元计数；
        // 含 emoji 等增补字符时用 length 推进偏移会跳读/截断，必须用码点数推进。
        var start = 1
        while (start <= total) {
            val part = dao.contentSlice(id, start, 50_000) ?: return null
            if (part.isEmpty()) break
            sb.append(part)
            start += part.codePointCount(0, part.length)
        }
        return sb.toString()
    }

    override suspend fun contentLengths(): Map<Long, Int> =
        dao.contentLengths().associate { it.id to it.len }

    override suspend fun addSource(
        todoId: Long?, goalId: Long?, subject: String, kind: String,
        title: String, content: String, tags: String, sourceName: String, now: Long,
        refDocId: Long
    ): Long = dao.insert(
        WorkspaceDocEntity(
            kind = kind, todoId = todoId, goalId = goalId, subject = subject,
            title = title, content = content, tags = tags, sourceName = sourceName,
            refDocId = refDocId, createdAt = now, updatedAt = now
        )
    )

    override suspend fun copyReferenceToTodo(
        sourceDocId: Long, targetTodoId: Long, targetGoalId: Long?, targetSubject: String,
        sourceLabel: String, now: Long
    ): ReferenceCopyResult {
        val src = dao.getById(sourceDocId) ?: return ReferenceCopyResult.SourceMissing
        dao.findReferenceCopy(targetTodoId, sourceDocId)?.let { return ReferenceCopyResult.Duplicate(it) }
        val full = readFullContent(sourceDocId) ?: src.content
        val id = dao.insert(
            WorkspaceDocEntity(
                kind = "reference", todoId = targetTodoId, goalId = targetGoalId,
                subject = targetSubject, title = src.title, content = full,
                tags = src.tags, sourceName = sourceLabel, refDocId = sourceDocId,
                createdAt = now, updatedAt = now
            )
        )
        return ReferenceCopyResult.Ok(id, full.length)
    }

    /** 同一待办只保留一份完成总结（重复完成时覆盖更新） */
    override suspend fun saveSummary(
        todoId: Long, goalId: Long?, subject: String, title: String,
        content: String, tags: String, now: Long
    ): Long {
        val old = dao.getSummaryForTodo(todoId)
        if (old != null) {
            dao.update(old.copy(goalId = goalId, subject = subject, title = title, content = content, tags = tags, updatedAt = now))
            return old.id
        }
        return dao.insert(
            WorkspaceDocEntity(
                kind = "summary", todoId = todoId, goalId = goalId, subject = subject,
                title = title, content = content, tags = tags, sourceName = "",
                createdAt = now, updatedAt = now
            )
        )
    }

    override suspend fun update(doc: WorkspaceDocEntity) = dao.update(doc)
    override suspend fun deleteById(id: Long) = dao.deleteById(id)

    override suspend fun editDocument(id: Long, title: String, content: String, tags: String, now: Long): Boolean {
        val ok = dao.updateEditable(id, title = title, content = content, tags = tags, now = now) > 0
        // 0.4.70：源文档被编辑 → 所有引用它的待办空间副本同步标题/正文/标签，模块间不再各看各的
        if (ok) dao.syncReferenceCopies(id, title = title, content = content, tags = tags, now = now)
        return ok
    }
}
