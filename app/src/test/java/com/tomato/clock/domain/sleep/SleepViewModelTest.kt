package com.tomato.clock.domain.sleep

import com.tomato.clock.data.db.SleepLogEntity
import com.tomato.clock.data.repository.SleepRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 010 T4：SleepViewModel 单测（spec §6 用例要求 ≥5） */
@OptIn(ExperimentalCoroutinesApi::class)
class SleepViewModelTest {

    private lateinit var repo: FakeSleepRepository
    private lateinit var vm: SleepViewModel
    private val fixedNow = 1_700_000_000_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createVm(openLog: SleepLogEntity? = null) {
        repo = FakeSleepRepository(openLog)
        vm = SleepViewModel(sleepRepository = repo, now = { fixedNow })
    }

    @Test
    fun initRestoresSleepingState() = runTest {
        createVm(openLog = SleepLogEntity(
            id = 9, sleepAt = fixedNow - 3_600_000, wakeAt = null, quality = 3
        ))
        assertTrue(vm.isSleeping.value)
    }

    @Test
    fun punchSleepCreatesOpenLog() = runTest {
        createVm()
        vm.punchSleep()
        assertEquals(listOf(fixedNow), repo.sleepCalls)
        assertTrue(vm.isSleeping.value)
        // 重复 punchSleep 无第二次调用
        vm.punchSleep()
        assertEquals(1, repo.sleepCalls.size)
    }

    @Test
    fun punchWakeClosesLog() = runTest {
        createVm(openLog = SleepLogEntity(
            id = 1, sleepAt = fixedNow - 3_600_000, wakeAt = null, quality = 3
        ))
        vm.punchWake(4)
        assertEquals(listOf(fixedNow to 4), repo.wakeCalls)
        assertFalse(vm.isSleeping.value)
    }

    @Test
    fun punchWakeWithoutOpenLogNoop() = runTest {
        createVm()
        vm.punchWake(4)
        assertTrue(repo.wakeCalls.isEmpty())
        assertFalse(vm.isSleeping.value)
    }

    @Test
    fun qualityClamped() = runTest {
        createVm(openLog = SleepLogEntity(
            id = 1, sleepAt = fixedNow - 3_600_000, wakeAt = null, quality = 3
        ))
        vm.punchWake(9)
        assertEquals(listOf(fixedNow to 5), repo.wakeCalls)
    }
}

/** 手写 fake（000 §6.5：禁 mockk/mockito） */
private class FakeSleepRepository(
    var openLog: SleepLogEntity?
) : SleepRepository {

    val sleepCalls = mutableListOf<Long>()
    val wakeCalls = mutableListOf<Pair<Long, Int>>()

    override suspend fun punchSleep(sleepAt: Long): Long {
        sleepCalls += sleepAt
        openLog = SleepLogEntity(id = 1, sleepAt = sleepAt, wakeAt = null, quality = 3)
        return 1
    }

    override suspend fun punchWake(wakeAt: Long, quality: Int): Boolean {
        val log = openLog ?: return false
        wakeCalls += wakeAt to quality
        openLog = log.copy(wakeAt = wakeAt, quality = quality)
        return true
    }

    override suspend fun getOpenLog(): SleepLogEntity? = openLog

    override fun observeRecent(limit: Int): Flow<List<SleepLogEntity>> =
        flowOf(listOfNotNull(openLog).take(limit))

    override suspend fun upsertExternal(sleepAt: Long, wakeAt: Long, quality: Int): Boolean = true
}
