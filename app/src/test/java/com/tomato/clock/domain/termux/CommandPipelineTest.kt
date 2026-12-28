package com.tomato.clock.domain.termux

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tomato.clock.data.db.CmdAuditEntity
import com.tomato.clock.data.repository.CmdAuditRepository
import com.tomato.clock.domain.state.FakeStatePomodoroRepository
import com.tomato.clock.domain.state.FakeUserStateRepository
import com.tomato.clock.domain.state.StateUpdater
import com.tomato.clock.domain.state.UserStateJson
import com.tomato.clock.domain.todo.FakeTodoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 024 T6：命令管线（分级→确认→执行→审计→CommandResult 画像信号） */
@RunWith(RobolectricTestRunner::class)
class CommandPipelineTest {

    private class FakeExecutor(context: Context) : TermuxCommandExecutor(context) {
        val calls = mutableListOf<String>()
        var next: ExecResult = ExecResult("ok", "hello", 42)
        override fun isTermuxInstalled(): Boolean = true
        override suspend fun execute(command: String): ExecResult {
            calls += command
            return next
        }
    }

    private class FakeAudit : CmdAuditRepository {
        data class Row(
            val command: String, val riskLevel: Int, val executed: Boolean,
            val success: Boolean?, val durationMs: Long?, val now: Long
        )
        val rows = mutableListOf<Row>()
        override fun observeRecent(limit: Int): Flow<List<CmdAuditEntity>> = flowOf(emptyList())
        override suspend fun record(
            command: String, riskLevel: Int, executed: Boolean,
            success: Boolean?, durationMs: Long?, now: Long
        ): Long {
            rows += Row(command, riskLevel, executed, success, durationMs, now)
            return rows.size.toLong()
        }
    }

    private val userState = FakeUserStateRepository()
    private val audit = FakeAudit()
    private lateinit var executor: FakeExecutor
    private lateinit var pipeline: CommandPipeline

    @Before fun setUp() {
        executor = FakeExecutor(ApplicationProvider.getApplicationContext())
        val updater = StateUpdater(
            userStateRepository = userState,
            todoRepository = FakeTodoRepository(),
            pomodoroRepository = FakeStatePomodoroRepository(),
            now = { NOW }
        )
        pipeline = CommandPipeline(executor, audit, updater, now = { NOW })
    }

    private fun saved(): UserStateJson = userState.parsed()

    @Test fun decideLowIsAutoRun() {
        assertEquals(CommandPipeline.Decision.AutoRun, pipeline.decide("am start -n com.tencent.mm/.ui.LauncherUI"))
        assertEquals(CommandPipeline.Decision.AutoRun, pipeline.decide("termux-toast 'hi'"))
    }

    @Test fun decideMediumNeedsConfirmWithHazards() {
        val d = pipeline.decide("echo hi > /sdcard/note.txt") as CommandPipeline.Decision.NeedConfirm
        assertEquals(RiskClassifier.MEDIUM, d.risk)
        assertTrue(d.hazards.isNotEmpty())
    }

    @Test fun decideHighNeedsConfirmWithHazards() {
        val d = pipeline.decide("rm -rf /sdcard/old") as CommandPipeline.Decision.NeedConfirm
        assertEquals(RiskClassifier.HIGH, d.risk)
        assertTrue(d.hazards.any { it.contains("删除") })
    }

    @Test fun decideHardBlacklistIsRejected() {
        assertEquals(CommandPipeline.Decision.Rejected, pipeline.decide("rm -rf /"))
        assertEquals(CommandPipeline.Decision.Rejected, pipeline.decide("am start -n a/b; reboot"))
    }

    @Test fun runConfirmedSuccessRecordsAuditAndSignalsState() = runBlocking {
        val r = pipeline.runConfirmed("am start -n com.tencent.mm/.ui.LauncherUI", 0)
        assertEquals("ok", r.status)
        assertEquals(listOf("am start -n com.tencent.mm/.ui.LauncherUI"), executor.calls)
        assertEquals(1, audit.rows.size)
        val row = audit.rows[0]
        assertEquals(0, row.riskLevel)
        assertTrue(row.executed)
        assertEquals(true, row.success)
        assertEquals(42L, row.durationMs)
        assertEquals(NOW, row.now)
        assertTrue(saved().constraints.deviceLimits.isEmpty())
    }

    @Test fun runConfirmedFailureFeedsDeviceLimits() = runBlocking {
        executor.next = ExecResult("failed", "", 88, "退出码 1")
        val r = pipeline.runConfirmed("rm -rf /sdcard/old", 2)
        assertEquals("failed", r.status)
        assertFalse(audit.rows[0].success!!)
        assertEquals(2, audit.rows[0].riskLevel)
        assertEquals(88L, audit.rows[0].durationMs)
        val limits = saved().constraints.deviceLimits
        assertTrue(limits.any { it.contains("命令失败") && it.contains("rm -rf /sdcard/old") })
    }

    @Test fun runConfirmedTermuxMissingIsNotExecutedButSignalsLimit() = runBlocking {
        executor.next = ExecResult("termux_missing", "", 0, "未安装 Termux")
        val r = pipeline.runConfirmed("termux-toast 'hi'", 0)
        assertEquals("termux_missing", r.status)
        val row = audit.rows[0]
        assertFalse(row.executed)
        assertNull(row.success)
        assertNull(row.durationMs)
        assertTrue(saved().constraints.deviceLimits.any { it.contains("termux-toast 'hi'") })
    }

    @Test fun runConfirmedRejectsBlacklistedWithoutCallingExecutor() = runBlocking {
        val r = pipeline.runConfirmed("rm -rf /", 0)
        assertEquals("rejected", r.status)
        assertTrue(executor.calls.isEmpty())
        assertFalse(audit.rows[0].executed)
        assertNull(audit.rows[0].success)
    }

    @Test fun runConfirmedRejectsRiskMismatch() = runBlocking {
        val r = pipeline.runConfirmed("rm -rf /sdcard/old", 0)
        assertEquals("rejected", r.status)
        assertTrue(executor.calls.isEmpty())
        assertTrue(audit.rows.isEmpty())
    }

    @Test fun recordRejectedWritesAuditWithNullResult() = runBlocking {
        pipeline.recordRejected("ls /sdcard/Documents; reboot")
        assertEquals(1, audit.rows.size)
        val row = audit.rows[0]
        assertEquals("ls /sdcard/Documents; reboot", row.command)
        assertEquals(2, row.riskLevel)
        assertFalse(row.executed)
        assertNull(row.success)
        assertNull(row.durationMs)
        assertTrue(executor.calls.isEmpty())
    }

    @Test fun runConfirmedTimeoutIsRecordedAsExecutedFailure() = runBlocking {
        executor.next = ExecResult("timeout", "", 15000, "超时")
        val r = pipeline.runConfirmed("curl https://example.com", 2)
        assertEquals("timeout", r.status)
        val row = audit.rows[0]
        assertTrue(row.executed)
        assertEquals(false, row.success)
        assertEquals(15000L, row.durationMs)
        assertTrue(saved().constraints.deviceLimits.any { it.contains("curl https://example.com") })
    }

    companion object { const val NOW = 1_800_000_000_000L }
}
