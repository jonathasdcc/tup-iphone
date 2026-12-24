package com.noop.analytics

import com.noop.analytics.Awards.Award
import com.noop.analytics.Awards.Day
import com.noop.analytics.Awards.Facts
import com.noop.analytics.Awards.Workout
import com.noop.train.MuscleGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

class AwardsTest {
    private val sp = ZoneId.of("America/Sao_Paulo")
    private val today = LocalDate.of(2026, 12, 23)
    private fun back(n: Int) = today.minusDays(n.toLong())

    /** One day for each of the last [n], oldest first; the block gets how many days ago it was. */
    private fun last(n: Int, make: (Int, Day) -> Day) = (n - 1 downTo 0).map { make(it, Day(back(it))) }
    private fun of(a: Award, f: Facts) = Awards.all(f).first { it.award == a }
    private fun of(a: Award, days: List<Day>) = of(a, Facts(today, days, zone = sp))

    private fun check(a: Award, days: List<Day>, value: Int, on: LocalDate?) = of(a, days).let {
        assertEquals("$a value", value, it.value); assertEquals("$a day", on, it.on)
    }

    @Test fun `seventy six awards each with its picture`() {
        assertEquals(76, Award.entries.size)
        val dir = listOf(File("src/main/assets/awards"), File("app/src/main/assets/awards")).first { it.isDirectory }
        for (a in Award.entries) {
            assertTrue("${a.key}.webp", File(dir, "${a.key}.webp").isFile)
            if (a.family != Awards.Family.SURPRISE) assertTrue("${a.key}-off.webp", File(dir, "${a.key}-off.webp").isFile)
        }
        assertTrue(File(dir, "mystery.webp").isFile)
    }

    @Test fun `nobody starts with an award`() {
        for (p in Awards.all(Facts(today))) { assertEquals("${p.award}", 0, p.value); assertNull("${p.award}", p.on) }
        for (p in Awards.all(Facts(today, listOf(Day(today))))) assertNull("${p.award}", p.on)
    }

    @Test fun `days add up and keep the day they were reached`() {
        val d = last(12) { i, d -> d.copy(recovery = if (i % 2 == 0) 80.0 else 50.0) }
        check(Award.REC1, d, 1, back(10))
        check(Award.REC2, d, 6, null)
        check(Award.CON1, last(20) { i, d -> d.copy(worn = i % 2 == 0) }, 7, back(6))
    }

    @Test fun `a row breaks on a miss but not on a day that has not ended`() {
        check(Award.REC5, last(5) { i, d -> d.copy(recovery = if (i == 2) 40.0 else 70.0) }, 2, null)
        check(Award.REC5, last(3) { i, d -> d.copy(recovery = if (i == 0) null else 70.0) }, 2, null)
        check(Award.REC5, last(4) { i, d -> d.copy(recovery = if (i < 2) null else 70.0) }, 0, null)
        check(Award.REC5, last(9) { i, d -> d.copy(recovery = if (i < 5) 40.0 else 70.0) }, 3, back(6))
    }

    @Test fun `recovery goes by the figure on screen`() {
        check(Award.REC1, listOf(Day(today, recovery = 66.6)), 1, today)
        check(Award.REC1, listOf(Day(today, recovery = 66.4)), 0, null)
        check(Award.REC7, listOf(Day(back(1), recovery = 82.0), Day(today, recovery = 70.0)), 82, null)
        check(Award.REC8, listOf(Day(back(2), recovery = 20.0), Day(back(1), recovery = 50.0), Day(today, recovery = 70.0)), 1, today)
        check(Award.REC8, listOf(Day(back(3), recovery = 20.0), Day(today, recovery = 70.0)), 0, null)
    }

    @Test fun `a full night is the person's own need`() {
        check(Award.SONO2, listOf(Day(today, sleepMin = 450.0, needMin = 440.0)), 1, today)
        check(Award.SONO2, listOf(Day(today, sleepMin = 450.0)), 0, null)
        check(Award.SONO8, listOf(Day(today, deepMin = 74.0)), 74, null)
    }

    @Test fun `almost the same bedtime`() {
        check(Award.SONO7, last(7) { i, d -> d.copy(bedMin = 660 + if (i % 2 == 0) 25 else 0) }, 7, today)
        check(Award.SONO7, last(7) { i, d -> d.copy(bedMin = if (i == 3) 760 else 660) }, 3, null)
        check(Award.SONO7, last(8) { i, d -> d.copy(bedMin = if (i == 2) null else 660) }, 2, null)
    }

    @Test fun `heart awards need a usual, a whole month or thirty nights`() {
        check(Award.COR2, listOf(Day(today, resting = 50.0)), 0, null)
        check(Award.COR2, listOf(Day(today, resting = 50.0, restingUsual = 52.0)), 1, today)
        val months = (0L until 53).map { today.minusDays(it) }.map { Day(it, resting = if (it.monthValue == 11) 55.0 else 52.0, hrv = if (it.monthValue == 11) 60.0 else 64.0) }
        check(Award.COR3, months, 0, null)   // December is not over
        val later = LocalDate.of(2027, 1, 2)
        assertEquals(LocalDate.of(2026, 12, 31), of(Award.COR3, Facts(later, months)).on)
        assertEquals(LocalDate.of(2026, 12, 31), of(Award.COR5, Facts(later, months)).on)
        check(Award.COR6, last(30) { i, d -> d.copy(resting = 60.0 - (30 - i) * 0.1) }, 30, null)
        check(Award.COR6, last(32) { i, d -> d.copy(resting = if (i == 0) 49.0 else 52.0) }, 30, today)
    }

    @Test fun `steps by day, in a row and in distance`() {
        check(Award.PAS1, listOf(Day(today, steps = 8_900)), 8_900, null)
        check(Award.PAS3, last(7) { _, d -> d.copy(steps = 8_000) }, 7, today)
        // 1.70 m gives 0.7055 m a step: 42 km is 59,533 steps.
        check(Award.PAS4, last(6) { _, d -> d.copy(steps = 10_000) }, 42, today)
        check(Award.PAS4, last(5) { _, d -> d.copy(steps = 10_000) }, 35, null)
        check(Award.PAS6, last(200) { _, d -> d.copy(steps = 12_000) }, 1_000_000, back(116))
    }

    @Test fun `effort on target waits for the end of the day and rewards a light red day`() {
        val on = Day(back(1), recovery = 70.0, effort = 15.0, aim = 14.0..18.0)
        check(Award.ESF3, listOf(on), 1, back(1))
        check(Award.ESF3, listOf(on.copy(day = today)), 0, null)
        check(Award.ESF3, listOf(on.copy(effort = 19.0)), 0, null)
        check(Award.ESF8, listOf(Day(back(1), recovery = 20.0, effort = 6.0)), 1, back(1))
        check(Award.ESF8, listOf(Day(back(1), recovery = 20.0, effort = 12.0)), 0, null)
        check(Award.ESF8, listOf(Day(back(1), recovery = 20.0)), 0, null)
    }

    @Test fun `strong minutes over seven days and weeks in a row`() {
        check(Award.ESF5, last(10) { _, d -> d.copy(strong = 20) }, 140, null)
        check(Award.ESF5, last(10) { i, d -> d.copy(strong = if (i >= 7) 60 else 0) }, 150, back(7))
        // today is a Wednesday, so four whole weeks end on Sunday the 20th.
        check(Award.ESF6, last(31) { _, d -> d.copy(strong = 22) }, 4, LocalDate.of(2026, 12, 20))
        check(Award.ESF6, last(17) { _, d -> d.copy(strong = 22) }, 2, null)
    }

    @Test fun `training counts gym workouts only`() {
        fun w(back: Int, gym: Boolean = true, kg: Double = 2_000.0, hour: Int = 18, groups: Set<MuscleGroup> = emptySet(), record: Boolean = false) = Workout(back(back), hour, gym, kg, record, groups)
        fun f(vararg w: Workout) = Facts(today, workouts = w.toList(), zone = sp)
        assertNull(of(Award.TRE1, f(w(1, gym = false))).on)
        assertEquals(back(1), of(Award.TRE1, f(w(1))).on)
        assertEquals(back(1), of(Award.TRE4, f(w(3), w(2), w(1))).on)
        assertEquals(4_000, of(Award.TRE4, f(w(3), w(2))).value)
        assertEquals(back(1), of(Award.TRE6, f(w(2), w(1, record = true))).on)
        val half = MuscleGroup.WITH_GOAL.take(5).toSet(); val rest = MuscleGroup.WITH_GOAL.drop(5).toSet()
        assertEquals(back(1), of(Award.TRE7, f(w(6, groups = half), w(1, groups = rest))).on)
        assertEquals(5, of(Award.TRE7, f(w(8, groups = half), w(1, groups = rest))).value)
        assertNull(of(Award.TRE7, f(w(8, groups = half), w(1, groups = rest))).on)
        assertEquals(LocalDate.of(2026, 12, 20), of(Award.TRE8, f(*(0..30).map { w(it) }.toTypedArray())).on)
    }

    @Test fun `answers and nights`() {
        val none = mapOf(0 to false, 1 to false, 2 to false, 3 to true)
        check(Award.HAB3, last(7) { _, d -> d.copy(answers = none) }, 7, today)
        check(Award.HAB6, last(7) { _, d -> d.copy(answers = none) }, 0, null)
        check(Award.HAB3, last(7) { i, d -> if (i == 3) d else d.copy(answers = none) }, 3, null)
        check(Award.CON12, last(23) { _, d -> d.copy(ownNight = true) }, 23, null)
        check(Award.CON12, last(23) { i, d -> d.copy(ownNight = i != 5) }, 0, null)
        check(Award.CON12, last(23 + 30) { _, d -> d.copy(ownNight = true) }, 30, LocalDate.of(2026, 11, 30))
    }

    @Test fun `surprises`() {
        val good = Day(back(1), recovery = 75.0, sleepMin = 480.0, effort = 15.0, aim = 14.0..18.0)
        check(Award.SUR1, listOf(good), 1, back(1))
        val sunday = LocalDate.of(2026, 12, 20)
        check(Award.SUR3, listOf(Day(sunday, sleepMin = 500.0, effort = 5.0)), 1, sunday)
        assertNull(of(Award.SUR3, Facts(today, listOf(Day(sunday, sleepMin = 500.0, effort = 5.0)), listOf(Workout(sunday, 10, false)))).on)
        check(Award.SUR6, listOf(Day(LocalDate.of(2026, 11, 13), recovery = 80.0)), 1, LocalDate.of(2026, 11, 13))
        check(Award.SUR6, listOf(Day(LocalDate.of(2026, 12, 13), recovery = 80.0)), 0, null)
        assertEquals(today, of(Award.SUR7, Facts(today, listOf(Day(today, sleepMin = 480.0)), listOf(Workout(today, 7, false)))).on)
        assertNull(of(Award.SUR7, Facts(today, listOf(Day(today, sleepMin = 480.0)), listOf(Workout(today, 8, false)))).on)
        check(Award.SUR8, listOf(Day(back(1), steps = 8_558)), 1, back(1))
        check(Award.SUR8, listOf(Day(today, steps = 8_558)), 0, null)
        assertFalse(Awards.mirrored(858)); assertFalse(Awards.mirrored(8_559)); assertTrue(Awards.mirrored(12_321))
        assertEquals(today, of(Award.SUR4, Facts(today, yearsYounger = mapOf(back(1) to 0.9, today to 1.0))).on)
    }

    /** Known full moons (UTC): 2026-01-03 10:03, 2026-03-03 11:38, 2026-12-24 01:28. */
    @Test fun `full moon nights in local time`() {
        val utc = ZoneId.of("UTC")
        assertTrue(Awards.fullMoonNight(LocalDate.of(2026, 1, 3), utc))
        assertFalse(Awards.fullMoonNight(LocalDate.of(2026, 1, 4), utc))
        assertTrue(Awards.fullMoonNight(LocalDate.of(2026, 3, 3), utc))
        assertTrue(Awards.fullMoonNight(LocalDate.of(2026, 12, 24), sp))
        assertFalse(Awards.fullMoonNight(LocalDate.of(2026, 12, 23), sp))
        val nights = (0L until 365).count { Awards.fullMoonNight(LocalDate.of(2027, 1, 1).plusDays(it), sp) }
        assertTrue("$nights", nights in 12..13)
    }
}
