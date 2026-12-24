package com.noop.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetDayTest {
    @Test fun survivesTheTripToDisk() {
        val full = WidgetSamples.full()
        assertEquals(full, WidgetDay.decode(full.encode()))
        val empty = WidgetDay(LocalDate.of(2026, 12, 22))
        assertEquals(empty, WidgetDay.decode(empty.encode()))
    }

    @Test fun unreadableTextIsNothingYet() {
        assertNull(WidgetDay.decode(null))
        assertNull(WidgetDay.decode("{\"day\":\"2026-12-22\"}"))
    }

    @Test fun aNewDayKeepsTheWeekAndTheStrapButNotYesterdaysFigures() {
        val full = WidgetSamples.full()
        val next = full.on(full.day.plusDays(1))
        assertEquals(full.recovery, next.recovery)
        assertTrue(next.carried)
        assertNull(next.effort); assertNull(next.heartNow); assertNull(next.steps); assertNull(next.asleepMin); assertNull(next.energy)
        assertTrue(next.heart.isEmpty())
        assertEquals(full.battery, next.battery)
        assertEquals(7, next.week.size)
        assertEquals(full.week.last(), next.week[5])
        assertNull(next.week.last().recovery)
    }
}
