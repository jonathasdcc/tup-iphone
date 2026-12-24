package com.noop.analytics

import com.noop.data.DailyMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** A day's Charge is scored against the nights BEFORE it, so later nights never rewrite it. */
class DayBaselinesTest {

    private val first = LocalDate.parse("2026-10-01")
    private fun day(i: Int) = first.plusDays(i.toLong()).toString()
    private fun nights(values: List<Double?>, cfg: MetricCfg = Baselines.hrvCfg, epoch: Double = 0.0) =
        DayBaselines.Nights(emptyList(), values.mapIndexed { i, v -> day(i) to v }, cfg, epoch)

    private fun baselines(hrv: List<Double?>, epoch: Double = 0.0) = DayBaselines(
        hrv = nights(hrv, epoch = epoch),
        restingHR = nights(hrv.map { v -> v?.let { 55.0 } }, Baselines.restingHRCfg, epoch),
        resp = nights(hrv.map { v -> v?.let { 15.0 } }, Baselines.respCfg, epoch),
        skinTemp = nights(hrv.map { v -> v?.let { 33.0 } }, Baselines.metricCfg.getValue("skin_temp"), epoch),
        newestDay = day(hrv.size - 1),
    )

    private val history = List(30) { 50.0 + (it % 5) }

    @Test
    fun laterNightsDoNotChangeAnEarlierDay() {
        val before = baselines(history).forDay(day(20))
        val after = baselines(history + List(15) { 95.0 }).forDay(day(20))
        assertEquals(before, after)
    }

    @Test
    fun theNightItselfIsNotPartOfItsOwnBaseline() {
        val calm = baselines(history).forDay(day(29)).hrv
        val spike = baselines(history.dropLast(1) + 120.0).forDay(day(29)).hrv
        assertEquals(calm, spike)
    }

    @Test
    fun usesOnlyTheSixtyNightsBeforeTheDay() {
        val old = baselines(List(8) { 120.0 } + List(61) { 50.0 }).forDay(day(68)).hrv!!
        assertEquals(50.0, old.baseline, 1e-9)
        assertEquals(60, old.nValid)
    }

    @Test
    fun firstNightsAreScoredWithTheFirstFourAndThenStay() {
        val four = baselines(history.take(4))
        assertTrue(four.forDay(day(0)).hrv!!.usable)
        assertTrue(four.forDay(day(3)).hrv!!.usable)
        val later = baselines(history)
        for (i in 0..3) assertEquals(four.forDay(day(i)), later.forDay(day(i)))
    }

    @Test
    fun threeNightsAreStillCalibrating() {
        assertFalse(baselines(history.take(3)).forDay(day(2)).hrv!!.usable)
    }

    @Test
    fun recalibratingOnlyAffectsTheDaysAfterIt() {
        val pressed = first.plusDays(25).atStartOfDay().toEpochSecond(ZoneOffset.UTC) + 36_000.0
        val plain = baselines(history)
        val reset = baselines(history, epoch = pressed)
        assertEquals(plain.forDay(day(20)), reset.forDay(day(20)))
        assertEquals(plain.forDay(day(25)), reset.forDay(day(25)))
        // Two nights in, the new baseline is still calibrating.
        assertFalse(baselines(history.take(28), epoch = pressed).forDay(day(27)).hrv!!.usable)
    }

    @Test
    fun respirationRestartsAtADeviceChangeOnlyFromThatDayOn() {
        val values = List(30) { if (it < 20) 14.0 else 17.0 }
        val sources = List(30) { day(it) to if (it < 20) "oura-import" else "my-whoop" }
        val b = DayBaselines(
            hrv = nights(history), restingHR = nights(history.map { 55.0 }, Baselines.restingHRCfg),
            resp = DayBaselines.Nights(emptyList(), values.mapIndexed { i, v -> day(i) to v }, Baselines.respCfg, 0.0, sources),
            skinTemp = nights(emptyList()), newestDay = day(29),
        )
        assertEquals(14.0, b.forDay(day(15)).resp!!.baseline, 1e-9)
        assertEquals(17.0, b.forDay(day(29)).resp!!.baseline, 1e-9)
    }

    @Test
    fun theDashboardResolvesTheSameBaselineAsTheEngine() {
        val rows = history.mapIndexed { i, v ->
            DailyMetric(deviceId = "x-noop", day = day(i), avgHrv = v, restingHr = 55, respRateBpm = 15.0)
        }
        val shown = ChargeBaselines.resolve(emptyList(), rows, day(29), 0.0, 0.0)
        val engine = baselines(history)
        for (i in listOf(2, 10, 22, 29)) {
            assertEquals(engine.forDay(day(i)).hrv, shown.forDay(day(i)).hrv)
            assertEquals(engine.forDay(day(i)).restingHR, shown.forDay(day(i)).restingHR)
        }
        assertNotEquals(shown.hrv, shown.forDay(day(10)).hrv)
    }

    // Recovery's number is held back until the fourteenth night the strap measured.

    @Test
    fun theFourteenthNightIsTheFirstWithARecovery() {
        val b = baselines(history)
        val night = DailyMetric(deviceId = "x-noop", day = "", avgHrv = 52.0, restingHr = 55, respRateBpm = 15.0, efficiency = 0.9)
        fun recovery(i: Int) = IntelligenceEngine.recomputeRecoveryDaily(night.copy(day = day(i)), 33.0, b.forDay(day(i))).recovery
        for (i in 0..12) assertEquals("night ${i + 1}", null, recovery(i))
        for (i in 13..29) assertTrue("night ${i + 1}", recovery(i) != null)
    }

    @Test
    fun nightsFromBeforeTheAppAndNightsWithoutAReadingDoNotCount() {
        val b = DayBaselines(
            hrv = nights(history.mapIndexed { i, v -> if (i == 25) null else v }), restingHR = nights(history.map { 55.0 }, Baselines.restingHRCfg),
            resp = nights(emptyList()), skinTemp = nights(emptyList()), newestDay = day(29), since = day(20),
        )
        assertEquals(0, b.learned(day(19)))
        assertEquals(1, b.learned(day(20)))
        assertEquals(9, b.learned(day(29)))
        assertEquals(28, b.forDay(day(29)).hrv!!.nValid) // they still say what is usual
    }

    @Test
    fun recalibratingCountsFromZero() {
        val pressed = first.plusDays(25).atStartOfDay().toEpochSecond(ZoneOffset.UTC) + 36_000.0
        val b = baselines(history, epoch = pressed)
        assertEquals(26, b.learned(day(25)))
        assertEquals(1, b.learned(day(26)))
    }

    @Test
    fun aNormalNightAfterAnImportIsNotATerribleOne() {
        // Another app read 90 ms, steadily; the strap, measured this way, reads 63.
        val lent = (0..3).map { day(it) to 90.0 + 4 * (it % 2) }
        val own = (0..2).map { day(18 + it) to 63.0 + it }
        val old = Baselines.foldHistory((lent + own.dropLast(1)).map { it.second }, Baselines.hrvCfg)
        val b = DayBaselines(
            hrv = DayBaselines.Nights(lent, own, Baselines.hrvCfg, 0.0),
            restingHR = DayBaselines.Nights(emptyList(), own.map { it.first to 55.0 }, Baselines.restingHRCfg, 0.0),
            resp = nights(emptyList()), skinTemp = nights(emptyList()), newestDay = day(20),
        )
        fun score(base: BaselineState) = RecoveryScorer.recovery(
            hrv = 65.0, rhr = 55.0, resp = null, hrvBaseline = base, rhrBaseline = null, respBaseline = null, sleepPerf = 0.9, skinTempDev = null,
        )!!
        println("import: before ${score(old)}, now ${score(b.forDay(day(20)).hrv!!)}")
        assertTrue(score(b.forDay(day(20)).hrv!!) > score(old) + 15)
        assertEquals(3, b.forDay(day(20)).nights)
        assertEquals(null, IntelligenceEngine.recomputeRecoveryDaily(DailyMetric("x-noop", day(20), avgHrv = 65.0, restingHr = 55), null, b.forDay(day(20))).recovery)
    }
}
