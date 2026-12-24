package com.noop.analytics

import com.noop.data.DailyMetric
import com.noop.data.SleepSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The personal need and the regularity a night's Rest is scored with. */
class SleepContextTest {

    private val first = LocalDate.parse("2026-10-01")
    private fun day(i: Int) = first.plusDays(i.toLong()).toString()
    private fun night(i: Int, hours: Double = 7.5, midMin: Int = 3 * 60) = SleepContext.Night(day(i), midMin * 60L, hours)

    @Test
    fun steadyNightsAreFullyRegular() {
        assertEquals(1.0, SleepContext.regularity(List(10) { night(it) })!!, 1e-9)
    }

    @Test
    fun sameHoursAtScatteredTimesAreLessRegular() {
        val scattered = List(10) { night(it, midMin = if (it % 2 == 0) 2 * 60 else 5 * 60) }
        // Equal durations keep their half; a 90-minute timing spread keeps a quarter of the other half.
        assertEquals(0.5 + 0.5 * 0.25, SleepContext.regularity(scattered)!!, 1e-9)
    }

    @Test
    fun midnightIsNotAJump() {
        val around = List(10) { night(it, midMin = if (it % 2 == 0) 23 * 60 + 50 else 10) }
        assertTrue(SleepContext.regularity(around)!! > 0.9)
    }

    @Test
    fun tooFewNightsSayNothing() {
        assertNull(SleepContext.regularity(List(4) { night(it) }))
    }

    @Test
    fun aDayReadsOnlyTheNightsBeforeIt() {
        val base = List(20) { night(it) }
        val later = base + List(10) { night(20 + it, hours = 9.4, midMin = 9 * 60) }
        assertEquals(SleepContext.forDay(day(20), base, 30), SleepContext.forDay(day(20), later, 30))
        assertEquals(8.0, SleepContext.forDay(day(20), later, 30).needHours, 1e-9)
        assertTrue(SleepContext.forDay(day(30), later, 30).needHours > 8.5)
    }

    @Test
    fun longestBlockEndingOnTheDayIsTheNight() {
        val start = first.plusDays(1).atStartOfDay().toEpochSecond(java.time.ZoneOffset.UTC)
        val main = SleepSession("a", start - 3_600, start + 7 * 3_600, efficiency = 0.9)
        val nap = SleepSession("a", start + 14 * 3_600, start + 15 * 3_600, efficiency = 1.0)
        val n = SleepContext.nights(listOf(nap, main), 0L).single()
        assertEquals(day(1), n.day)
        assertEquals(3 * 3_600L, n.midSec)
        assertEquals(7.2, n.hours, 1e-9)
    }

    @Test
    fun restReadsTheContextStoredOnTheRow() {
        val row = DailyMetric(
            deviceId = "x", day = day(0), totalSleepMin = 480.0, efficiency = 1.0,
            deepMin = 96.0, remMin = 144.0, lightMin = 240.0,
        )
        assertEquals(95.0, RestScorer.restFromDaily(row)!!, 1e-9)
        assertEquals(100.0, RestScorer.restFromDaily(row.copy(sleepRegularity = 1.0))!!, 1e-9)
        assertTrue(RestScorer.restFromDaily(row.copy(sleepNeedMin = 540.0))!! < 90.0)
    }
}
