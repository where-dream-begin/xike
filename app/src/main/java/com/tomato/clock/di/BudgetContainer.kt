package com.tomato.clock.di

import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.repository.BudgetRepository
import com.tomato.clock.data.repository.BudgetRepositoryImpl
import com.tomato.clock.data.repository.WhitelistRepository
import com.tomato.clock.data.repository.WhitelistRepositoryImpl

/** 预算与白名单功能域子容器（000 §3.2） */
class BudgetContainer(database: AppDatabase) {

    val budgetRepository: BudgetRepository by lazy { BudgetRepositoryImpl(database.budgetDao()) }
    val whitelistRepository: WhitelistRepository by lazy { WhitelistRepositoryImpl(database.whitelistDao()) }
}
