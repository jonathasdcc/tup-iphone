package com.noop.analytics

import com.noop.data.GravitySample
import com.noop.data.HrSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Resting 55, maximum 193: the detector's gate is 85 and an effort begins near 110. */
class WorkoutAskTest {
    private val t0 = 1_000_000L
    private fun hr(from: Int, to: Int, bpm: Int) = (from * 60 until to * 60).map { HrSample("s", t0 + it, bpm) }
    private fun moves(from: Int, to: Int, by: Double = 0.4) =
        (from * 60 until to * 60).map { GravitySample("s", t0 + it, if (it % 2 == 0) by else 0.0, 0.0, 1.0) }

    private fun asks(hr: List<HrSample>, gravity: List<GravitySample>, now: Long = t0 + 86_400): Boolean {
        val found = AutoWorkoutDetector.detect(hr, restingHR = 55)
        assertEquals("the detector itself finds it", 1, found.size)
        return WorkoutAsk.worthAsking(found[0], hr, gravity, 55, 193, now)
    }

    @Test fun aRunIsAsked() = assertTrue(asks(hr(0, 30, 145), moves(0, 30)))

    @Test fun aBriskWalkIsAsked() = assertTrue(asks(hr(0, 30, 114), moves(0, 30, 0.15)))

    @Test fun doingThingsAroundTheHouseIsNot() = assertFalse(asks(hr(0, 40, 95), moves(0, 40)))

    @Test fun aRacingHeartSittingDownIsNot() = assertFalse(asks(hr(0, 30, 120), moves(0, 30, 0.0)))

    @Test fun shortReadingsFarApartAreNot() =
        assertFalse(asks(hr(0, 1, 120) + hr(10, 11, 120) + hr(20, 21, 120), moves(0, 21)))

    @Test fun movementThatNeverArrivedIsNot() = assertFalse(asks(hr(0, 30, 145), emptyList()))

    @Test fun oneStillGoingOnWaits() {
        assertFalse(asks(hr(0, 30, 145), moves(0, 30), now = t0 + 31 * 60))
        assertTrue(asks(hr(0, 30, 145), moves(0, 30), now = t0 + 41 * 60))
    }
}
