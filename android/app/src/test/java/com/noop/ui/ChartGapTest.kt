package com.noop.ui

import com.noop.widget.StressPoint
import com.noop.widget.StressTrace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every silence in a chart is filled with an estimate that is told apart from what was measured. */
class ChartGapTest {
    private fun at(hour: Double, level: Double?) = StressPoint((hour * 3600).toLong(), level)

    @Test fun aSilenceIsFilledAlongTheLineBetweenItsNeighbours() {
        // 11 h and 12 h are missing from the list altogether, as they are when no heart rate arrived.
        val drawn = StressTrace.bridged(listOf(at(10.0, 1.0), at(13.0, 2.5)))
        assertEquals(listOf(false, true, true, true, true, true, false), drawn.map { it.estimated })
        assertEquals(1.75, drawn[3].level, 1e-9)
        assertEquals((11.5 * 3600).toLong(), drawn[3].ts)
    }

    @Test fun anUnscoredHourIsFilledAndAnUnscoredHalfHourBetweenTwoScoredOnesIsNotASilence() {
        assertTrue(StressTrace.hasGap(listOf(at(10.0, 1.0), at(11.0, null), at(12.0, 1.0))))
        val covered = listOf(at(10.0, 1.0), at(10.5, null), at(11.0, 2.0))
        assertFalse(StressTrace.hasGap(covered))
        assertEquals(1, StressTrace.segments(covered, 100f, 100f).size)
    }

    @Test fun nothingIsGuessedBeforeTheFirstReadingOrAfterTheLast() {
        val drawn = StressTrace.bridged(listOf(at(6.0, null), at(10.0, 1.0), at(11.0, 1.0), at(15.0, null)))
        assertEquals(2, drawn.size)
        assertTrue(StressTrace.bridged(listOf(at(6.0, null))).isEmpty())
    }

    @Test fun theEstimateStaysOutOfTheAverage() {
        val day = listOf(at(10.0, 1.0), at(11.0, 1.0), at(16.0, 3.0))
        assertEquals(5.0 / 3, StressTrace.stats(day)!!.mean, 1e-9)
    }

    @Test fun aMissingDayBreaksADailyLine() {
        assertNull(dayGapSegmentIds(listOf("2026-12-20", "2026-12-21", "2026-12-22")))
        assertEquals(listOf("0", "1", "1"), dayGapSegmentIds(listOf("2026-12-18", "2026-12-21", "2026-12-22")))
        assertNull(dayGapSegmentIds(emptyList()))
        assertNull(dayGapSegmentIds(listOf("?", "2026-12-22")))
    }
}
