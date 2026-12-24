package com.noop.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePlanTest {

    private val now = 1_800_000_000L

    /** One reading a minute for [minutes], the last [risen] of them at [high]. */
    private fun night(minutes: Int, low: Int = 50, risen: Int = 0, high: Int = 62, endedAgo: Long = 0) =
        (0 until minutes).map { m -> (now - (endedAgo + minutes - 1 - m) * 60) to if (m >= minutes - risen) high else low }

    @Test fun aSettledHeartIsLeftAsleep() = assertFalse(WakePlan.stirring(night(180), now))

    @Test fun aHeartThatHasRisenIsStirring() = assertTrue(WakePlan.stirring(night(180, risen = 5), now))

    @Test fun aSmallRiseIsNotEnough() = assertFalse(WakePlan.stirring(night(180, risen = 5, high = 53), now))

    @Test fun tooFewOrOldReadingsNeverWakeAnyone() {
        assertFalse(WakePlan.stirring(emptyList(), now))
        assertFalse(WakePlan.stirring(night(40, risen = 5), now))
        assertFalse(WakePlan.stirring(night(180, risen = 5, endedAgo = 20), now))
    }

    private val min = 60_000L

    @Test fun visitsComeSoonerOnlyAroundTheAlarm() {
        assertEquals("no alarm", 15 * min, WakePlan.visitDelay(null, 15 * min, 0))
        assertEquals("hours away", 15 * min, WakePlan.visitDelay(300 * min, 15 * min, 0))
        assertEquals("lands on the window", 5 * min, WakePlan.visitDelay(35 * min, 15 * min, 0))
        assertEquals("inside the window", 10 * min, WakePlan.visitDelay(20 * min, 15 * min, 0))
        assertEquals("never at once", min, WakePlan.visitDelay(30 * min + 1_000, 15 * min, 0))
    }
}
