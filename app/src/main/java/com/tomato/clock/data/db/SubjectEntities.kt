package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 0.4.9 学科（subjectspace）本身可持久化：允许先建一个空学科，把文件拖入后再累积资料。
 * 名字直接作为主键，工作区文档与待办仍用同一个名字关联，不改动既有数据结构。
 */
@Entity(tableName = "subjects")
data class SubjectEntity(
    @PrimaryKey val name: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Dao
interface SubjectDao {
    @Query("SELECT name, createdAt, updatedAt FROM subjects ORDER BY createdAt ASC, name ASC")
    fun observeAll(): Flow<List<SubjectEntity>>

    @Query("SELECT name, createdAt, updatedAt FROM subjects ORDER BY createdAt ASC, name ASC")
    suspend fun getAll(): List<SubjectEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(subject: SubjectEntity): Long

    @Query("UPDATE subjects SET name = :newName, updatedAt = :now WHERE name = :oldName")
    suspend fun renameSubject(oldName: String, newName: String, now: Long): Int

    @Query("DELETE FROM subjects WHERE name = :name")
    suspend fun deleteSubject(name: String): Int

    @Query("UPDATE workspace_docs SET subject = :newName, updatedAt = :now WHERE subject = :oldName")
    suspend fun renameDocSubject(oldName: String, newName: String, now: Long): Int

    @Query("UPDATE workspace_docs SET subject = :newName, updatedAt = :now WHERE id = :id")
    suspend fun moveDoc(id: Long, newName: String, now: Long): Int

    @Query("UPDATE todos SET subject = :newName, updatedAt = :now WHERE subject = :oldName")
    suspend fun renameTodoSubject(oldName: String, newName: String, now: Long): Int

    @Query("UPDATE note_photos SET subject = :newName WHERE subject = :oldName")
    suspend fun renameNoteSubject(oldName: String, newName: String): Int

    @Query("UPDATE review_cards SET subject = :newName WHERE subject = :oldName")
    suspend fun renameReviewSubject(oldName: String, newName: String): Int

    /** 学科对话 scopeId 由名字 hash 得出；改名时平移消息与摘要，历史不会失联。 */
    @Query("UPDATE chat_messages SET scopeId = :newScopeId WHERE scopeType = 3 AND scopeId = :oldScopeId")
    suspend fun renameChatMessages(oldScopeId: Long, newScopeId: Long): Int

    @Query("UPDATE chat_summaries SET scopeKey = :newKey WHERE scopeKey = :oldKey")
    suspend fun renameChatSummary(oldKey: String, newKey: String): Int

    /** 0.4.18：备份恢复前清空 */
    @Query("DELETE FROM subjects")
    suspend fun clearAll()
}
