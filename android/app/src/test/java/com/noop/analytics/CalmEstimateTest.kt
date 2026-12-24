package com.noop.analytics

import com.noop.data.HrSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a day counts as effort: not a passing peak, and not one stretched over a silence. */
class CalmEstimateTest {

    private fun run(from: Long, seconds: Int, bpm: Int) = (0 until seconds).map { HrSample("s", from + it, bpm) }
    private fun effort(hr: List<HrSample>, bridge: Boolean = true) =
        StrainScorer.strain(hr, maxHR = 187.0, restingHR = 60.0, method = StrainScorer.Method.BANISTER, bridgeGaps = bridge)!! * 21 / 100

    /** Asleep with short readings, up at seven, a peak of 145 just before twelve minutes without readings. */
    private fun morning(): List<HrSample> =
        (0 until 28).flatMap { run(it * 900L, 40, 58) } + run(25_200, 300, 78) + run(25_500, 60, 145) + run(26_280, 1_200, 80)

    @Test fun aPeakBeforeASilenceIsNotStretchedOverIt() {
        val hr = morning()
        println("PROBE ${effort(hr)}")
        assertEquals(effort(run(0, 1_500, 80)), effort(hr), 0.1)
    }

    @Test fun aSilenceInsideHardWorkStillCounts() {
        val hr = run(0, 900, 140) + run(1_500, 900, 150)
        assertTrue(effort(hr) > effort(hr, false) + 0.3)
    }

    /** One reading of 145 is one second of it, not the minute up to the first estimated point. */
    @Test fun theLastReadingBeforeASilenceIsNotHeld() {
        val hr = run(0, 1_200, 70) + run(1_200, 1, 145) + run(1_800, 600, 70)
        assertTrue("${effort(hr)}", effort(hr) < 0.3)
    }

    /** Two hard moments two hours apart say nothing about the two hours. */
    @Test fun aLongSilenceIsCountedAtTheUsualLevelOfTheDay() {
        val hr = run(0, 3_600, 70) + run(3_600, 120, 140) + run(10_800, 120, 140) + run(10_920, 3_600, 70)
        assertEquals(effort(run(0, 3_600, 70) + run(3_600, 240, 140)), effort(hr), 0.4)
    }

    /** The alarm: a heart at 58 jumps to 145, stays there two minutes and comes down over the next two. */
    @Test fun anAlarmIsNotEffort() {
        val up = run(0, 7_200, 58) + run(7_200, 120, 145) + run(7_320, 60, 125) + run(7_380, 60, 100)
        assertTrue("${effort(up)}", effort(up) < 0.3)
        assertTrue("${effort(up + run(7_440, 1_800, 78))}", effort(up + run(7_440, 1_800, 78)) < 0.3)
    }

    @Test fun exerciseCountsFromItsFirstMinute() {
        val run = run(0, 3_600, 65) + run(3_600, 1_800, 150) + run(5_400, 3_600, 70)
        assertEquals(effort(run(0, 1_800, 150)), effort(run), 0.15)
    }

    @Test fun intervalsKeepTheirPeaks() {
        val hr = run(0, 1_800, 70) + (0 until 10).flatMap { run(1_800L + it * 120, 60, 165) + run(1_860L + it * 120, 60, 120) } + run(3_000, 1_800, 70)
        val asWorkout = StrainScorer.strain(hr, 187.0, 60.0, StrainScorer.Method.BANISTER)!! * 21 / 100
        assertEquals(asWorkout, effort(hr), 0.15)
    }

    /** A walk stays: it lasts, even if it is light. */
    @Test fun aLightWalkStillCounts() {
        val hr = run(0, 3_600, 65) + run(3_600, 1_200, 105) + run(4_800, 3_600, 65)
        assertEquals(StrainScorer.strain(hr, 187.0, 60.0, StrainScorer.Method.BANISTER)!! * 21 / 100, effort(hr), 0.05)
    }

    /** When the strap hands over what it had kept, the real readings take the place of the estimate. */
    @Test fun readingsThatArriveLaterReplaceTheEstimate() {
        val before = run(0, 3_600, 65) + run(5_400, 3_600, 70)
        val late = (before + run(3_600, 1_800, 140)).sortedBy { it.ts }
        assertTrue(effort(before) < 0.3)
        assertTrue("${effort(late)}", effort(late) > 6)
    }
}
