package com.noop.ui

import com.noop.data.DailyMetric
import org.junit.Assert.assertEquals
import org.junit.Test

/** A signal the strap never sends leaves the screens, but only once there were nights enough to know. */
class StrapMetricsTest {
    private fun nights(n: Int, resp: Double? = null, skin: Double? = null) = (1..n).map {
        DailyMetric(deviceId = "my-whoop", day = "2026-12-%02d".format(it), totalSleepMin = 420.0, respRateBpm = resp, skinTempDevC = skin)
    }

    @Test fun waitsForSixNights() = assertEquals(emptySet<String>(), neverMeasured(nights(5)))

    @Test fun hidesWhatNeverCame() {
        assertEquals(setOf("resp", "skin"), neverMeasured(nights(6)))
        assertEquals(setOf("skin"), neverMeasured(nights(6, resp = 14.0)))
    }

    @Test fun oneReadingBringsItBack() {
        val days = nights(6).toMutableList().also { it[5] = it[5].copy(respRateBpm = 14.0, skinTempDevC = 0.1) }
        assertEquals(emptySet<String>(), neverMeasured(days))
    }
}
