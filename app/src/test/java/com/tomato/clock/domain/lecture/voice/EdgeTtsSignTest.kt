package com.tomato.clock.domain.lecture.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class EdgeTtsSignTest {

    /**
     * 期望值由本机 edge-tts 7.3.1 显式传入时间戳算出：
     * python -c "from edge_tts.drm import generate_sec_ms_gec_v2;print(generate_sec_ms_gec_v2(unix_timestamp=1700000000.0))"
     */
    @Test
    fun gec_matchesReferenceToken1700000000() {
        assertEquals(
            "2CD23A2CA0B2595A-F3C846C370E05F9CC83ACC5F995C5F5D87A4D0F14CE8936A0F902E64099E38A2",
            EdgeTtsSign.gec(1_700_000_000.0)
        )
    }

    @Test
    fun gec_matchesReferenceToken1735000000() {
        assertEquals(
            "46152476BD213B47-9A967AD791129E2C37A8F817677A037F22227B3C795FEDBDAF5B9398EBAD4FE8",
            EdgeTtsSign.gec(1_735_000_000.0)
        )
    }

    @Test
    fun gec_matchesReferenceToken1800000000() {
        assertEquals(
            "99E54519B490BE5C-E162DB0977FBDCB9B86DD8148BF1BCDC3C0303176CE39852A42B415935C20654",
            EdgeTtsSign.gec(1_800_000_000.0)
        )
    }

    /** 远期时间戳：seed 里 ticks 变 19 位，覆盖补零/位长编码分支 */
    @Test
    fun gec_matchesReferenceTokenFarFuture() {
        assertEquals(
            "7142D8D704307F59-FCD5D53E422DB1059C055EBF46CE7CD9FDC9088FF2FE5DCA58F0B19C0C861636",
            EdgeTtsSign.gec(100_000_000_000.0)
        )
    }

    @Test
    fun gec_isStableInsideFiveMinuteWindow() {
        val a = EdgeTtsSign.gec(1_700_000_000.0)
        val b = EdgeTtsSign.gec(1_700_000_060.0)
        assertEquals(a, b)

        val c = EdgeTtsSign.gec(1_700_000_400.0)
        assertEquals(81, c.length)
        assertEquals(16, c.substringBefore('-').length)
        assertEquals(64, c.substringAfter('-').length)
        assertNotEquals(a, c)
    }
}
