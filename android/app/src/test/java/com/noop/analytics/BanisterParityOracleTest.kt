package com.noop.analytics

import com.noop.data.HrSample
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins the Banister curve over eight intensities held for a day.
 *
 * It began as a copy of the Swift twin's output. Tup raised the sedentary floor from 10% to 20% HRR (see
 * [StrainScorer.banisterSedentaryHRR]), so these are Tup's own values: sitting nets nothing, the top is unmoved.
 *
 * Calls the low-level functions with explicit durations rather than going through `strain()`, so the two
 * sides are fed identical inputs and any difference is the formula's, not the sampling's.
 */
class BanisterParityOracleTest {
    @Test
    fun `every intensity scores as pinned`() {
        val rest = 50.0
        val mx = 190.0
        val reserve = mx - rest
        val b = StrainScorer.banisterBMen
        val floor = StrainScorer.banisterBaselineRatePerMinute(b)
        val denom = StrainScorer.logMapDenominator(StrainScorer.Method.BANISTER, "male")

        val out = StringBuilder()
        for (f in listOf(0.0, 0.05, 0.10, 0.15, 0.20, 0.35, 0.60, 1.00)) {
            val bpm = (rest + f * (mx - rest)).toInt()
            val hr = (0 until 24 * 60 * 60).map { HrSample(deviceId = "t", ts = it.toLong(), bpm = bpm) }
            val durs = List(hr.size) { 1.0 / 60.0 }
            val trimp = StrainScorer.banisterTRIMP(hr, rest, reserve, durs, b, floorRatePerMinute = floor)
            val score = StrainScorer.trimpToStrain(trimp, denom)
            out.append(String.format(java.util.Locale.ROOT, "%.2f=%.6f%n", f, score))
        }
        assertEquals(PINNED.trimStart('\n'), out.toString().replace(System.lineSeparator(), "\n"))
    }

    private companion object {
        const val PINNED = """
0.00=0.000000
0.05=0.000000
0.10=0.000000
0.15=0.000000
0.20=0.000000
0.35=67.700000
0.60=83.890000
1.00=100.000000
"""
    }
}
