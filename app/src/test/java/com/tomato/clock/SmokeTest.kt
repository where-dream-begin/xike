package com.tomato.clock

import org.junit.Assert.assertEquals
import org.junit.Test

class SmokeTest {

    @Test
    fun appNameConstantIsChinese() {
        assertEquals("习刻", TomatoApplication.APP_NAME)
    }
}
