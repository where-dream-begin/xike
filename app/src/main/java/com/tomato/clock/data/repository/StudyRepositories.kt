package com.tomato.clock.data.repository

import com.tomato.clock.data.db.*
import kotlinx.coroutines.flow.Flow

interface NotePhotoRepository {
    fun observeAll(): Flow<List<NotePhotoEntity>>
    suspend fun get(id: Long): NotePhotoEntity?
    suspend fun add(subject: String, todoId: Long?, photoPath: String, takenAt: Long): Long
    suspend fun saveAiAnalysis(id: Long, aiAnalysis: String?)
    suspend fun updatePhotoPath(id: Long, photoPath: String)
    suspend fun remove(id: Long)
}

class NotePhotoRepositoryImpl(private val dao: NotePhotoDao) : NotePhotoRepository {

    override fun observeAll(): Flow<List<NotePhotoEntity>> = dao.observeAll()

    override suspend fun get(id: Long): NotePhotoEntity? = dao.getById(id)

    override suspend fun add(subject: String, todoId: Long?, photoPath: String, takenAt: Long): Long =
        dao.insert(NotePhotoEntity(todoId = todoId, subject = subject, photoPath = photoPath, takenAt = takenAt, aiAnalysis = null))

    override suspend fun saveAiAnalysis(id: Long, aiAnalysis: String?) = dao.updateAiAnalysis(id, aiAnalysis)

    override suspend fun updatePhotoPath(id: Long, photoPath: String) = dao.updatePhotoPath(id, photoPath)

    override suspend fun remove(id: Long) = dao.deleteById(id)
}

interface ReviewCardRepository {
    fun observeAll(): Flow<List<ReviewCardEntity>>
    suspend fun get(id: Long): ReviewCardEntity?
    suspend fun getAll(): List<ReviewCardEntity>
    suspend fun getDue(now: Long, limit: Int): List<ReviewCardEntity>
    suspend fun countDue(now: Long): Int
    suspend fun add(subject: String, front: String, back: String, todoId: Long?,
                    dueAt: Long, createdAt: Long): Long
    suspend fun updateCard(card: ReviewCardEntity)
}

class ReviewCardRepositoryImpl(private val dao: ReviewCardDao) : ReviewCardRepository {

    override fun observeAll(): Flow<List<ReviewCardEntity>> = dao.observeAll()

    override suspend fun get(id: Long): ReviewCardEntity? = dao.getById(id)

    override suspend fun getAll(): List<ReviewCardEntity> = dao.getAll()

    override suspend fun getDue(now: Long, limit: Int): List<ReviewCardEntity> = dao.getDue(now, limit)

    override suspend fun countDue(now: Long): Int = dao.countDue(now)

    /** 新卡初始态：FSRS 字段全 0、phase=0（新增），首次复习时由 013 的 FSRS 排程覆写 */
    override suspend fun add(subject: String, front: String, back: String, todoId: Long?,
                             dueAt: Long, createdAt: Long): Long =
        dao.insert(
            ReviewCardEntity(
                todoId = todoId, subject = subject, front = front, back = back,
                stability = 0.0, difficulty = 0.0, intervalDays = 0, dueAt = dueAt,
                lastReviewAt = 0, reviewCount = 0, lapses = 0, phase = 0, createdAt = createdAt
            )
        )

    override suspend fun updateCard(card: ReviewCardEntity) = dao.update(card)
}

interface ReviewLogRepository {
    fun observeByCard(cardId: Long): Flow<List<ReviewLogEntity>>
    suspend fun record(cardId: Long, rating: Int, reviewedAt: Long, elapsedDays: Int): Long
    // 014 T2 契约扩展（014 授权的唯一跨文档变更之一）
    suspend fun getByRange(startMillis: Long, endMillis: Long): List<ReviewLogEntity>
}

class ReviewLogRepositoryImpl(private val dao: ReviewLogDao) : ReviewLogRepository {

    override fun observeByCard(cardId: Long): Flow<List<ReviewLogEntity>> = dao.observeByCard(cardId)

    override suspend fun record(cardId: Long, rating: Int, reviewedAt: Long, elapsedDays: Int): Long =
        dao.insert(ReviewLogEntity(cardId = cardId, rating = rating, reviewedAt = reviewedAt, elapsedDays = elapsedDays))

    override suspend fun getByRange(startMillis: Long, endMillis: Long): List<ReviewLogEntity> =
        dao.getByRange(startMillis, endMillis)
}

interface StudyReportRepository {
    suspend fun getByDate(date: String): StudyReportEntity?
    fun observeLatest(): Flow<StudyReportEntity?>
    /** 011 T4 授权的契约扩展：报告历史页倒序全量流 */
    fun observeAll(): Flow<List<StudyReportEntity>>
    /** 幂等写入：date 已存在时覆盖旧报告（000 §4.5 幂等规则，需求 #7 双触发正确性保证） */
    suspend fun upsertByDate(report: StudyReportEntity): Long
}

class StudyReportRepositoryImpl(private val dao: StudyReportDao) : StudyReportRepository {

    override suspend fun getByDate(date: String): StudyReportEntity? = dao.getByDate(date)

    override fun observeLatest(): Flow<StudyReportEntity?> = dao.observeLatest()

    override fun observeAll(): Flow<List<StudyReportEntity>> = dao.observeAll()

    override suspend fun upsertByDate(report: StudyReportEntity): Long {
        val existing = dao.getByDate(report.date)
        return if (existing == null) {
            dao.insert(report)
        } else {
            dao.update(report.copy(id = existing.id))
            existing.id
        }
    }
}
