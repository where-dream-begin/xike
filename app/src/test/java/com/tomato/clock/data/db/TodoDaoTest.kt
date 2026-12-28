package com.tomato.clock.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TodoDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: TodoDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = db.todoDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun todo(
        title: String, priority: Int = 1, startTime: Long? = null,
        status: Int = 0, sortWeight: Double = 0.0, estimatedMinutes: Int = 25, now: Long = 0L
    ) = TodoEntity(
        title = title, subject = "", detail = "", priority = priority,
        estimatedMinutes = estimatedMinutes, startTime = startTime, status = status,
        aiGenerated = false, sortWeight = sortWeight,
        createdAt = now, updatedAt = now, completedAt = null
    )

    @Test
    fun insertThenGetById() = runTest {
        val id = dao.insert(todo(title = "背单词", priority = 2))
        val loaded = dao.getById(id)
        assertNotNull(loaded)
        assertEquals("背单词", loaded!!.title)
        assertEquals(2, loaded.priority)
        assertEquals(0, loaded.status)
    }

    @Test
    fun markExpiredOnlyAffectsOverdueOpenRows() = runTest {
        val now = 120_000L
        // 超期未完成：startTime=0 + 1min <= now → 应过期
        val overdue = dao.insert(todo(title = "overdue", startTime = 0, estimatedMinutes = 1))
        // 未超期：截止点在 now 之后 → 不动
        val notDue = dao.insert(todo(title = "notDue", startTime = 119_000, estimatedMinutes = 1))
        // 已完成的超期行：status=2 → 不动
        val done = dao.insert(todo(title = "done", startTime = 0, estimatedMinutes = 1, status = 2))
        // 未排时间轴：startTime=null → 不动
        val unscheduled = dao.insert(todo(title = "unscheduled", startTime = null))

        val affected = dao.markExpired(now)

        assertEquals(1, affected)
        assertEquals(4, dao.getById(overdue)!!.status)
        assertEquals(0, dao.getById(notDue)!!.status)
        assertEquals(2, dao.getById(done)!!.status)
        assertEquals(0, dao.getById(unscheduled)!!.status)
    }

    @Test
    fun changeStatusCompletedSetsCompletedAt() = runTest {
        val id = dao.insert(todo(title = "完成项"))
        dao.updateStatus(id, status = 2, completedAt = 999L, updatedAt = 999L)
        val loaded = dao.getById(id)!!
        assertEquals(2, loaded.status)
        assertEquals(999L, loaded.completedAt)

        // 非完成态不写 completedAt
        dao.updateStatus(id, status = 3, completedAt = null, updatedAt = 1000L)
        assertNull(dao.getById(id)!!.completedAt)
    }

    @Test
    fun observeAllOrderingMatchesContract() = runTest {
        // 权重最高者最先
        dao.insert(todo(title = "B", priority = 3, startTime = 1000, sortWeight = 10.0))
        // 同权重 0：优先级升序，A(p1) 先于 C/D(p2)
        dao.insert(todo(title = "A", priority = 1, startTime = null))
        // 同权重同优先级：有时间的排前 → C(有时间) 先于 D(null)
        dao.insert(todo(title = "C", priority = 2, startTime = 2000))
        dao.insert(todo(title = "D", priority = 2, startTime = null))

        val order = dao.observeAll().first().map { it.title }
        assertEquals(listOf("B", "A", "C", "D"), order)
    }
}
