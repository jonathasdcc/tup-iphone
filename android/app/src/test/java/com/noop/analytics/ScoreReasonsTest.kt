package com.noop.analytics

import com.noop.data.DailyMetric
import com.noop.data.HrSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.random.Random

class ScoreReasonsTest {
    private fun base(mean: Double, spread: Double, n: Int = 20) =
        BaselineState(mean, spread, n, 0, if (n < 4) BaselineStatus.CALIBRATING else BaselineStatus.TRUSTED)

    private val hrvBase = base(64.0, 5.4)
    private val rhrBase = base(54.0, 2.0)
    private val respBase = base(14.4, 0.5)

    private fun why(hrv: Double, rhr: Double, resp: Double?, sleep: Double?, skin: Double?, shift: Double = 0.0): ScoreReasons.Recovery? {
        val score = RecoveryScorer.recovery(hrv, rhr, resp, hrvBase, rhrBase, respBase, sleep, skin)!!
        return ScoreReasons.recovery(score + shift, hrv, rhr, resp, sleep, skin, hrvBase, rhrBase, respBase)
    }

    @Test fun wholeSharesAddUpWithAnySigns() {
        val r = Random(3)
        repeat(500) {
            val parts = List(r.nextInt(1, 8)) { r.nextDouble(-30.0, 40.0) }
            val total = parts.sum().roundToInt() + r.nextInt(-1, 2)
            assertEquals(total, ScoreReasons.wholeShares(parts, total).sum())
        }
        assertEquals(emptyList<Int>(), ScoreReasons.wholeShares(emptyList(), 3))
    }

    @Test fun recoveryPointsAlwaysReachTheScore() {
        val r = Random(5)
        repeat(1_000) {
            val w = why(
                r.nextDouble(25.0, 120.0), r.nextDouble(42.0, 75.0), if (r.nextBoolean()) r.nextDouble(12.0, 18.0) else null,
                if (r.nextInt(5) > 0) r.nextDouble(0.3, 1.0) else null, if (r.nextBoolean()) r.nextDouble(-2.0, 2.0) else null,
            )!!
            assertEquals(58, w.start)
            assertEquals(w.total, w.start + w.parts.sumOf { it.points ?: 0 })
            assertEquals(1.0, w.parts.sumOf { it.weight ?: 0.0 }, 1e-9)
        }
    }

    @Test fun recoverySignsFollowTheBody() {
        val w = why(71.0, 52.0, 14.9, 0.84, 0.4)!!.parts.associate { it.input to it.points }
        assertTrue(w[ScoreReasons.RecoveryInput.HRV]!! > 0)
        assertTrue(w[ScoreReasons.RecoveryInput.RESTING]!! > 0)
        assertTrue(w[ScoreReasons.RecoveryInput.BREATH]!! < 0)
        assertTrue(w[ScoreReasons.RecoveryInput.SKIN]!! < 0)
    }

    @Test fun opposingInputsThatCancelStaySmall() {
        // HRV and resting heart pull apart so the sum is almost zero: no part may blow up.
        val w = why(64.0 - 5.4 * 0.2, 54.0 - 2.0 * 0.55, null, 0.85, null)!!
        assertEquals(w.total, w.start + w.parts.sumOf { it.points ?: 0 })
        assertTrue(w.parts.all { kotlin.math.abs(it.points ?: 0) <= 8 })
        val usual = why(64.0, 54.0, 14.4, 0.85, 0.0)!!
        assertTrue(usual.parts.all { it.points == 0 })
    }

    @Test fun unmeasuredInputsStayOut() {
        val w = why(71.0, 52.0, null, 0.84, null)!!
        assertNull(w.parts.first { it.input == ScoreReasons.RecoveryInput.BREATH }.points)
        assertNull(w.parts.first { it.input == ScoreReasons.RecoveryInput.SKIN }.weight)
    }

    @Test fun aScoreMadeElsewhereIsNotExplained() {
        assertNull(why(71.0, 52.0, 14.9, 0.84, 0.4, shift = 6.0))
        assertNull(ScoreReasons.recovery(70.0, 71.0, 52.0, null, 0.84, null, base(64.0, 5.4, 2), rhrBase, null))
    }

    private fun night(asleep: Double, need: Double?, eff: Double, deep: Double?, rem: Double?, reg: Double?) = DailyMetric(
        deviceId = "d", day = "2026-12-22", totalSleepMin = asleep, efficiency = eff, deepMin = deep, remMin = rem,
        sleepNeedMin = need, sleepRegularity = reg,
    )

    @Test fun sleepPartsAreTheScorersOwn() {
        val r = Random(9)
        repeat(1_000) {
            val asleep = r.nextDouble(60.0, 620.0)
            val d = night(
                asleep, if (r.nextBoolean()) r.nextDouble(480.0, 570.0) else null, r.nextDouble(0.4, 1.0),
                if (r.nextInt(6) > 0) asleep * r.nextDouble(0.0, 0.3) else null, asleep * r.nextDouble(0.0, 0.35), if (r.nextBoolean()) r.nextDouble() else null,
            )
            val s = ScoreReasons.sleep(RestScorer.restFromDaily(d)!!, d)!!
            assertEquals(RestScorer.restFromDaily(d)!!.roundToInt(), s.parts.sumOf { it.points })
            assertTrue(s.parts.all { it.points in 0..it.max })
        }
        assertEquals(listOf(44, 19, 14, 7), ScoreReasons.sleep(84.0, night(432.0, 495.0, .93, 66.0, 90.0, .72))!!.parts.map { it.points })
        assertNull(ScoreReasons.sleep(91.0, night(432.0, 495.0, .93, 66.0, 90.0, .72)))
        val percent = night(432.0, 495.0, 93.0, 66.0, 90.0, .72)
        assertNull(ScoreReasons.sleep(RestScorer.restFromDaily(percent)!!, percent))
    }

    private val zones = HrZones.zones(maxHR = 187.0, source = "tanaka", customLowerBounds = null)
    private val spans = listOf(ScoreReasons.Span(1_000 * 60, 1_032 * 60), ScoreReasons.Span(740 * 60, 758 * 60))

    /** Midnight at 0: a quiet day at 78, a walk at 12:20, a run at 16:40, and nobody measured 13:00 to 14:30. */
    private fun day(gap: Boolean = true) = (0L until 1_140L).filterNot { gap && it in 780..869 }.map { m ->
        HrSample("d", m * 60, when (m) { in 0..419 -> 54; in 740..757 -> 106; in 1_000..1_031 -> 146; else -> 95 })
    }

    private fun load(hr: List<HrSample>, method: StrainScorer.Method, shift: Double = 0.0): ScoreReasons.Load? {
        val shown = StrainScorer.strain(hr, 187.0, 52.0, method, "male", bridgeGaps = true)!!
        return ScoreReasons.effort(shown + shift, hr, 0, 187.0, 52.0, method, "male", spans, zones)
    }

    @Test fun effortSplitsAddUpEveryWay() {
        for (method in StrainScorer.Method.entries) {
            val l = load(day(), method)!!
            assertEquals(l.total, l.spans.sum() + l.rest, 1e-6)
            assertEquals(l.total, l.zones.sum(), 1e-6)
            assertEquals(l.total, l.hours.sumOf { it.first + it.second }, 1e-6)
            assertEquals(l.estimated, l.hours.sumOf { it.second }, 1e-6)
            val shown = l.score * 0.21
            assertEquals((shown * 10).roundToInt(), (ScoreReasons.points(l.spans + l.rest, l.total, shown, 0.1).sum() * 10).roundToInt())
        }
    }

    @Test fun effortLoadIsTheScorersOwn() {
        val l = load(day(), StrainScorer.Method.BANISTER)!!
        val d = StrainScorer.logMapDenominator(StrainScorer.Method.BANISTER, "male")
        assertEquals(l.score, StrainScorer.trimpToStrain(l.total, d), 0.011)
    }

    @Test fun effortEstimateOnlyWhereNothingWasMeasured() {
        val l = load(day(), StrainScorer.Method.BANISTER)!!
        assertTrue(l.hours[13].second > 0 && l.hours[14].second > 0)
        assertEquals(0.0, l.hours[16].second, 0.0)
        assertEquals(0.0, load(day(gap = false), StrainScorer.Method.BANISTER)!!.estimated, 0.0)
        assertEquals(0, l.hourSpan[16])
        assertNull(l.hourSpan[10])
    }

    @Test fun effortFromElsewhereIsNotExplained() {
        assertNotNull(load(day(), StrainScorer.Method.BANISTER, 2.0))
        assertNull(load(day(), StrainScorer.Method.BANISTER, 12.0))
        assertNull(ScoreReasons.effort(30.0, emptyList(), 0, 187.0, 52.0, StrainScorer.Method.BANISTER, "male", spans, zones))
    }
}
