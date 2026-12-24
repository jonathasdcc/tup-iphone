package com.noop.analytics

import com.noop.data.GravitySample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

class WristStepsTest {
    /** Ninety minutes repeating still, walking, fidgeting in ten-minute blocks. The same formula fed the
     *  Python model the expected numbers below come from. */
    private fun day(motion: Boolean = true, start: Long = 1_800_000_000L): List<GravitySample> = (0 until 5400).map { t ->
        val a = sin(t * 12.9898) * 43758.5453; val u = a - floor(a)
        val b = sin(t * 78.233) * 12543.123; val w = b - floor(b)
        val (d, angle) = when (t / 600 % 3) {
            1 -> 0.3 + 0.15 * u to 0.6 + 0.1 * u
            2 -> 0.02 + 0.2 * u * w to 1.2 * w * floor(u * 2)
            else -> 0.01 + 0.005 * u to 0.2
        }
        GravitySample("s", start + t, sin(angle), cos(angle), 0.0, dynAccel = if (motion) d else null)
    }

    private fun blockSteps(byMinute: Map<Long, Double>, kind: Int, start: Long = 1_800_000_000L) =
        byMinute.filterKeys { ((it * 60 - start) / 600 % 3).toInt() == kind }.values.sum()

    @Test
    fun matchesTheTrainedModel() {
        val steps = WristSteps.byMinute(day())
        assertEquals(2594.94, steps.values.sum(), 1.0)
        assertEquals(0.1782, steps.getValue((1_800_000_000L + 5 * 60) / 60), 1e-3)
        assertEquals(86.4582, steps.getValue((1_800_000_000L + 15 * 60) / 60), 1e-3)
    }

    @Test
    fun countsWalkingAndNotStillnessOrFidgeting() {
        val steps = WristSteps.byMinute(day())
        assertTrue(blockSteps(steps, 1) / 30 in 75.0..125.0)
        assertTrue(blockSteps(steps, 0) < 60)
        assertTrue(blockSteps(steps, 2) < 0.1 * blockSteps(steps, 1))
    }

    @Test
    fun gravityAloneNeedsMostOfADay() {
        assertNull(WristSteps.estimate(day(motion = false)))
        val long = (0 until 6).flatMap { day(motion = false, start = 1_800_000_000L + it * 5400L) }
        assertTrue(WristSteps.estimate(long)!! > 0)
    }

    @Test
    fun aMotionFieldThatDoesNotFollowTheWristIsIgnored() {
        val nonsense = day().mapIndexed { i, s -> s.copy(dynAccel = if (i / 600 % 3 == 0) 0.4 else 0.01) }
        assertNull(WristSteps.estimate(nonsense))
    }

    @Test
    fun emptyOrSparseDataHasNoAnswer() {
        assertNull(WristSteps.estimate(emptyList()))
        assertNull(WristSteps.estimate(day().filterIndexed { i, _ -> i % 60 == 0 }))
    }

    @Test
    fun gapsDoNotInventSteps() {
        val holed = day().filter { (it.ts - 1_800_000_000L) / 600 % 3 != 1L }
        assertTrue(WristSteps.estimate(holed)!! < 300)
    }

    @Test
    fun phoneDaysOnlyFineTune() {
        val p = { strap: Double, phone: Double -> StepsEstimateEngine.CalibrationPoint(strap, phone) }
        assertEquals(1.0, WristSteps.scale(emptyList(), null).coefficient, 0.0)
        assertEquals(1.0, WristSteps.scale(listOf(p(5000.0, 9000.0)), null).coefficient, 0.0)
        assertEquals(1.2, WristSteps.scale(List(4) { p(5000.0, 6000.0) }, null).coefficient, 1e-9)
        assertEquals(1.6, WristSteps.scale(List(4) { p(1000.0, 9000.0) }, null).coefficient, 1e-9)
        assertEquals(0.8, WristSteps.scale(List(4) { p(5000.0, 6000.0) }, 0.8).coefficient, 0.0)
    }
}
