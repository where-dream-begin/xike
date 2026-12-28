package com.tomato.clock.domain.termux

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 024 T6：未安装 Termux 时 isTermuxInstalled=false 且 execute 返回 termux_missing（不崩溃） */
@RunWith(RobolectricTestRunner::class)
class TermuxCommandExecutorTest {

    @Test fun missingTermuxReportsTermuxMissing() = runBlocking {
        val executor = TermuxCommandExecutor(ApplicationProvider.getApplicationContext())
        assertFalse(executor.isTermuxInstalled())
        val r = executor.execute("am start -n com.tencent.mm/.ui.LauncherUI")
        assertEquals("termux_missing", r.status)
        assertEquals(0L, r.durationMs)
        assertEquals(true, r.error?.contains("Termux"))
    }

    @Test fun blankCommandIsRejectedBeforeInstallCheck() = runBlocking {
        val executor = TermuxCommandExecutor(ApplicationProvider.getApplicationContext())
        val r = executor.execute("   ")
        assertEquals("rejected", r.status)
    }
}
