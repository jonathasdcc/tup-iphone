package com.noop.analytics

import com.noop.data.GravitySample
import com.noop.data.HrBucket
import com.noop.data.SleepSession
import com.noop.data.WorkoutRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayMetricsTest {
    private val day = 1_700_006_400L   // a midnight on the minute grid
    private val zones = HrZones.zones(maxHR = 190.0)

    private fun hr(from: Long, minutes: Int, bpm: Double) = List(minutes) { HrBucket(from + it * 60L, bpm, bpm, bpm) }

    /** One reading a second; [swing] is how far the wrist moves between readings. */
    private fun gravity(from: Long, minutes: Int, swing: Double) =
        List(minutes * 60) { GravitySample("w", from + it, if (it % 2 == 0) 0.0 else swing, 0.0, 1.0) }

    @Test fun `vigorous minutes count twice`() {
        val s = DayMetrics.strong(hr(day, 10, 80.0) + hr(day, 45, 125.0) + hr(day, 25, 165.0), zones)
        assertEquals(DayMetrics.Strong(45, 25), s)
        assertEquals(95, s.points)
    }

    @Test fun `each minute lands in its zone and rest in none`() {
        val z = DayMetrics.zoneMinutes(hr(day, 10, 80.0) + hr(day, 5, 100.0) + hr(day, 45, 125.0) + hr(day, 7, 140.0) + hr(day, 25, 165.0) + hr(day, 2, 185.0), zones)
        assertEquals(listOf(5, 45, 7, 25, 2), z)
        assertEquals(DayMetrics.Strong(52, 27), DayMetrics.strong(z))
    }

    @Test fun `load waits for two weeks and reads the last one against the month`() {
        assertNull(DayMetrics.load(List(15) { null } + List(13) { 50.0 }))
        assertNull(DayMetrics.load(List(21) { 50.0 } + List(7) { if (it < 3) 50.0 else null }))
        val same = DayMetrics.load(List(28) { 50.0 })!!
        assertEquals(100, same.pct); assertEquals(0, same.level)
        assertEquals(1, DayMetrics.load(List(21) { 30.0 } + List(7) { 80.0 })!!.level)
        assertEquals(-1, DayMetrics.load(List(21) { 60.0 } + List(7) { 20.0 })!!.level)
    }

    @Test fun `the day splits into still, light and active`() {
        val at = day + 9 * 3_600L
        val s = DayMetrics.still(gravity(at, 60, 0.0) + gravity(at + 3_600, 30, 0.6), emptyList(), emptyList(), day, day + 86_400L)!!
        assertEquals(60.0, s.still.toDouble(), 1.0)
        assertEquals(30.0, s.active.toDouble(), 1.0)
        assertEquals(9, s.firstHour)
        assertEquals(1, s.periods.size)
        assertEquals(60.0, s.longest!!.minutes.toDouble(), 1.0)
        assertEquals(2, s.knownHours)
        assertEquals(1, s.movingHours)
    }

    @Test fun `sleep and a strap off the wrist are not sitting still`() {
        val at = day + 6 * 3_600L
        val g = gravity(at, 180, 0.0)
        val s = DayMetrics.still(g, hr(at + 3_600, 60, 60.0), listOf(at..at + 1_800), day, day + 86_400L)!!
        assertTrue("${s.still}", s.still in 60..71)
        assertNull(DayMetrics.still(g, emptyList(), listOf(at..at + 20_000), day, day + 86_400L))
        assertNull(DayMetrics.still(emptyList(), emptyList(), emptyList(), day, day + 86_400L))
    }

    @Test fun `the night is read against the quiet day before it`() {
        val start = day + 23 * 3_600L
        val end = start + 8 * 3_600L
        val low = start + 4 * 3_600L
        val heart = hr(day + 9 * 3_600L, 600, 72.0) + hr(day + 19 * 3_600L, 60, 160.0) +
            hr(start, 240, 58.0) + hr(low, 10, 50.0) + hr(low + 600, 230, 58.0)
        val n = DayMetrics.night(heart, start, end, listOf(start..end), zones)!!
        assertEquals(72.0, n.awakeBpm, 0.01)
        assertEquals(50.0, n.lowBpm, 0.01)
        assertEquals(low + 300, n.lowSec)
        assertEquals((72 - n.asleepBpm) / 72 * 100, n.dropPct, 0.01)
        assertNull(DayMetrics.night(hr(start, 480, 58.0), start, end, listOf(start..end), zones))
    }

    private fun ordinary(effort: List<HrBucket> = emptyList(), nowHour: Int = 23): DayMetrics.Energy.Day {
        val sleep = DayMetrics.Energy.Sleep(day - 3_600, day + 7 * 3_600L, 66.0, 80.0)
        val busy = effort.map { it.bucket }.toSet()
        val heart = hr(day - 86_400, 1_380, 62.0) + hr(day - 3_600, 480, 55.0) + hr(day + 7 * 3_600L, (nowHour - 7) * 60, 70.0).filter { it.bucket !in busy } + effort
        return DayMetrics.Energy.run(day - 86_400, day + nowHour * 3_600L, listOf(day - 86_400, day), listOf(sleep), emptyList(), heart, 55.0, 190.0)[1]!!
    }

    @Test fun `a night fills the energy and the day spends it`() {
        val d = ordinary()
        assertEquals(66 * 0.6 + 80 * 0.4, d.wake!!, 1.0)
        assertTrue("${d.now}", d.now in 40.0..52.0)
        assertTrue(d.flow.sleep > 0 && d.flow.effort == 0.0)
        assertNull(d.late)
        val hard = ordinary(hr(day + 18 * 3_600L, 45, 150.0))
        assertTrue("${d.now - hard.now}", d.now - hard.now in 12.0..26.0)
        assertTrue(hard.now in 20.0..40.0)
    }

    @Test fun `the forecast goes on spending until 23h`() {
        val d = ordinary(nowHour = 15)
        assertEquals(d.now - 8 * 1.6, d.late!!, 0.05)
    }

    @Test fun `what filled and spent adds up`() {
        for (h in 9..23) for (e in listOf(0, 20, 45, 90)) {
            val d = ordinary(if (h > 12) hr(day + 11 * 3_600L, e, 155.0) else emptyList(), h)
            val f = d.flow
            assertEquals(f.end, f.start + f.sleep - f.routine - f.effort - f.tension + f.pause, 0.01)
            val w = DayMetrics.Energy.whole(f)
            assertEquals(7, w.size)
            assertEquals(w.last(), w.dropLast(1).sum())
            assertTrue(d.low >= 0 && d.high <= 100)
        }
    }

    @Test fun `tension is a quiet body with a fast heart`() {
        val heart = hr(day - 86_400, 1_440, 60.0) + hr(day, 600, 60.0) + hr(day + 36_000, 60, 85.0)
        val d = DayMetrics.Energy.run(day - 86_400, day + 39_600, listOf(day - 86_400, day), listOf(DayMetrics.Energy.Sleep(day - 3_600, day + 7 * 3_600L, 70.0, 70.0)), emptyList(), heart, 55.0, 190.0)[1]!!
        assertEquals(3.0, d.flow.tension, 0.2)
    }

    @Test fun `the longest sleep is the night and the rest are naps`() {
        val night = SleepSession("w", day - 3_600, day + 25_000)
        val nap = SleepSession("w", day + 50_000, day + 53_000)
        val (main, naps) = DayMetrics.mainAndNaps(listOf(nap, night), day, day + 86_400)
        assertEquals(night, main)
        assertEquals(listOf(nap), naps)
        assertNull(DayMetrics.mainAndNaps(listOf(nap), day, day + 86_400).first)
    }

    @Test fun `only strength work counts as strength`() {
        val rows = listOf(WorkoutRow("w", day, day + 3_600, "Weightlifting", "t"), WorkoutRow("w", day, day + 3_600, "Running", "t"))
        assertEquals(15.0, DayMetrics.strengthPerWeek(rows, day, 28), 0.01)
        assertNotNull(rows)
    }
}
