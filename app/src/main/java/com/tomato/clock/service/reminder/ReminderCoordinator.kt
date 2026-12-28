package com.tomato.clock.service.reminder

import com.tomato.clock.data.datastore.SettingsRepository
import com.tomato.clock.data.repository.TodoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * 进程内存活期间自动维护 AlarmManager：待办增删改 / reminder_enabled 变化 → 差量排程或取消。
 * 0.4.6：同一条待办可同时拥有「开始学习」与「当天 21:00 截止」两类提醒，分别差量维护。
 * 服务层消费 data.repository（与 domain 同级规则，000 §3.1 规则 2 精神一致）；由 TomatoApplication 启动。
 * 内存 map 仅在单协程内读写；重启后由 BootReceiver 重建（闹钟本身不跨重启存活）。
 */
class ReminderCoordinator(
    private val todoRepository: TodoRepository,
    private val settingsRepository: SettingsRepository,
    private val scheduler: ReminderScheduler,
    private val scope: CoroutineScope
) {
    private val scheduledStart = mutableMapOf<Long, Long>()
    private val scheduledDeadline = mutableMapOf<Long, Long>()

    fun start() {
        scope.launch {
            combine(todoRepository.observeTodos(), settingsRepository.settings) { todos, settings ->
                todos to settings.reminderEnabled
            }.collect { (todos, enabled) ->
                if (!enabled) {
                    scheduledStart.keys.toList().forEach { scheduler.cancelStart(it) }
                    scheduledDeadline.keys.toList().forEach { scheduler.cancelDeadline(it) }
                    scheduledStart.clear()
                    scheduledDeadline.clear()
                    return@collect
                }
                val now = System.currentTimeMillis()
                val plan = ReminderPlanner.plan(todos, now)
                val desiredStart = plan.filter { it.kind == ReminderKind.START }.associate { it.todoId to it.triggerAt }
                val desiredDeadline = plan.filter { it.kind == ReminderKind.DEADLINE }.associate { it.todoId to it.triggerAt }
                val titleById = todos.associate { it.id to it.title }

                scheduledStart.keys.filterNot { desiredStart.containsKey(it) }.toList().forEach {
                    scheduler.cancelStart(it)
                    scheduledStart.remove(it)
                }
                desiredStart.forEach { (id, triggerAt) ->
                    if (scheduledStart[id] != triggerAt) {
                        scheduler.scheduleTodo(id, titleById[id].orEmpty(), triggerAt)
                        scheduledStart[id] = triggerAt
                    }
                }

                scheduledDeadline.keys.filterNot { desiredDeadline.containsKey(it) }.toList().forEach {
                    scheduler.cancelDeadline(it)
                    scheduledDeadline.remove(it)
                }
                desiredDeadline.forEach { (id, triggerAt) ->
                    if (scheduledDeadline[id] != triggerAt) {
                        scheduler.scheduleDeadline(id, titleById[id].orEmpty(), triggerAt)
                        scheduledDeadline[id] = triggerAt
                    }
                }
            }
        }
    }
}
