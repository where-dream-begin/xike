package com.tomato.clock.di

import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.repository.ChatRepository
import com.tomato.clock.data.repository.ChatRepositoryImpl
import com.tomato.clock.data.repository.GoalPlanRepository
import com.tomato.clock.data.repository.GoalPlanRepositoryImpl
import com.tomato.clock.data.repository.GoalRepository
import com.tomato.clock.data.repository.GoalRepositoryImpl
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.data.repository.PomodoroRepositoryImpl
import com.tomato.clock.data.repository.SleepRepository
import com.tomato.clock.data.repository.SleepRepositoryImpl
import com.tomato.clock.data.repository.TodoRepository
import com.tomato.clock.data.repository.TodoRepositoryImpl

/** 番茄钟功能域子容器（000 §3.2：域内代码只从子容器取依赖） */
class PomodoroContainer(database: AppDatabase) {

    val todoRepository: TodoRepository by lazy { TodoRepositoryImpl(database.todoDao(), database) }
    val pomodoroRepository: PomodoroRepository by lazy { PomodoroRepositoryImpl(database.pomodoroDao()) }
    val sleepRepository: SleepRepository by lazy { SleepRepositoryImpl(database.sleepDao()) }
    /** 020 目标集（规格文件清单未列接线，E-055） */
    val goalRepository: GoalRepository by lazy { GoalRepositoryImpl(database) }
    /** 2026-12-27：目标能力评估与每日计划 */
    val goalPlanRepository: GoalPlanRepository by lazy { GoalPlanRepositoryImpl(database.goalPlanDao()) }
    /** 2026-12-27 v7：知识点独立实体与待办关联 */
    val knowledgeRepository: com.tomato.clock.data.repository.KnowledgeRepository by lazy {
        com.tomato.clock.data.repository.KnowledgeRepositoryImpl(database)
    }
    /** 2026-12-27 v7：重排日志 */
    val replanLogRepository: com.tomato.clock.data.repository.ReplanLogRepository by lazy {
        com.tomato.clock.data.repository.ReplanLogRepositoryImpl(database)
    }
    /** 021 三层记忆对话（规格文件清单未列接线，E-057） */
    val chatRepository: ChatRepository by lazy { ChatRepositoryImpl(database.chatDao(), database.chatSummaryDao()) }
}
