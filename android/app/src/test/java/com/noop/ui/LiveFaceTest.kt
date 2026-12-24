package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveFaceTest {
    @Test fun oneReadingASecondAndFiveMinutesOfThem() {
        var pulse = emptyList<Pair<Long, Int>>()
        for (s in 0L..900L) { pulse = addPulse(pulse, s, 70); pulse = addPulse(pulse, s, 71) }
        assertEquals((600L..900L).toList(), pulse.map { it.first })
        assertTrue(pulse.all { it.second == 71 })
    }

    @Test fun storedReadingsGoUnderTheLiveOnes() {
        val stored = listOf(100L to 60, 700L to 61, 800L to 62, 1_001L to 99)
        assertEquals(listOf(700L to 61, 800L to 80, 999L to 81), mergePulse(stored, listOf(800L to 80, 999L to 81), 1_000L))
    }

    @Test fun theLastMinuteSaysWhereTheHeartWent() {
        val falling = (0L..64L).map { 1_000L - it to 100 + it.toInt() }
        assertEquals(-55, minuteChange(falling, 1_000L))
        assertNull("nothing to compare with yet", minuteChange(falling.take(30), 1_000L))
        assertNull("the strap went quiet", minuteChange(falling, 1_020L))
    }

    @Test fun theHeartBeatsAtTheRateAndIsStillInBetween() {
        assertEquals(1_000L, beatPeriod(60))
        assertEquals(333L, beatPeriod(180))
        for (bpm in 30..220) assertTrue("$bpm", squeezeTime(bpm) < beatPeriod(bpm))
        assertEquals(1f, squeezeScale(0f), 0.001f)
        assertEquals(1f, squeezeScale(1f), 0.001f)
        val most = (0..100).maxOf { squeezeScale(it / 100f) }
        assertTrue("$most", most in 1.08f..1.13f)
    }
}
