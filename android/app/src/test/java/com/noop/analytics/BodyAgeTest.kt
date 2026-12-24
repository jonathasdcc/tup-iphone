package com.noop.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyAgeTest {
    private fun inputs(rhr: Double? = 55.0, sleep: Double? = 7.5) = VitalityEngine.Inputs(
        chronoAge = 32.0, restingHR = rhr, sleepHours = sleep, sleepConsistency = 0.85,
        rmssd = 60.0, rmssdNorm = VitalityEngine.rmssdNorm(32.0), steps = 9_000.0,
    )

    @Test fun `the factors add up to the difference`() {
        val r = BodyAge.compute(inputs(), 150.0, 40.0)!!
        assertEquals(r.body - r.real, r.factors.sumOf { it.years }, 1e-9)
        assertTrue(r.factors.any { it.key == "zones" } && r.factors.any { it.key == "strength" })
    }

    @Test fun `good habits take years off and bad ones add them`() {
        fun years(strong: Double) = BodyAge.compute(inputs(), strong, null)!!.factors.first { it.key == "zones" }.years
        assertTrue(years(200.0) < 0 && years(0.0) > 0)
        assertEquals(0.0, years(BodyAge.zonesReference), 1e-9)
        assertTrue(BodyAge.compute(inputs(rhr = 50.0), null, null)!!.body < BodyAge.compute(inputs(rhr = 75.0), null, null)!!.body)
    }

    @Test fun `no age without enough to go on`() =
        assertNull(BodyAge.compute(VitalityEngine.Inputs(chronoAge = 32.0, restingHR = 60.0), 150.0, null))
}
