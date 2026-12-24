package com.noop.analytics

import com.noop.data.GravitySample
import com.noop.data.HrSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Nights on a strap that banks motion only: the pulse is there just when the phone visits it. */
class NightWearTest {
    private val midnight = 1_749_513_600L
    private val bed = -0.67
    private val wake = 7.0
    private fun at(hour: Double) = midnight + (hour * 3600).toLong()
    private val from = at(-12.0)
    private val to = at(12.0)

    private fun motion(bed: Double = this.bed, wake: Double = this.wake, sofa: ClosedFloatingPointRange<Double>? = null, table: Boolean = false): List<GravitySample> {
        val r = Random(1)
        var x = 0.1; var y = 0.2; var z = 0.97
        var movingUntil = 0L
        var turn = at(bed) + 1_500
        return (from until to).map { t ->
            val asleep = t >= at(bed) && t < at(wake)
            if (asleep && !table && t >= turn) {
                movingUntil = t + r.nextLong(20, 90)
                turn = t + (1_500 * (0.4 + 1.2 * r.nextDouble())).toLong()
                val a = r.nextDouble() * 3
                x = sin(a) * 0.8; z = cos(a) * 0.8; y = 0.5
            }
            val noise = when {
                asleep && table -> 0.0005
                asleep && t >= movingUntil -> 0.002
                !asleep && sofa != null && t >= at(sofa.start) && t < at(sofa.endInclusive) -> if (r.nextDouble() < 0.10) 0.05 else 0.003
                else -> 0.12
            }
            fun n() = r.nextDouble(-noise, noise)
            GravitySample("t", t, x + n(), y + n(), z + n())
        }
    }

    /** Forty seconds of pulse every [every] minutes, except while [away]. */
    private fun visits(every: Int, away: ClosedFloatingPointRange<Double>? = null): List<HrSample> {
        val r = Random(2)
        return (from until to step every * 60L)
            .filter { away == null || it < at(away.start) || it >= at(away.endInclusive) }
            .flatMap { v -> (v until v + 40).map { HrSample("t", it, if (it >= at(bed) && it < at(wake)) 54 + r.nextInt(-3, 6) else 76 + r.nextInt(-8, 14)) } }
    }

    private fun detect(hr: List<HrSample>, g: List<GravitySample>) =
        SleepStager.detectSleep(hr = hr, rr = emptyList(), resp = emptyList(), gravity = g, useSleepStagerV2 = true)

    private fun assertNight(hr: List<HrSample>, g: List<GravitySample>, slack: Double = 0.35) {
        val s = detect(hr, g).single()
        assertEquals(bed, (s.start - midnight) / 3600.0, slack)
        assertEquals(wake, (s.end - midnight) / 3600.0, slack)
    }

    @Test fun `the night is found whatever the time between visits`() {
        val g = motion()
        for (every in listOf(10, 25, 40)) assertNight(visits(every), g)
    }

    @Test fun `the night is found with the phone away or no pulse at all`() {
        val g = motion()
        assertNight(visits(10, away = -1.0..7.1), g)
        assertNight(emptyList(), g)
    }

    @Test fun `a strap on the table all night is not a night`() =
        assertTrue(detect(visits(10, away = bed..wake), motion(table = true)).isEmpty())

    @Test fun `the sofa before bed and the lie-in after waking are not sleep`() {
        assertNight(visits(10), motion(sofa = -3.0..bed))
        assertNight(visits(10), motion(sofa = wake..8.5))
    }

    @Test fun `a strap that banks both keeps the older reading of a missing pulse`() {
        val g = motion()
        val p = SleepStager.Period("sleep", at(bed), at(wake))
        assertTrue(NightWear.hrComesWithMotion(p, g, (from until to).map { HrSample("t", it, 60) }))
        assertTrue(!NightWear.hrComesWithMotion(p, g, visits(10)))
    }

    @Test fun `a day without data does not swallow the night after it`() {
        val still = { a: Double, b: Double -> motion(bed = a, wake = b) }
        val g = still(-11.0, wake).filter { it.ts < at(-10.5) || it.ts >= at(0.0) }
        val s = detect((g.map { it.ts }).filter { it % 600 < 40 }.map { HrSample("t", it, if (it < at(wake)) 54 else 78) }, g).single()
        assertEquals(0.0, (s.start - midnight) / 3600.0, 0.35)
        assertEquals(wake, (s.end - midnight) / 3600.0, 0.35)
    }
}
