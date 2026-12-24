package com.noop.ui

import com.noop.analytics.Awards
import com.noop.analytics.Awards.Award
import com.noop.train.DoneSet
import com.noop.train.DoneWorkout
import com.noop.train.Exercises
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

class AwardsReadTest {
    private val day = LocalDate.of(2026, 12, 1)

    private fun read(vararg change: AwardItem, training: Boolean = true): AwardsRead {
        val by = change.associateBy { it.award }
        return AwardsRead(Award.entries.map { by[it] ?: AwardItem(it, 0) }, training)
    }

    @Test fun `an earned award keeps its day even when the figures no longer reach it`() {
        val now = listOf(Awards.Progress(Award.REC2, 4, null), Awards.Progress(Award.REC1, 1, day.plusDays(5)), Awards.Progress(Award.SONO1, 1, day))
        val items = withKept(now, mapOf(Award.REC2 to (day to AwardSeen.VISITED), Award.REC1 to (day to AwardSeen.SHOWN)))
        assertEquals(AwardItem(Award.REC2, 10, day, AwardSeen.VISITED), items[0])
        assertEquals(day, items[1].on)
        assertEquals(AwardSeen.NEW, items[2].seen)
    }

    @Test fun `without the training tab there are sixty eight`() {
        assertEquals(76, read().items.size)
        assertEquals(68, read(AwardItem(Award.TRE1, 1, day, AwardSeen.NEW), training = false).items.size)
        assertFalse(read(AwardItem(Award.TRE1, 1, day, AwardSeen.NEW), training = false).unvisited)
    }

    @Test fun `closest are under way and never give a surprise away`() {
        val r = read(AwardItem(Award.REC2, 9), AwardItem(Award.SONO3, 5), AwardItem(Award.COR6, 30), AwardItem(Award.CON1, 6), AwardItem(Award.PAS4, 40), AwardItem(Award.REC1, 1, day))
        assertEquals(listOf(Award.PAS4, Award.REC2, Award.CON1), r.closest.map { it.award })
        assertTrue(read(AwardItem(Award.SUR1, 0)).items.first { it.award == Award.SUR1 }.secret)
        assertTrue(read().closest.isEmpty())
    }

    @Test fun `the next one is the same kind of figure`() {
        assertEquals(Award.CON2, read(AwardItem(Award.CON1, 7, day)).after(Award.CON1)?.award)
        assertEquals(null, read(AwardItem(Award.SUR1, 1, day)).after(Award.SUR1))
    }

    @Test fun `gym workouts carry weight, muscles and the first record`() {
        val file = listOf("src/main/assets/train/exercises.json", "app/src/main/assets/train/exercises.json").map(::File).first { it.isFile }
        val catalog = Exercises.Catalog(Exercises.parse(file.readText()))
        fun w(n: Long, kg: Double) = DoneWorkout("$n", null, "A", 1_780_000_000 + n * 86_400, 1_780_003_600 + n * 86_400, listOf(DoneSet("bench-press", 1, kg, 10, 0, 0, null)))
        val out = gymWorkouts(listOf(w(3, 60.0), w(2, 60.0), w(1, 50.0), DoneWorkout("e", null, "", 1, 2, emptyList())), catalog, ZoneId.of("UTC"))
        assertEquals(listOf(500.0, 600.0, 600.0), out.map { it.kg })
        assertEquals(listOf(false, true, false), out.map { it.record })
        assertTrue(com.noop.train.MuscleGroup.CHEST in out[0].groups)
    }
}
