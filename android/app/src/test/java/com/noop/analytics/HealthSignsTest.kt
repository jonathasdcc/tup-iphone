package com.noop.analytics

import com.noop.analytics.HealthSigns.Cause
import com.noop.analytics.HealthSigns.Level
import com.noop.analytics.HealthSigns.Sign
import com.noop.data.DailyMetric
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthSignsTest {
    private val today = LocalDate.of(2026, 12, 22)
    private val wobble = listOf(-1, 0, 1, 0, 1, -1, 0)

    private fun nights(n: Int) = (n downTo 1).map { back ->
        val w = wobble[back % 7]
        DailyMetric(deviceId = "x", day = today.minusDays(back.toLong()).toString(), avgHrv = 64.0 + 5 * w, restingHr = 54 + 2 * w, respRateBpm = 14.4 + 0.4 * w, skinTempDevC = 0.2 * w)
    }

    private fun last(hrv: Double = 64.0, rhr: Int = 54, resp: Double = 14.4, skin: Double = 0.0) =
        DailyMetric(deviceId = "x", day = today.toString(), avgHrv = hrv, restingHr = rhr, respRateBpm = resp, skinTempDevC = skin)

    private fun read(row: DailyMetric, n: Int = 30) = HealthSigns.latest(nights(n) + row, today.toString()).associateBy { it.sign }

    @Test fun aUsualNightIsNormalOnAllFour() {
        val r = read(last())
        assertEquals(4, r.size)
        assertTrue(r.values.all { it.level == Level.NORMAL && it.at in 0.4f..0.6f })
    }

    @Test fun variationOnlyWorriesWhenItFallsAndRestingOnlyWhenItRises() {
        assertEquals(Level.NORMAL, read(last(hrv = 120.0)).getValue(Sign.HRV).level)
        assertEquals(Level.FAR, read(last(hrv = 30.0)).getValue(Sign.HRV).level)
        assertEquals(Level.NORMAL, read(last(rhr = 42)).getValue(Sign.RESTING).level)
        assertEquals(Level.FAR, read(last(rhr = 75)).getValue(Sign.RESTING).level)
        val r = read(last())
        assertNull(r.getValue(Sign.HRV).high)
        assertNull(r.getValue(Sign.RESTING).low)
    }

    @Test fun breathingAndSkinWorryBothWays() {
        for (v in listOf(10.0, 19.0)) assertEquals(Level.FAR, read(last(resp = v)).getValue(Sign.BREATH).level)
        for (v in listOf(-2.0, 2.0)) assertEquals(Level.FAR, read(last(skin = v)).getValue(Sign.SKIN).level)
    }

    @Test fun theLimitOnScreenIsWhereItChanges() {
        val low = read(last()).getValue(Sign.HRV).low!!
        val on = read(last(hrv = low)).getValue(Sign.HRV)
        val under = read(last(hrv = low - 1)).getValue(Sign.HRV)
        assertEquals(Level.NORMAL, on.level)
        assertEquals(Level.WATCH, under.level)
        assertTrue(on.at >= 0.25f)
        assertTrue(under.at < 0.25f && under.at >= 0.125f)
        val high = read(last()).getValue(Sign.BREATH).high!!
        assertEquals(Level.NORMAL, read(last(resp = high)).getValue(Sign.BREATH).level)
        assertEquals(Level.WATCH, read(last(resp = high + 0.1)).getValue(Sign.BREATH).level)
    }

    @Test fun theDotNeverLeavesTheBar() {
        assertEquals(0.97f, read(last(rhr = 110)).getValue(Sign.RESTING).at, 0.001f)
        assertEquals(0.03f, read(last(hrv = 6.0)).getValue(Sign.HRV).at, 0.001f)
    }

    @Test fun nothingIsJudgedBeforeFourteenNights() {
        val r = read(last(hrv = 20.0), n = 13).getValue(Sign.HRV)
        assertNull(r.level)
        assertNull(r.low)
        assertEquals(13, r.nights)
        assertNotNull(read(last(), n = 14).getValue(Sign.HRV).level)
    }

    @Test fun firstNightsShowTheTemperatureItself() {
        val row = DailyMetric(deviceId = "x", day = today.toString(), skinTempC = 34.1)
        val r = HealthSigns.latest(listOf(row), today.toString()).single()
        assertEquals(34.1, r.value, 0.001)
        assertNull(r.level)
    }

    @Test fun importedDegreesReadAsTheDifference() {
        val past = nights(30).map { it.copy(skinTempDevC = 34.0 + it.skinTempDevC!!) }
        val r = HealthSigns.latest(past + last(skin = 34.1), today.toString()).first { it.sign == Sign.SKIN }
        assertEquals(0.0, r.usual!!, 0.001)
        assertTrue(r.value in -0.2..0.3)
    }

    @Test fun anOldReadingIsNotTonights() {
        val old = nights(30).filter { it.day < today.minusDays(8).toString() }
        assertTrue(HealthSigns.latest(old, today.toString()).isEmpty())
    }

    @Test fun pastNightsAreJudgedByWhatCameBefore() {
        val p = HealthSigns.past(Sign.RESTING, nights(40) + last(rhr = 75), today.toString())
        assertEquals(14, p.size)
        assertEquals(Level.FAR, p.last().level)
        assertTrue(p.dropLast(1).all { it.level == Level.NORMAL })
    }

    @Test fun reasonsSayOnlyWhatIsKnown() {
        val (meal, alcohol) = MorningCheck.questions
        val eve = DailyMetric(deviceId = "x", day = today.minusDays(1).toString(), strain = 77.0)
        val short = last().copy(totalSleepMin = 310.0)
        val bad = HealthSigns.reasons(today.toString(), listOf(eve, short), mapOf(alcohol to true, meal to false))
        assertEquals(listOf(Cause.SLEEP, Cause.EFFORT, Cause.ALCOHOL), bad.map { it.cause })
        assertTrue(bad.none { it.good })
        val between = HealthSigns.reasons(today.toString(), listOf(eve.copy(strain = 55.0), short.copy(totalSleepMin = 390.0)), emptyMap())
        assertTrue(between.isEmpty())
    }
}
