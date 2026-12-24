package com.noop.analytics

import com.noop.data.HrSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Effort counts the silences between readings, and an ordinary active day is not zero. */
class BridgedEffortTest {

    private fun run(from: Long, seconds: Int, bpm: Int, step: Int = 1) =
        (0 until seconds step step).map { HrSample("s", from + it, bpm) }

    private fun day(hr: List<HrSample>, bridge: Boolean = true, method: StrainScorer.Method = StrainScorer.Method.BANISTER) =
        StrainScorer.strain(hr, maxHR = 187.0, restingHR = 60.0, method = method, bridgeGaps = bridge)

    private fun on21(effort: Double?) = effort!! * 21 / 100

    @Test fun fillsASilenceAtItsCalmerEnd() {
        val hr = run(0, 60, 80) + run(3_600, 60, 120)
        val out = StrainScorer.bridged(hr)
        assertTrue(out.zipWithNext().all { (a, b) -> b.ts > a.ts && b.ts - a.ts <= 60 })
        val middle = out.minByOrNull { kotlin.math.abs(it.ts - 1_830) }!!
        assertEquals(80, middle.bpm)
    }

    @Test fun leavesARealHoleAlone() {
        val hr = run(0, 60, 80) + run(4 * 3_600L, 60, 120)
        assertSame(hr, StrainScorer.bridged(hr))
    }

    @Test fun denseReadingsAreUntouched() {
        val hr = run(0, 7_200, 95)
        assertSame(hr, StrainScorer.bridged(hr))
        assertEquals(day(hr, bridge = false)!!, day(hr)!!, 0.0)
        assertEquals(0.0, StrainScorer.bridgedShare(hr), 0.0)
    }

    @Test fun nothingIsAssumedFromTooFewReadings() = assertNull(day(run(0, 5, 90) + run(3_600, 5, 90)))

    /** Installed at midday, light activity, one short reading every fifteen minutes. */
    @Test fun aLightAfternoonOfShortReadingsIsNotZero() {
        val hr = (0 until 32).flatMap { run(it * 900L, 30, if (it % 4 == 0) 112 else 92) }
        assertEquals(0.0, day(hr, bridge = false, method = StrainScorer.Method.EDWARDS)!!, 0.0)
        val effort = on21(day(hr))
        assertTrue("$effort", effort in 6.0..13.0)
        assertTrue(effort > on21(day(hr, bridge = false)))
        assertTrue(StrainScorer.bridgedShare(hr) > 0.9)
    }

    @Test fun aStillDayStaysWellBelowAnActiveOne() {
        val still = on21(day(run(0, 57_600, 72, step = 5)))
        val active = on21(day(run(0, 50_400, 80, step = 5) + run(50_400, 7_200, 130, step = 5)))
        assertTrue("$still $active", still < 9 && active > still + 3)
    }
}
