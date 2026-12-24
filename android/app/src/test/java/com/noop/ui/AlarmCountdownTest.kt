package com.noop.ui

import com.noop.alarm.SmartAlarmScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * The Alarms hero countdown ("Alarm in 17 hours 47 minutes", with the date beneath it).
 *
 * Twin of the Apple `AlarmWakeTimeLabellingTests` countdown cases. The invariant on both platforms is the
 * same: the readout resolves through the SAME pure function the scheduler arms from, takes the per-day
 * overrides, and is not shown at all when nothing will actually fire. A countdown is a promise.
 */
class AlarmCountdownTest {

    /**
     * An override day counts down to ITS deadline, not the default one.
     *
     * This is the behaviour behind the display: a day whose wake was moved has a different deadline, and a
     * countdown resolved from the default would be wrong on exactly the days someone took the trouble to
     * change. `nextDeadline` is pure but for the clock, so it pins without an AlarmManager.
     */
    @Test fun anOverrideDayCountsDownToItsOwnDeadline() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        // Wednesday 2026-09-16, 09:00 UTC. Saturday only, base 06:30 + 30m window = 07:00,
        // but Saturday's wake is overridden to 20:00, so its deadline is 20:30.
        cal.set(2026, Calendar.SEPTEMBER, 16, 9, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val next = SmartAlarmScheduler.nextDeadline(
            now = cal,
            weekdays = setOf(Calendar.SATURDAY),
            windowMinutes = 30,
            targetForDay = { dow -> if (dow == Calendar.SATURDAY) 20 * 60 else 6 * 60 + 30 },
        )
        assertNotNull("a reachable Saturday must resolve", next)
        assertEquals(Calendar.SATURDAY, next!!.get(Calendar.DAY_OF_WEEK))
        assertEquals(20, next.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, next.get(Calendar.MINUTE))
    }

    /** Without an override the deadline is the default wake plus the window, which is what the card promises. */
    @Test fun anUntouchedDayUsesTheDefaultWakePlusTheWindow() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.set(2026, Calendar.SEPTEMBER, 16, 9, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val next = SmartAlarmScheduler.nextDeadline(
            now = cal,
            weekdays = emptySet(),
            windowMinutes = 30,
            targetForDay = { 6 * 60 + 30 },
        )
        assertNotNull(next)
        assertEquals(7, next!!.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, next.get(Calendar.MINUTE))
    }
}
