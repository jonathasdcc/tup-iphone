package com.noop.widget

import com.noop.analytics.DaytimeStress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which hours of the day the stress curve scores. */
class StressWakingWindowTest {
    @Test
    fun theScoredWindowIsSixAmToMidnight() {
        // The window the timeline actually scores. A blank OUTSIDE it is "nothing until morning"; a
        // blank inside it is "no scorable hour yet", and the widget says which.
        assertEquals(6, DaytimeStress.wakingStartHour)
        assertEquals(24, DaytimeStress.wakingEndHour)
        assertTrue(DaytimeStress.isWakingHourOfDay(6))
        assertTrue(DaytimeStress.isWakingHourOfDay(11))
        assertTrue(DaytimeStress.isWakingHourOfDay(21))
        assertTrue("an evening at 23:00 still shows", DaytimeStress.isWakingHourOfDay(23))
        assertFalse(DaytimeStress.isWakingHourOfDay(5))
    }

    @Test
    fun theHoursBehindTheReportedBlankAreOutsideTheWindow() {
        // The screenshot that prompted this was taken at 01:02, and the log at 11:20 was inside the
        // window. Pinning both keeps the two states distinguishable rather than collapsing into one.
        assertFalse(DaytimeStress.isWakingHourOfDay(1))
        assertFalse(DaytimeStress.isWakingHourOfDay(0))
        assertTrue(DaytimeStress.isWakingHourOfDay(11))
    }

    @Test
    fun theBucketFormAndTheHourFormAgree() {
        // The two must not drift: the widget asks by hour, the scorer asks by bucket, one rule.
        for (h in 0..23) {
            val bucketAtHour = h.toLong() * 3600L
            assertEquals(
                "hour $h",
                DaytimeStress.isWakingHourOfDay(h),
                DaytimeStress.isWakingHour(bucketAtHour),
            )
        }
    }
}
