package com.tomato.clock.data.repository

import androidx.room.withTransaction
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.SubjectDao
import com.tomato.clock.data.db.SubjectEntity
import com.tomato.clock.data.db.WorkspaceDao
import kotlinx.coroutines.flow.Flow

/** 学科名输入规则：UI、DAO 与 AI 归类结果共用，避免异常名字破坏 subjectspace。 */
object SubjectNames {
    const val UNASSIGNED = "未分学科"
    const val MAX_LENGTH = 24

    fun clean(raw: String): String = raw.trim().replace(Regex("[\\s\\u3000]+"), " ")

    /** 返回 null 表示可用，否则是给用户看的原因。 */
    fun validate(raw: String): String? {
        val name = clean(raw)
        if (name.isEmpty()) return "学科名不能为空"
        if (name == UNASSIGNED) return "「未分学科」是系统分组，不能用作自定义学科名"
        if (name.length > MAX_LENGTH) return "学科名最多 $MAX_LENGTH 个字"
        if (name.any { it.isISOControl() }) return "学科名里有不可见控制字符"
        return null
    }
}

interface SubjectRepository {
    fun observeAll(): Flow<List<SubjectEntity>>
    suspend fun getAll(): List<SubjectEntity>
    suspend fun ensure(name: String): Boolean
    /** 新建空学科；返回 null 表示成功，否则是原因。 */
    suspend fun create(name: String): String?
    /** 改名并级联已有资料、待办、笔记、复习卡与学科对话；返回 null 表示成功。 */
    suspend fun rename(oldName: String, newName: String): String?
    /** 把一份资料移动到目标学科（老师可拖拽或通过选择器触发）；返回 null 表示成功。 */
    suspend fun moveDocument(docId: Long, target: String): String?
}

class SubjectRepositoryImpl(
    private val database: AppDatabase,
    private val dao: SubjectDao,
    private val workspaceDao: WorkspaceDao
) : SubjectRepository {
    override fun observeAll(): Flow<List<SubjectEntity>> = dao.observeAll()
    override suspend fun getAll(): List<SubjectEntity> = dao.getAll()

    override suspend fun ensure(name: String): Boolean {
        val cleaned = SubjectNames.clean(name)
        if (SubjectNames.validate(cleaned) != null) return false
        if (dao.getAll().any { it.name.equals(cleaned, ignoreCase = true) }) return true
        val now = System.currentTimeMillis()
        dao.insert(SubjectEntity(cleaned, now, now))
        return true
    }

    override suspend fun create(name: String): String? {
        val cleaned = SubjectNames.clean(name)
        SubjectNames.validate(cleaned)?.let { return it }
        val existing = dao.getAll()
        if (existing.any { it.name.equals(cleaned, ignoreCase = true) }) return "已经有「$cleaned」这个学科了"
        val now = System.currentTimeMillis()
        dao.insert(SubjectEntity(cleaned, now, now))
        return null
    }

    override suspend fun rename(oldName: String, newName: String): String? {
        val old = SubjectNames.clean(oldName)
        val new = SubjectNames.clean(newName)
        if (old == SubjectNames.UNASSIGNED) return "未分学科是待整理分组，不能重命名"
        SubjectNames.validate(new)?.let { return it }
        if (old == new) return null
        return try {
            database.withTransaction {
                val rows = dao.getAll()
                if (rows.any { it.name != old && it.name.equals(new, ignoreCase = true) }) {
                    return@withTransaction "已经有「$new」这个学科了"
                }
                val now = System.currentTimeMillis()
                val oldRow = rows.firstOrNull { it.name == old }
                if (oldRow != null) {
                    dao.renameSubject(old, new, now)
                } else {
                    dao.insert(SubjectEntity(new, now, now))
                }
                dao.renameDocSubject(old, new, now)
                dao.renameTodoSubject(old, new, now)
                dao.renameNoteSubject(old, new)
                dao.renameReviewSubject(old, new)
                val oldScope = ChatScope.subjectId(old)
                val newScope = ChatScope.subjectId(new)
                if (oldScope != newScope) {
                    dao.renameChatMessages(oldScope, newScope)
                    dao.renameChatSummary("3:$oldScope", "3:$newScope")
                }
                null
            }
        } catch (e: Exception) {
            "改名失败：${e.message ?: "数据库写入异常"}"
        }
    }

    override suspend fun moveDocument(docId: Long, target: String): String? {
        val cleaned = SubjectNames.clean(target)
        // 空串表示放回「未分学科」待整理，不建同名自定义学科。
        if (cleaned.isNotEmpty()) SubjectNames.validate(cleaned)?.let { return it }
        val now = System.currentTimeMillis()
        return try {
            database.withTransaction {
                if (cleaned.isNotEmpty()) {
                    val canonical = dao.getAll().firstOrNull { it.name.equals(cleaned, ignoreCase = true) }?.name ?: cleaned
                    dao.insert(SubjectEntity(canonical, now, now))
                    if (dao.moveDoc(docId, canonical, now) == 0) "文档不存在，可能已经被删除" else null
                } else {
                    if (dao.moveDoc(docId, "", now) == 0) "文档不存在，可能已经被删除" else null
                }
            }
        } catch (e: Exception) {
            "移动失败：${e.message ?: "数据库写入异常"}"
        }
    }
}
