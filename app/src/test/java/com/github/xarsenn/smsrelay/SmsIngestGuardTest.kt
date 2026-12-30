package com.github.xarsenn.smsrelay

import com.github.xarsenn.smsrelay.worker.SmsIngestGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SmsIngestGuardTest {
    @Before
    fun setUp() = SmsIngestGuard.reset()

    @Test
    fun sameMessageIsOnlyIngestedOnce() {
        val now = 1_700_000_000_000L
        val key = SmsIngestGuard.keyOf("95555", "code 123456", now)
        assertTrue(SmsIngestGuard.isNew(key, now))
        assertFalse(SmsIngestGuard.isNew(key, now + 500L))
    }

    @Test
    fun broadcastAndObserverTimestampsWithinSameSecondMatch() {
        val pduTime = 1_700_000_000_123L
        val providerTime = 1_700_000_000_987L
        val first = SmsIngestGuard.keyOf("10010", "hello", pduTime)
        val second = SmsIngestGuard.keyOf("10010", "hello", providerTime)
        assertTrue(first == second)
        assertTrue(SmsIngestGuard.isNew(first, pduTime))
        assertFalse(SmsIngestGuard.isNew(second, providerTime))
    }

    @Test
    fun differentMessagesBothPass() {
        val now = 1_700_000_000_000L
        assertTrue(SmsIngestGuard.isNew(SmsIngestGuard.keyOf("95555", "A", now), now))
        assertTrue(SmsIngestGuard.isNew(SmsIngestGuard.keyOf("95555", "B", now), now))
        assertTrue(SmsIngestGuard.isNew(SmsIngestGuard.keyOf("10010", "A", now), now))
    }

    @Test
    fun entriesExpireAfterWindow() {
        val now = 1_700_000_000_000L
        val key = SmsIngestGuard.keyOf("95555", "A", now)
        assertTrue(SmsIngestGuard.isNew(key, now))
        assertTrue(SmsIngestGuard.isNew(key, now + 61_000L))
    }
}
