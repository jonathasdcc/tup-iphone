package com.noop.analytics

import com.noop.data.GravitySample
import com.noop.data.HrRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayNapTest {
    private val noon = 1_780_315_200L          // 12:00 UTC
    private val napStart = noon + 3_600
    private val napEnd = napStart + 34 * 60

    /** Reading every ten seconds from 12:00 to 15:00: awake and moving, but for [quiet]. */
    private fun motion(quiet: List<LongRange> = listOf(napStart until napEnd), swing: Double = 0.4, still: Double = 0.0, until: Long = noon + 3 * 3_600) =
        (noon until until step 10).map { t ->
            val s = if (quiet.any { t in it }) still else swing
            GravitySample("t", t, if ((t / 10) % 2 == 0L) s / 2 else -s / 2, 0.0, 1.0)
        }

    private fun heart(asleep: Int = 56, awake: Int = 78, until: Long = noon + 3 * 3_600) =
        (noon until until step 5).map { HrRow(it, if (it in napStart until napEnd) asleep else awake) }

    @Test fun aClearNapIsFoundWithItsTimes() {
        val f = DayNap.find(motion(), heart(), 54)!!
        assertTrue(f.sure)
        assertEquals(napStart.toDouble(), f.nap.start.toDouble(), 180.0)
        assertEquals(napEnd.toDouble(), f.nap.end.toDouble(), 180.0)
    }

    @Test fun lyingAwakeIsNotANap() = assertNull(DayNap.find(motion(), heart(asleep = 74), 54))

    @Test fun aHeartHalfwayDownIsAsked() = assertFalse(DayNap.find(motion(), heart(asleep = 64), 54)!!.sure)

    @Test fun withoutAKnownRestingHeartItIsAsked() = assertFalse(DayNap.find(motion(), heart(), null)!!.sure)

    @Test fun aStrapOffTheWristIsNotANap() {
        assertNull(DayNap.find(motion(), emptyList(), 54))
        assertNull(DayNap.find(motion(), heart().filter { it.ts !in napStart until napEnd }, 54))
    }

    @Test fun oneStillGoingOnWaitsForItsEnd() =
        assertNull(DayNap.find(motion(until = napEnd - 300), heart(until = napEnd - 300), 54))

    @Test fun turningOverDoesNotEndIt() {
        val turn = napStart + 15 * 60
        val f = DayNap.find(motion(listOf(napStart until turn, turn + 60 until napEnd)), heart(), 54)!!
        assertEquals(34.0, f.nap.durationS / 60.0, 4.0)
    }

    @Test fun tenMinutesOnTheSofaIsNotANap() =
        assertNull(DayNap.find(motion(listOf(napStart until napStart + 600)), heart(), 54))

    @Test fun whatIsAlreadyToldIsNotFoundAgain() =
        assertNull(DayNap.find(motion(), heart(), 54, listOf(napStart + 300 to napEnd)))

    @Test fun theSearchStartsAfterTheNight() {
        val midnight = noon - 12 * 3_600
        assertEquals(midnight + 9 * 3_600, DayNap.searchFrom(noon, 0, midnight + 6 * 3_600))
        assertEquals(midnight + 11 * 3_600, DayNap.searchFrom(noon, 0, midnight + 10 * 3_600))
        assertFalse(DayNap.inDaytime(midnight + 8 * 3_600, 0))
        assertTrue(DayNap.inDaytime(noon, -3 * 3_600))
        assertFalse(DayNap.inDaytime(noon + 12 * 3_600, 0))
    }
}
