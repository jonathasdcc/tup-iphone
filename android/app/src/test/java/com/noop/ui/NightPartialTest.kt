package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When today's Sleep and Recovery are still built from part of the night. */
class NightPartialTest {

    private val wake = 1_000_000L
    private fun partial(
        end: Long? = wake, after: Long? = null, pending: Boolean = false, sync: Long? = null, today: Boolean = true,
    ) = nightPartial(today, end, after, pending, sync)

    @Test fun syncedInTheMiddleOfTheNight() = assertTrue(partial(sync = wake + 60))

    @Test fun heartRateWellPastTheEndClosesTheNight() {
        assertFalse(partial(after = wake + 25 * 60, pending = true))
        assertTrue(partial(after = wake + 5 * 60, pending = true, sync = wake + 7_200))
    }

    @Test fun strapTakenOffAtWakingIsClosedByALaterSync() {
        assertFalse(partial(sync = wake + 40 * 60))
        assertTrue(partial(sync = wake + 40 * 60, pending = true))
    }

    @Test fun pastDaysAndMissingNightsSayNothing() {
        assertFalse(partial(today = false))
        assertFalse(partial(end = null))
    }

    @Test fun staleDataIsNamedOnlyWhenOld() {
        assertNull(staleDataSince(wake, wake + 40 * 60, isToday = true))
        assertEquals(wake, staleDataSince(wake, wake + 61 * 60, isToday = true))
        assertNull(staleDataSince(wake, wake + 61 * 60, isToday = false))
        assertNull(staleDataSince(null, wake, isToday = true))
    }
}
