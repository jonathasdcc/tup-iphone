package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DayMapTest {
    private val today = LocalDate.of(2026, 12, 23) // a Wednesday

    @Test fun startsOnTheWeekOfTheFirstNightWhileThereIsRoom() {
        assertEquals(LocalDate.of(2026, 12, 21), mapStart(LocalDate.of(2026, 12, 22), today))
        assertEquals(LocalDate.of(2026, 12, 21), mapStart(null, today))
        assertEquals(LocalDate.of(2026, 11, 30), mapStart(LocalDate.of(2026, 12, 6), today))
    }

    @Test fun slidesOnceFullAndKeepsTodayInTheLastWeek() {
        val start = mapStart(LocalDate.of(2025, 1, 1), today)
        assertEquals(LocalDate.of(2026, 8, 17), start)
        assertEquals(LocalDate.of(2026, 12, 21), start.plusWeeks(MAP_WEEKS - 1L))
    }

    @Test fun aTouchFindsItsDayAndNeverTomorrow() {
        val start = LocalDate.of(2026, 8, 17)
        assertEquals(start, mapDayAt(1f, 1f, 190f, 70f, start, today))
        assertEquals(LocalDate.of(2026, 9, 2), mapDayAt(25f, 25f, 190f, 70f, start, today))
        assertEquals(today, mapDayAt(189f, 69f, 190f, 70f, start, today))
        assertEquals(today, mapDayAt(500f, 500f, 190f, 70f, start, today))
        assertEquals(start, mapDayAt(-5f, -5f, 190f, 70f, start, today))
    }

    @Test fun monthNamesNeverTouch() {
        for (w in 0L..60L) {
            val at = mapMonths(LocalDate.of(2026, 1, 5).plusWeeks(w)).map { it.first }
            assertTrue("week $w: $at", at.isNotEmpty() && at.zipWithNext().all { (a, b) -> b - a >= 2 })
        }
    }

    @Test fun greenGrowsUpwardsAmberAndRedDownwards() {
        assertEquals(1f, toneStrength(100.0), 0.001f)
        assertEquals(0f, toneStrength(67.0), 0.001f)
        assertEquals(1f, toneStrength(34.0), 0.001f)
        assertEquals(1f, toneStrength(0.0), 0.001f)
        assertTrue(toneStrength(95.0) > toneStrength(75.0))
        assertTrue(toneStrength(40.0) > toneStrength(60.0))
        assertTrue(toneStrength(5.0) > toneStrength(30.0))
        // Scores between the whole numbers stay in range.
        listOf(33.6, 66.6, 66.99).forEach { assertTrue(toneStrength(it) in 0f..1f) }
    }
}
