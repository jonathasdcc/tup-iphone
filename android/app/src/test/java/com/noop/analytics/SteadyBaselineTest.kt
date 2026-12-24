package com.noop.analytics

import com.noop.data.DailyMetric
import java.time.LocalDate
import java.util.Random
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SteadyBaselineTest {
    private val first = LocalDate.of(2026, 9, 1)
    private fun day(i: Int) = first.plusDays(i.toLong()).toString()
    private val cfg = Baselines.hrvCfg
    private fun nights(n: Int, mean: Double, sd: Double, seed: Long = 1) = Random(seed).let { r -> List(n) { mean + sd * r.nextGaussian() } }
    private fun sigma(s: BaselineState) = Baselines.sigma(s)

    /** Mean over many people of how far the learned spread is from the real one. */
    private fun miss(n: Int, read: (List<Double>) -> BaselineState) = (1L..400L).map { abs(sigma(read(nights(n, 60.0, 12.0, it))) - 12.0) }.average()

    @Test fun itLearnsHowMuchSomebodyVariesSooner() {
        for (n in listOf(7, 14, 21)) assertTrue(miss(n) { Baselines.steady(it, cfg) } < 0.7 * miss(n) { Baselines.foldHistory(it, cfg) })
    }

    @Test fun oneFreakNightBarelyMovesTheLevel() {
        val usual = nights(20, 60.0, 6.0)
        val with = Baselines.steady(usual + 200.0, cfg).baseline - Baselines.steady(usual, cfg).baseline
        assertTrue("$with", with in 0.0..2.5)
    }

    @Test fun theLevelFollowsALastingChange() {
        val s = Baselines.steady(nights(20, 50.0, 5.0) + nights(40, 65.0, 5.0, 2), cfg)
        assertTrue("${s.baseline}", s.baseline > 60.0)
    }

    @Test fun nightsAreCountedAndGoStaleAsBefore() {
        assertFalse(Baselines.steady(nights(3, 60.0, 5.0), cfg).usable)
        assertTrue(Baselines.steady(nights(4, 60.0, 5.0), cfg).usable)
        assertFalse(Baselines.steady(nights(13, 60.0, 5.0), cfg).trusted)
        assertTrue(Baselines.steady(nights(14, 60.0, 5.0), cfg).trusted)
        assertEquals(BaselineStatus.STALE, Baselines.steady(nights(20, 60.0, 5.0) + List(15) { null }, cfg).status)
        assertEquals(0, Baselines.steady(listOf(null, 999.0), cfg).nValid)
    }

    @Test fun nightsBeforeARecalibrationAreDropped() {
        val v = List(10) { 90.0 } + List(5) { 50.0 }
        val s = Baselines.steady(v, cfg, v.indices.map(::day), Baselines.isoEpochDay(day(10))!! * 86_400.0)
        assertEquals(50.0, s.baseline, 1e-9)
        assertEquals(5, s.nValid)
    }

    @Test fun anotherAppLendsTheSpreadButNotTheLevel() {
        val own = nights(6, 60.0, 9.0, 3)
        val lent = nights(40, 80.0, 24.0, 4) // varies 30 %
        val s = Baselines.steady(own, cfg, lent = lent)
        assertEquals(Baselines.steady(own, cfg).baseline, s.baseline, 1e-9)
        assertEquals(6, s.nValid)
        assertTrue(sigma(s) > sigma(Baselines.steady(own, cfg)))
    }

    @Test fun aFreakNightFromAnotherAppDoesNotWidenTheSpread() {
        val own = nights(5, 60.0, 6.0, 3)
        val lent = nights(35, 80.0, 8.0, 4)
        val plain = sigma(Baselines.steady(own, cfg, lent = lent))
        assertTrue(sigma(Baselines.steady(own, cfg, lent = lent + listOf(10.0, 12.0))) < 1.45 * plain)
    }

    @Test fun anotherAppStandsInUntilTheFourthNight() {
        val lent = List(20) { 80.0 + it % 3 }
        assertEquals(lent.average(), Baselines.steady(emptyList(), cfg, lent = lent).baseline, 1e-9)
        val two = Baselines.steady(listOf(60.0, 60.0), cfg, lent = lent)
        assertEquals((60.0 + lent.average()) / 2, two.baseline, 1e-9)
        assertTrue(two.usable)
        assertEquals(2, two.nValid)
        assertEquals(60.0, Baselines.steady(List(4) { 60.0 }, cfg, lent = lent).baseline, 1e-9)
    }

    private fun days(hrv: List<Double>, imported: List<Pair<String, Double?>> = emptyList()): DayBaselines {
        fun n(v: List<Double>, c: MetricCfg) = DayBaselines.Nights(imported.takeIf { c == cfg }.orEmpty(), v.mapIndexed { i, x -> day(i) to x }, c, 0.0)
        return DayBaselines(
            n(hrv, cfg), n(hrv.map { 55.0 }, Baselines.restingHRCfg), n(hrv.map { 14.0 }, Baselines.respCfg),
            n(hrv.map { 34.0 }, Baselines.metricCfg.getValue("skin_temp")), day(hrv.size - 1),
        )
    }

    @Test fun laterNightsNeverMoveADay() {
        val v = nights(60, 60.0, 12.0)
        assertEquals(days(v.take(41)).forDay(day(40)), days(v).forDay(day(40)))
    }

    @Test fun ownNightsWinTheirDayOverAnImport() {
        val v = List(10) { 60.0 }
        val lent = (0 until 10).map { day(it) to 120.0 as Double? }
        assertEquals(days(v).forDay(day(9)).hrv, days(v, lent).forDay(day(9)).hrv)
    }

    @Test fun aNightFarFromTheImportIsNotAWarning() {
        val lent = (0 until 40).map { DailyMetric(deviceId = "my-whoop", day = day(it), avgHrv = 95.0 + it % 5) }
        val own = (50 until 52).map { DailyMetric(deviceId = "my-whoop-noop", day = day(it), avgHrv = 58.0) }
        assertEquals(null, HealthSigns.on(HealthSigns.Sign.HRV, own.last(), lent + own)!!.level)
    }

    @Test fun healthJudgesEachNightAgainstNightsMeasuredAlike() {
        val lent = (0 until 40).map { DailyMetric(deviceId = "my-whoop", day = day(it), avgHrv = 100.0 + it % 5) }
        val own = (50 until 60).map { DailyMetric(deviceId = "my-whoop-noop", day = day(it), avgHrv = 60.0 + it % 3) }
        val r = HealthSigns.on(HealthSigns.Sign.HRV, own.last(), lent + own)!!
        assertEquals(9, r.nights)
        assertEquals(null, r.level)
        assertEquals(HealthSigns.Level.NORMAL, HealthSigns.on(HealthSigns.Sign.HRV, lent.last(), lent + own)!!.level)
    }
}
