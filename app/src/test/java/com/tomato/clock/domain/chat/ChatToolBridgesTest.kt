package com.tomato.clock.domain.chat

import com.tomato.clock.data.db.AiMemoryEntity
import com.tomato.clock.data.db.PomodoroSessionEntity
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.AiMemoryRepository
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.repository.PomodoroRepository
import com.tomato.clock.domain.chat.tools.AlarmGateway
import com.tomato.clock.domain.chat.tools.CalendarCreateResult
import com.tomato.clock.domain.chat.tools.CalendarEvent
import com.tomato.clock.domain.chat.tools.CalendarGateway
import com.tomato.clock.domain.chat.tools.DeviceStatus
import com.tomato.clock.domain.chat.tools.DeviceStatusProvider
import com.tomato.clock.domain.chat.tools.FocusStarter
import com.tomato.clock.domain.chat.tools.HealthFacts
import com.tomato.clock.domain.chat.tools.HealthFactsProvider
import com.tomato.clock.domain.chat.tools.NoteStore
import com.tomato.clock.domain.chat.tools.WidgetRefresher
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.2.11 感知/执行/记忆工具执行器 + 0.2.12 动态路由目录（全部手写 fake，无 mockito） */
class ChatToolBridgesTest {

    private val now = 1_800_000_000_000L

    private fun call(name: String, args: String = "{}") =
        ChatTools.parse("[TOOL]{\"name\":\"$name\",\"args\":$args}").second[0]

    private class FakeMemory : AiMemoryRepository {
        val items = mutableListOf<AiMemoryEntity>()
        private var next = 1L
        override suspend fun save(scopeType: Int, scopeId: Long, key: String, content: String, now: Long): Boolean {
            val i = items.indexOfFirst { it.scopeType == scopeType && it.scopeId == scopeId && it.key == key }
            if (i >= 0) { items[i] = items[i].copy(content = content, updatedAt = now); return true }
            items += AiMemoryEntity(next++, scopeType, scopeId, key, content, now, now); return false
        }
        override suspend fun search(scopeType: Int, scopeId: Long, query: String, limit: Int): List<AiMemoryEntity> =
            items.filter { it.scopeType == scopeType && it.scopeId == scopeId && (query.isBlank() || it.key.contains(query) || it.content.contains(query)) }
                .sortedByDescending { it.updatedAt }.take(limit)
        override suspend fun recent(scopeType: Int, scopeId: Long, limit: Int) = search(scopeType, scopeId, "", limit)
        override suspend fun clear() { items.clear() }
    }

    private class FakePomodoro(private val sessions: List<PomodoroSessionEntity>) : PomodoroRepository {
        override fun observeSessions(): Flow<List<PomodoroSessionEntity>> = flowOf(sessions)
        override fun observeSessionsInRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>> = flowOf(sessions)
        override suspend fun get(id: Long): PomodoroSessionEntity? = sessions.firstOrNull { it.id == id }
        override suspend fun getOngoing(): PomodoroSessionEntity? = null
        override suspend fun start(todoId: Long?, plannedMinutes: Int, startedAt: Long): Long = 0
        override suspend fun finish(id: Long, endedAt: Long, completed: Boolean) = Unit
        override suspend fun closeStaleSessions() = Unit
    }

    private fun todo(id: Long, title: String, minutes: Int) = TodoEntity(
        id = id, title = title, subject = "", detail = "", priority = 2, estimatedMinutes = minutes,
        startTime = null, status = 2, aiGenerated = false, sortWeight = 0.0,
        createdAt = 1, updatedAt = 1, completedAt = null
    )

    @Test
    fun perception_deviceAndHealthAndTime() = runBlocking {
        val memories = FakeMemory()
        val exec = ChatToolExecutor(
            todoRepository = FakeTodoRepository(),
            deviceStatusProvider = object : DeviceStatusProvider {
                override fun read() = DeviceStatus(18, false, "Wi-Fi")
            },
            healthFactsProvider = object : HealthFactsProvider {
                override suspend fun read() = HealthFacts(steps = 4321, sleepMinutes = 450, heartRateAverage = 68, heartRateLatest = 70, heartRateMax = 112)
            },
            memoryRepository = memories,
            now = { now }
        )
        val t = exec.execute(call("get_time"), ChatScope.USER, 0L)
        assertTrue(t.ok && t.message.startsWith("现在："))
        val d = exec.execute(call("get_device_status"), ChatScope.USER, 0L)
        assertTrue(d.ok)
        assertTrue(d.message.contains("电量 18%") && d.message.contains("未充电") && d.message.contains("Wi-Fi"))
        val h = exec.execute(call("get_health_data"), ChatScope.USER, 0L)
        assertTrue(h.ok && h.message.contains("今日步数 4321") && h.message.contains("心率"))
    }

    @Test
    fun execution_calendarAlarmTimerNotesWidget() = runBlocking {
        var created: Triple<Long, Long, String>? = null
        var alarmAt = 0L
        var started = ""
        val notes = mutableMapOf<String, String>()
        val exec = ChatToolExecutor(
            todoRepository = FakeTodoRepository(),
            calendarGateway = object : CalendarGateway {
                override fun canRead() = true
                override suspend fun query(startAt: Long, endAt: Long, limit: Int) =
                    listOf(CalendarEvent("英语听力", startAt + 3_600_000L, startAt + 5_400_000L))
                override suspend fun create(title: String, startAt: Long, endAt: Long, detail: String): CalendarCreateResult {
                    created = Triple(startAt, endAt, title); return CalendarCreateResult.Created("已在系统日历创建「$title」")
                }
            },
            alarmGateway = object : AlarmGateway {
                override fun setAlarm(at: Long, label: String): String { alarmAt = at; return "已设置闹钟：$label" }
            },
            focusStarter = object : FocusStarter {
                override suspend fun start(minutes: Int, title: String): String { started = "$minutes/$title"; return "已启动 $minutes 分钟番茄钟" }
            },
            noteStore = object : NoteStore {
                override fun write(name: String, content: String): String { notes[name] = content; return "/notes/$name" }
                override fun read(name: String): String? = notes[name]
                override fun list() = notes.keys.toList()
            },
            widgetRefresher = object : WidgetRefresher {
                override suspend fun refresh() = "已刷新桌面小组件"
            },
            now = { now }
        )
        val q = exec.execute(call("query_events", "{\"days\":3,\"limit\":5}"), ChatScope.USER, 0L)
        assertTrue(q.ok && q.message.contains("英语听力"))
        val c = exec.execute(call("create_event", "{\"title\":\"复习\",\"date\":\"2027-01-20\",\"time\":\"20:30\",\"minutes\":45}"), ChatScope.USER, 0L)
        assertTrue(c.ok); assertTrue(created!!.third == "复习"); assertEquals(45 * 60_000L, created!!.second - created!!.first)
        val a = exec.execute(call("set_alarm", "{\"time\":\"07:30\",\"date\":\"2027-01-20\",\"label\":\"晨读\"}"), ChatScope.USER, 0L)
        assertTrue(a.ok && alarmAt > now)
        val s = exec.execute(call("start_timer", "{\"minutes\":25,\"title\":\"背单词\"}"), ChatScope.USER, 0L)
        assertTrue(s.ok && started == "25/背单词")
        val w = exec.execute(call("write_note", "{\"name\":\"本周复盘\",\"content\":\"# 复盘\\n今天完成 2 件事\"}"), ChatScope.USER, 0L)
        assertTrue(w.ok); assertTrue(notes.containsKey("本周复盘"))
        val r = exec.execute(call("read_note", "{\"name\":\"本周复盘\"}"), ChatScope.USER, 0L)
        assertTrue(r.ok && r.message.contains("今天完成 2 件事"))
        val u = exec.execute(call("update_widget"), ChatScope.USER, 0L)
        assertTrue(u.ok && u.message.contains("已刷新桌面小组件"))
    }

    @Test
    fun memory_saveSearchGlobalAndReflect() = runBlocking {
        val memories = FakeMemory()
        val todos = FakeTodoRepository().apply { seed(listOf(todo(1, "高数练习", 50))) }
        val sessions = listOf(
            PomodoroSessionEntity(id = 1, todoId = 1, startedAt = 1000, endedAt = 1000 + 30 * 60_000L, plannedMinutes = 25, completed = true),
            PomodoroSessionEntity(id = 2, todoId = 1, startedAt = 2000, endedAt = 2000 + 10 * 60_000L, plannedMinutes = 25, completed = false)
        )
        val exec = ChatToolExecutor(todos, memoryRepository = memories, pomodoroRepository = FakePomodoro(sessions), now = { now })
        val saved = exec.execute(call("save_memory", "{\"key\":\"夜间偏好\",\"content\":\"晚上 10 点后不喜欢被打扰\"}"), ChatScope.USER, 0L)
        assertTrue(saved.ok); assertTrue(memories.items.any { it.key == "夜间偏好" })
        // 待办 scope 也能检索到智能管家级长期偏好
        val found = exec.execute(call("search_memory", "{\"query\":\"10 点\"}"), ChatScope.TODO, 1L)
        assertTrue(found.ok && found.message.contains("晚上 10 点"))
        val reflect = exec.execute(call("reflect_on_task", "{\"title\":\"高数\"}"), ChatScope.USER, 0L)
        assertTrue(reflect.ok)
        assertTrue(reflect.message.contains("计划 50 分钟") && reflect.message.contains("实际专注 30 分钟"))
        assertTrue(memories.items.any { it.key.startsWith("复盘#1") })
    }

    @Test
    fun dynamicRouting_corePromptHasNoLongTailDefinitions() {
        assertTrue(ChatTools.isCoreTool(ChatTools.WEB_SEARCH))
        assertTrue(ChatTools.isCoreTool(ChatTools.ASK_USER))
        assertTrue(ChatTools.isCoreTool(ChatTools.SEARCH_TOOLS))
        assertTrue(ChatTools.isLongTailTool(ChatTools.GET_HEALTH_DATA))
        assertFalse(ChatTools.PROMPT.contains("get_health_data {"))
        assertTrue(ChatTools.PROMPT.contains("search_tools"))
        assertTrue(ChatTools.searchToolDefinitions("日历").any { it.first == ChatTools.CREATE_EVENT })
        assertTrue(ChatTools.searchToolDefinitions("健康").any { it.first == ChatTools.GET_HEALTH_DATA })
        assertTrue(ChatTools.searchToolDefinitions("all").size >= 10)
    }
}
