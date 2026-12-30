package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * 知识库 / 工作空间文档（M12 之后的融合升级）。
 * - kind = "upload" / "photo" / "note"：todospace 中用户上传并解析的资料（todoId 指所属待办）
 * - kind = "summary"：待办完成时生成的 MD 总结（存放在全局 workspace，可按 subject/tags/索引被 AI 调用）
 */
@Entity(tableName = "workspace_docs", indices = [Index("todoId"), Index("subject"), Index("kind")])
data class WorkspaceDocEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val todoId: Long? = null,
    val goalId: Long? = null,
    val subject: String = "",
    val title: String,
    val content: String,
    val tags: String = "",
    val sourceName: String = "",
    /** 0.4.70：跨待办引用副本指向源文档 id（0 = 非引用）；源文档编辑时按它同步副本内容 */
    val refDocId: Long = 0,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * 0.4.5 列表查询的正文预览上限（字符）。
 * 上传的资料全文可能达到百万字（≈3MB UTF-8），超过 Android CursorWindow 的单行上限，
 * 一旦 SELECT 整行就会抛 SQLiteBlobTooBigException，把聊天页 / 文件页整个打崩。
 * 因此列表一律只取预览，全文改用 [WorkspaceDao.contentSlice] 分段读取。
 */
const val WORKSPACE_DOC_PREVIEW_CHARS = 4000

/** 打开文档详情时最多渲染的正文字符数：再长 Compose 排版会卡住，剩余部分提示用 read_document 读 */
const val WORKSPACE_DOC_DIALOG_CHARS = 50_000

/** 文档真实正文长度（预览列不带这个信息，索引与 read_document 提示需要它） */
data class WorkspaceDocLength(val id: Long, val len: Int)

@Dao
interface WorkspaceDao {
    // —— 列表查询：substr 预览，永不整行读取 ——

    @Query("SELECT id, kind, todoId, goalId, subject, title, substr(content, 1, 4000) AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs ORDER BY updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<WorkspaceDocEntity>>

    @Query("SELECT id, kind, todoId, goalId, subject, title, substr(content, 1, 4000) AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs WHERE subject = :subject ORDER BY updatedAt DESC, id DESC")
    fun observeBySubject(subject: String): Flow<List<WorkspaceDocEntity>>

    @Query("SELECT id, kind, todoId, goalId, subject, title, substr(content, 1, 4000) AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs WHERE todoId = :todoId ORDER BY createdAt ASC, id ASC")
    fun observeByTodo(todoId: Long): Flow<List<WorkspaceDocEntity>>

    @Query("SELECT id, kind, todoId, goalId, subject, title, substr(content, 1, 4000) AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs WHERE todoId = :todoId ORDER BY createdAt ASC, id ASC")
    suspend fun getByTodo(todoId: Long): List<WorkspaceDocEntity>

    @Query("SELECT id, kind, todoId, goalId, subject, title, substr(content, 1, 4000) AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs WHERE subject = :subject ORDER BY updatedAt DESC, id DESC")
    suspend fun getBySubject(subject: String): List<WorkspaceDocEntity>

    @Query("SELECT id, kind, todoId, goalId, subject, title, substr(content, 1, 4000) AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs ORDER BY updatedAt DESC, id DESC")
    suspend fun getAll(): List<WorkspaceDocEntity>

    @Query("SELECT id, kind, todoId, goalId, subject, title, substr(content, 1, 4000) AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs WHERE kind = 'summary' ORDER BY updatedAt DESC, id DESC")
    suspend fun getSummaries(): List<WorkspaceDocEntity>

    @Query("SELECT id, kind, todoId, goalId, subject, title, substr(content, 1, 4000) AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs WHERE kind != 'summary' ORDER BY updatedAt DESC, id DESC")
    suspend fun getSources(): List<WorkspaceDocEntity>

    @Query("SELECT id, kind, todoId, goalId, subject, title, substr(content, 1, 4000) AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs WHERE kind = 'summary' AND todoId = :todoId ORDER BY id DESC LIMIT 1")
    suspend fun getSummaryForTodo(todoId: Long): WorkspaceDocEntity?

    @Query("SELECT id, kind, todoId, goalId, subject, title, substr(content, 1, 4000) AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs WHERE id = :id")
    suspend fun getById(id: Long): WorkspaceDocEntity?

    /** 0.4.70：目标待办下是否已引用过同一份源文档（按 refDocId 判重，比来源文案更可靠） */
    @Query("SELECT id FROM workspace_docs WHERE kind = 'reference' AND todoId = :todoId AND refDocId = :refDocId LIMIT 1")
    suspend fun findReferenceCopy(todoId: Long, refDocId: Long): Long?

    /** 0.4.70：源文档被编辑后，把新标题/正文/标签同步到所有引用副本，消除模块间内容割裂 */
    @Query("UPDATE workspace_docs SET title = :title, content = :content, tags = :tags, updatedAt = :now WHERE kind = 'reference' AND refDocId = :sourceId")
    suspend fun syncReferenceCopies(sourceId: Long, title: String, content: String, tags: String, now: Long): Int

    // —— 全文读取：SQL 侧切片，返回值本身就是一小段，不受 CursorWindow 限制 ——

    /** 读取正文 [start, start+length) 的一段；start 从 1 开始（SQLite substr 语义） */
    @Query("SELECT substr(content, :start, :length) FROM workspace_docs WHERE id = :id")
    suspend fun contentSlice(id: Long, start: Int, length: Int): String?

    /** 正文真实字符数（用于索引里的「N 字」与 read_document 的剩余提示） */
    @Query("SELECT length(content) FROM workspace_docs WHERE id = :id")
    suspend fun contentLength(id: Long): Int?

    /** 一次取回所有文档的真实长度，避免索引阶段逐条查询 */
    @Query("SELECT id, length(content) AS len FROM workspace_docs")
    suspend fun contentLengths(): List<WorkspaceDocLength>

    @Insert
    suspend fun insert(doc: WorkspaceDocEntity): Long

    @Update
    suspend fun update(doc: WorkspaceDocEntity)

    /**
     * 0.4.9：只更新可编辑字段，避免把列表的 4000 字预览当成全文写回。
     * 调用方必须先用 contentSlice 读取全文，再在用户确认保存后调用。
     */
    @Query("UPDATE workspace_docs SET title = :title, content = :content, tags = :tags, updatedAt = :now WHERE id = :id")
    suspend fun updateEditable(id: Long, title: String, content: String, tags: String, now: Long): Int

    @Query("DELETE FROM workspace_docs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM workspace_docs WHERE todoId = :todoId AND kind != 'summary'")
    suspend fun deleteSourcesForTodo(todoId: Long)

    // —— 0.4.18 备份：元数据列表（不带正文，避免超大文档触发 CursorWindow 限制），正文按切片读取 ——

    @Query("SELECT id, kind, todoId, goalId, subject, title, '' AS content, tags, sourceName, refDocId, createdAt, updatedAt FROM workspace_docs ORDER BY id ASC")
    suspend fun getAllMetaForBackup(): List<WorkspaceDocEntity>

    @Query("DELETE FROM workspace_docs")
    suspend fun clearAll()
}
