package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NotePhotoDao {
    @Insert
    suspend fun insert(photo: NotePhotoEntity): Long

    @Query("SELECT * FROM note_photos WHERE id = :id")
    suspend fun getById(id: Long): NotePhotoEntity?

    @Query("SELECT * FROM note_photos ORDER BY takenAt DESC")
    fun observeAll(): Flow<List<NotePhotoEntity>>

    @Query("SELECT * FROM note_photos WHERE takenAt >= :dayStart AND takenAt < :dayEnd")
    suspend fun getByRange(dayStart: Long, dayEnd: Long): List<NotePhotoEntity>

    @Query("UPDATE note_photos SET aiAnalysis = :aiAnalysis WHERE id = :id")
    suspend fun updateAiAnalysis(id: Long, aiAnalysis: String?)

    @Query("UPDATE note_photos SET photoPath = :photoPath WHERE id = :id")
    suspend fun updatePhotoPath(id: Long, photoPath: String)

    @Query("DELETE FROM note_photos WHERE id = :id")
    suspend fun deleteById(id: Long)

    // 018 T2 契约扩展：备份导出/恢复
    @Query("SELECT * FROM note_photos")
    suspend fun getAll(): List<NotePhotoEntity>

    @Query("DELETE FROM note_photos")
    suspend fun clearAll()
}

@Dao
interface ReviewCardDao {
    @Insert
    suspend fun insert(card: ReviewCardEntity): Long

    @Update
    suspend fun update(card: ReviewCardEntity)

    @Query("SELECT * FROM review_cards WHERE id = :id")
    suspend fun getById(id: Long): ReviewCardEntity?

    @Query("SELECT * FROM review_cards ORDER BY dueAt ASC")
    fun observeAll(): Flow<List<ReviewCardEntity>>

    @Query("SELECT * FROM review_cards ORDER BY dueAt ASC")
    suspend fun getAll(): List<ReviewCardEntity>

    @Query("SELECT * FROM review_cards WHERE dueAt <= :now ORDER BY dueAt ASC LIMIT :limit")
    suspend fun getDue(now: Long, limit: Int): List<ReviewCardEntity>

    @Query("SELECT COUNT(*) FROM review_cards WHERE dueAt <= :now")
    suspend fun countDue(now: Long): Int

    // 018 T2 契约扩展：恢复前清空
    @Query("DELETE FROM review_cards")
    suspend fun clearAll()
}

@Dao
interface ReviewLogDao {
    @Insert
    suspend fun insert(log: ReviewLogEntity): Long

    @Query("SELECT * FROM review_logs WHERE cardId = :cardId ORDER BY reviewedAt ASC")
    fun observeByCard(cardId: Long): Flow<List<ReviewLogEntity>>

    @Query("SELECT * FROM review_logs WHERE cardId = :cardId ORDER BY reviewedAt ASC")
    suspend fun getByCard(cardId: Long): List<ReviewLogEntity>

    // 014 T2 契约扩展：每日总结按当日复习日志统计 cardsReviewed
    @Query("SELECT * FROM review_logs WHERE reviewedAt >= :startMillis AND reviewedAt < :endMillis")
    suspend fun getByRange(startMillis: Long, endMillis: Long): List<ReviewLogEntity>

    // 018 T2 契约扩展：恢复前清空
    @Query("DELETE FROM review_logs")
    suspend fun clearAll()
}
