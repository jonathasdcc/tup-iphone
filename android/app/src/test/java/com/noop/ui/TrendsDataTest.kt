package com.noop.ui

import com.noop.analytics.TrendCompare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TrendsDataTest {
    private val today = LocalDate.of(2026, 12, 22)
    private fun days(n: Int, f: (Int) -> Double) = (0 until n).associate { today.minusDays(it.toLong()).toString() to f(it) }

    @Test fun `this week is read against the one before`() {
        val r = trendsRead(mapOf(Figure.HRV to days(14) { if (it < 7) 66.0 else 60.0 }, Figure.RESTING to days(14) { if (it < 7) 60.0 else 55.0 }), today, TrendsPeriod.WEEK)
        assertEquals(listOf(Figure.HRV), r.better.map { it.figure })
        assertEquals(listOf(Figure.RESTING), r.worse.map { it.figure })
        assertEquals(2, r.compared)
        assertNull(r.figures.first { it.figure == Figure.SLEEP }.change)
    }

    @Test fun `the month is read against the whole one before`() {
        val r = trendsRead(mapOf(Figure.RECOVERY to days(60) { if (it < 22) 70.0 else 60.0 }), today, TrendsPeriod.MONTH)
        val c = r.better.single().change!!
        assertEquals(60.0, c.before, 1e-9)
        assertEquals(70.0, c.now, 1e-9)
    }

    @Test fun `steps still being counted are left out`() {
        val r = trendsRead(mapOf(Figure.STEPS to days(14) { if (it == 0) 100.0 else 8_000.0 }), today, TrendsPeriod.WEEK)
        assertEquals(8_000.0, r.figures.first { it.figure == Figure.STEPS }.now!!, 1e-9)
        assertEquals(1, r.same.size)
    }

    @Test fun `records are news only with two weeks behind them`() {
        fun one(n: Int) = recordsOf(mapOf(RecordKind.RESTING to days(n) { if (it == 3) 48.0 else 55.0 }), today).single()
        assertEquals(TrendCompare.Best("2026-12-19", 48.0), one(20).best)
        assertTrue(one(20).thisMonth)
        assertFalse(one(10).thisMonth)
    }

    @Test fun `what helps needs four weeks and a clear difference`() {
        val sleep = days(40) { if (it % 2 == 0) 480.0 + it / 10.0 else 360.0 + it / 10.0 }
        val recovery = days(40) { (if (it % 2 == 0) 75.0 else 55.0) + it % 3 }
        fun run(r: Map<String, Double>) = helpers(r, sleep, emptyMap(), emptyMap(), emptyMap(), emptyList())
        val h = run(recovery).single()
        assertEquals(AutoHabit.MORE_SLEEP, h.auto)
        assertEquals(20.0, h.delta, 1.5)
        assertTrue(run(recovery.entries.take(27).associate { it.key to it.value }).isEmpty())
        assertTrue(run(days(40) { 60.0 + it % 5 }).isEmpty())
    }

    @Test fun `the app version and its notes agree`() {
        assertEquals(AppChangelog.CURRENT_VERSION, com.noop.BuildConfig.VERSION_NAME.substringBefore('-'))
    }
}
