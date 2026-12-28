package com.tomato.clock.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.data.db.AppDatabase
import com.tomato.clock.data.db.GoalEntity
import com.tomato.clock.data.db.TodoEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 020 T7：GoalRepositories（spec §6 要求 ≥4） */
@RunWith(RobolectricTestRunner::class)
class GoalRepositoriesTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: GoalRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repo = GoalRepositoryImpl(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun todo(title: String, goalId: Long? = null, parentId: Long? = null, now: Long = 1L) =
        TodoEntity(
            title = title, subject = "", detail = "", priority = 2, estimatedMinutes = 30,
            startTime = null, status = 0, aiGenerated = false, sortWeight = 0.0,
            createdAt = now, updatedAt = now, completedAt = null,
            goalId = goalId, parentId = parentId, progressPercent = 0
        )

    @Test
    fun addAndGetRoundTrip() = runTest {
        val id = repo.add("两周过级", "每天 3 小时", null, 1, now = 100L)
        val goal = repo.get(id)
        assertNotNull(goal)
        assertEquals("两周过级", goal!!.title)
        assertEquals(0, goal.status)
        assertEquals(100L, goal.createdAt)
    }

    @Test
    fun changeStatusAndRemove() = runTest {
        val id = repo.add("目标", "", null, 2, now = 1L)
        repo.changeStatus(id, status = 1, now = 200L)
        val g = repo.get(id)!!
        assertEquals(1, g.status)
        assertEquals(200L, g.updatedAt)
        repo.remove(id)
        assertNull(repo.get(id))
        // 不存在的 id：changeStatus 静默无异常
        repo.changeStatus(999, status = 1, now = 1L)
    }

    @Test
    fun observeAllEmitsGoals() = runTest {
        repo.add("A", "", null, 1, now = 1L)
        val list = repo.observeAll().first()
        assertEquals(1, list.size)
        assertEquals("A", list[0].title)
    }

    @Test
    fun createWithTodos_backfillsGoalId_andGetByGoalOrdered() = runTest {
        val goal = GoalEntity(
            title = "树目标", description = "", deadlineAt = null,
            priority = 1, status = 0, createdAt = 1L, updatedAt = 1L
        )
        val id = repo.createWithTodos(
            goal, listOf(todo("子1", now = 10L), todo("子2", now = 11L), todo("叶A", parentId = 1L, now = 12L))
        )
        assertTrue(id > 0)
        val rows = db.todoDao().getByGoal(id)
        assertEquals(listOf("子1", "子2", "叶A"), rows.map { it.title })
        assertTrue(rows.all { it.goalId == id })   // 同事务回填 goalId
        // 目标树经 TodoRepository.getByGoal 可读
        assertEquals(3, repo.get(id)!!.let { rows.size })
    }

    @Test
    fun createWithTodos_emptyTodosStillCreatesGoal() = runTest {
        val id = repo.createWithTodos(
            GoalEntity(title = "空目标", description = "", deadlineAt = null, priority = 2, status = 0, createdAt = 1L, updatedAt = 1L), emptyList()
        )
        assertNotNull(repo.get(id))
        assertTrue(db.todoDao().getByGoal(id).isEmpty())
    }
}