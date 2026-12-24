package com.noop.analytics

import com.noop.analytics.TrendCompare.Standing
import com.noop.analytics.TrendCompare.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrendCompareTest {
    private val hrv = TrendCompare.Rule(true, 2.0)
    private val resting = TrendCompare.Rule(false, 1.0)

    @Test fun `up is better for one figure and worse for another`() {
        assertEquals(Verdict.BETTER, TrendCompare.change(60.0, 65.0, hrv).verdict)
        assertEquals(Verdict.WORSE, TrendCompare.change(55.0, 58.0, resting).verdict)
        assertEquals(Verdict.BETTER, TrendCompare.change(58.0, 55.0, resting).verdict)
    }

    @Test fun `a small change is the same`() =
        assertEquals(Verdict.SAME, TrendCompare.change(60.0, 61.9, hrv).verdict)

    @Test fun `too few days are not compared`() {
        assertNull(TrendCompare.compare(listOf(60.0, 61.0), listOf(70.0, 70.0, 70.0), hrv))
        assertEquals(10.0, TrendCompare.compare(listOf(60.0, 60.0, 60.0), listOf(70.0, 70.0, 70.0), hrv)!!.delta, 1e-9)
    }

    @Test fun `the usual range leaves odd days out`() {
        assertNull(TrendCompare.usual(List(6) { 60.0 }))
        val u = TrendCompare.usual((1..11).map { it.toDouble() })!!
        assertEquals(3.0, u.low, 1e-9)
        assertEquals(9.0, u.high, 1e-9)
        assertEquals(1f / 3, u.position(3.0), 1e-4f)
        assertEquals(2f / 3, u.position(9.0), 1e-4f)
        assertEquals(1f, u.position(99.0), 0f)
    }

    @Test fun `standing depends on which side is good`() {
        val u = TrendCompare.Usual(50.0, 60.0, 40.0, 70.0)
        assertEquals(Standing.NORMAL, TrendCompare.standing(60.0, u, true))
        assertEquals(Standing.GREAT, TrendCompare.standing(61.0, u, true))
        assertEquals(Standing.LOW, TrendCompare.standing(49.0, u, true))
        assertEquals(Standing.HIGH, TrendCompare.standing(61.0, u, false))
        assertEquals(Standing.GREAT, TrendCompare.standing(49.0, u, false))
    }

    @Test fun `a tie keeps the first record`() {
        val days = mapOf("2026-12-03" to 90.0, "2026-12-01" to 90.0, "2026-12-02" to 50.0)
        assertEquals("2026-12-01", TrendCompare.best(days, true)!!.day)
        assertEquals("2026-12-02", TrendCompare.best(days, false)!!.day)
        assertNull(TrendCompare.best(emptyMap(), true))
    }
}
