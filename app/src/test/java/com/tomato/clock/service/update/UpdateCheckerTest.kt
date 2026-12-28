package com.tomato.clock.service.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.23：更新版本号比较规则。 */
class UpdateCheckerTest {

    @Test fun comparesSemverWithPrefixAndDifferentLengths() {
        assertTrue(UpdateChecker.isNewer("0.4.22", "0.4.23"))
        assertTrue(UpdateChecker.isNewer("v0.4.22", "v0.5.0"))
        assertTrue(UpdateChecker.isNewer("0.4.9", "0.4.10"))
        assertTrue(UpdateChecker.isNewer("0.4.22", "1.0"))
        assertFalse(UpdateChecker.isNewer("0.4.23", "0.4.23"))
        assertFalse(UpdateChecker.isNewer("0.5.0", "0.4.99"))
        assertFalse(UpdateChecker.isNewer("0.4.23", "not-a-version"))
    }

    @Test fun picksHighestSemverTagIgnoringNonVersionTags() {
        assertEquals("0.4.23", UpdateChecker.highestTagVersion(listOf("nightly", "v0.4.22", "v0.4.23", "release-1", "v0.4.9")))
        assertEquals("1.0.0", UpdateChecker.highestTagVersion(listOf("V1.0.0", "v0.9.9")))
        assertTrue(UpdateChecker.highestTagVersion(listOf("nightly", "latest")) == null)
    }

    @Test fun prereleaseTagUsesNumericCore() {
        assertFalse(UpdateChecker.isNewer("0.4.23", "0.4.23-beta"))
        assertTrue(UpdateChecker.isNewer("0.4.22", "0.4.23-beta"))
    }
}
