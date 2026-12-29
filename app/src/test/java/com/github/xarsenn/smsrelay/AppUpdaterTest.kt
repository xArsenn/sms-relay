package com.github.xarsenn.smsrelay

import com.github.xarsenn.smsrelay.data.AppUpdater
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test
    fun detectsNewerVersions() {
        assertTrue(AppUpdater.isNewer("2.1.1", "2.1.0"))
        assertTrue(AppUpdater.isNewer("2.10.0", "2.9.9"))
        assertTrue(AppUpdater.isNewer("3.0", "2.9.9"))
        assertTrue(AppUpdater.isNewer("2.1.0.1", "2.1.0"))
    }

    @Test
    fun sameOrOlderIsNotNewer() {
        assertFalse(AppUpdater.isNewer("2.1.0", "2.1.0"))
        assertFalse(AppUpdater.isNewer("2.0.9", "2.1.0"))
        assertFalse(AppUpdater.isNewer("1.9.9", "2.1.0"))
        assertFalse(AppUpdater.isNewer("", "2.1.0"))
    }
}
