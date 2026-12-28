package com.tomato.clock.di

import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.repository.NotePhotoRepository
import com.tomato.clock.data.repository.NotePhotoRepositoryImpl
import com.tomato.clock.data.repository.ReviewCardRepository
import com.tomato.clock.data.repository.ReviewCardRepositoryImpl
import com.tomato.clock.data.repository.ReviewLogRepository
import com.tomato.clock.data.repository.ReviewLogRepositoryImpl
import com.tomato.clock.data.repository.StudyReportRepository
import com.tomato.clock.data.repository.StudyReportRepositoryImpl
import com.tomato.clock.data.repository.CmdAuditRepository
import com.tomato.clock.data.repository.CmdAuditRepositoryImpl
import com.tomato.clock.data.repository.UserStateRepository
import com.tomato.clock.data.repository.UserStateRepositoryImpl

/** 学习跟踪功能域子容器（000 §3.2） */
class StudyContainer(database: AppDatabase) {

    val notePhotoRepository: NotePhotoRepository by lazy { NotePhotoRepositoryImpl(database.notePhotoDao()) }
    val reviewCardRepository: ReviewCardRepository by lazy { ReviewCardRepositoryImpl(database.reviewCardDao()) }
    val reviewLogRepository: ReviewLogRepository by lazy { ReviewLogRepositoryImpl(database.reviewLogDao()) }
    val studyReportRepository: StudyReportRepository by lazy { StudyReportRepositoryImpl(database.studyReportDao()) }
    /** 022 用户画像（021 上下文只读；规格文件清单未列接线，E-057） */
    val userStateRepository: UserStateRepository by lazy { UserStateRepositoryImpl(database.userStateDao()) }
    /** 024 命令审计 */
    val cmdAuditRepository: CmdAuditRepository by lazy { CmdAuditRepositoryImpl(database.cmdAuditDao()) }
}
