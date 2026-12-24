package com.noop.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncModeTest {
    @Test fun unsetOrUnknownPreferenceIsAutomatic() {
        assertEquals(SyncMode.AUTO, SyncMode.parse(null))
        assertEquals(SyncMode.AUTO, SyncMode.parse("ALWAYS"))
        SyncMode.entries.forEach { assertEquals(it, SyncMode.parse(it.name)) }
    }

    @Test fun visitsAreCloserWhenTheHistoryHasNoHeartRate() {
        assertTrue(SyncAlarm.periodMs(false) < SyncAlarm.periodMs(true))
    }

    @Test fun drainIsNotOverDuringTheGapBetweenPasses() {
        val settle = DrainSettle(quietSeconds = 3, neverStartedSeconds = 10)
        assertFalse(settle.observe(true))
        assertFalse(settle.observe(false))
        assertFalse(settle.observe(false))
        assertFalse(settle.observe(true))      // the next pass started: the quiet count starts over
        assertFalse(settle.observe(false))
        assertFalse(settle.observe(false))
        assertTrue(settle.observe(false))
    }

    @Test fun aStrapThatNeverStartsIsGivenLongerThanAPause() {
        val settle = DrainSettle(quietSeconds = 3, neverStartedSeconds = 5)
        repeat(4) { assertFalse(settle.observe(false)) }
        assertTrue(settle.observe(false))
    }
}
