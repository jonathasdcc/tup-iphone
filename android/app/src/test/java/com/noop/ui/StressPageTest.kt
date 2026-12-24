package com.noop.ui

import com.noop.analytics.DaytimeStress
import org.junit.Assert.assertEquals
import org.junit.Test

/** The reason under the stress number has to match the hours counted beside it. */
class StressPageTest {
    private fun day(vararg levels: Double?) = DaytimeStress.Result(
        levels.mapIndexed { i, l -> DaytimeStress.HourPoint(8 + i, i * 3_600L, l, null, null) },
        sustainedHigh = false, sustainedRun = 0, dayMean = null, peak = null,
    )

    @Test
    fun `hours split at one and two, and hours without a level are left out`() {
        assertEquals(StressHours(2, 2, 1), StressHours.of(day(0.2, 0.99, 1.0, null, 1.99, 2.0)))
    }

    @Test
    fun `the reason follows the hours`() {
        assertEquals(StressCause.HIGH_HOURS, stressCause(StressHours(5, 2, 1), 2.4))
        assertEquals(StressCause.OFTEN_MEDIUM, stressCause(StressHours(2, 2, 0), 1.8))
        assertEquals(StressCause.MOSTLY_CALM, stressCause(StressHours(4, 1, 0), 1.2))
    }

    @Test
    fun `a peak between two hours is not called a high hour`() {
        assertEquals(StressCause.SHORT_RISE, stressCause(StressHours(4, 1, 0), 2.1))
    }

    @Test
    fun `a reading is called now for two hours from its start`() {
        assertEquals(true, stressIsNow(1_000, 1_000 + 7_200))
        assertEquals(false, stressIsNow(1_000, 1_000 + 7_201))
    }
}
