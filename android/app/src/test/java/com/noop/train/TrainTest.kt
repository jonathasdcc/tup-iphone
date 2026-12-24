package com.noop.train

import com.noop.NoopApplication
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The strength workout's rules, without a screen or a strap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NoopApplication::class)
class TrainTest {
    private val catalog = Exercises.load(RuntimeEnvironment.getApplication())
    private val bench = "bench-press"

    private fun session(vararg sets: Int) = Session(
        "s", "p", "Push", 1_000_000L, sets.map { LiveItem(bench, it, 8, 12, 90, false, 40.0, 10) },
    )

    // MARK: Catalog

    @Test fun everyExerciseHasANameStepsAndAPicture() {
        val assets = RuntimeEnvironment.getApplication().assets
        val pictures = assets.list("train/img")!!.toSet()
        assertTrue(catalog.all.size > 700)
        catalog.all.forEach { e ->
            assertTrue(e.id, e.name.isNotBlank() && e.steps.isNotEmpty())
            listOf(false, true).forEach { assertTrue(e.id, e.asset(it).substringAfterLast('/') in pictures) }
        }
        assertTrue(catalog.all.count { it.groups.isEmpty() } <= 1)
    }

    @Test fun everyLadderStepExists() = Ladder.entries.forEach { l -> l.steps.forEach { assertNotNull(it, catalog[it]) } }

    // MARK: Questions

    @Test fun everyAnswerMakesAWorkoutThatFits() {
        for (goal in Goal.entries) for (place in PlanMaker.places(goal)) for (level in 1..3) for (days in 2..6) for (minutes in listOf(30, 45, 60, 75)) {
            for (pain in listOf(emptyList(), listOf(Pain.KNEE), Pain.entries.toList())) for (focus in listOf(emptyList(), listOf(Focus.CHEST, Focus.LEGS))) {
                val a = Answers(goal, place, level, level, level, (0 until days).toList(), minutes, focus, pain)
                assertTrue(PlanMaker.complete(a))
                val made = PlanMaker.make(catalog.picked, a)
                assertEquals(days, made.days.size)
                assertEquals(days, made.days.map { it.weekday }.distinct().size)
                assertEquals(days, made.days.map { "${it.title} ${it.suffix}" }.distinct().size)
                made.days.forEach { d ->
                    assertTrue("$a", d.items.size >= if (pain.size == 3) 1 else 3)
                    assertEquals(d.items.size, d.items.map { it.item.exercise }.distinct().size)
                    if (minutes < 75) assertTrue("$a ${d.minutes}", d.minutes <= minutes + 5)
                    d.items.forEach { m ->
                        val e = catalog[m.item.exercise]!!
                        assertTrue(place.code in e.places)
                        assertTrue(pain.all { it.code in e.safeFor })
                    }
                }
            }
        }
    }

    @Test fun theChosenDaysAreTheOnesTrained() {
        val a = Answers(Goal.MUSCLE, Place.GYM, 2, weekdays = listOf(5, 1, 3), minutes = 60)
        val made = PlanMaker.make(catalog.picked, a)
        assertEquals(listOf(1, 3, 5), made.days.map { it.weekday })
        assertFalse(made.needsGap)
        assertTrue(PlanMaker.make(catalog.picked, a.copy(weekdays = listOf(0, 6))).needsGap)
        assertFalse(PlanMaker.complete(a.copy(weekdays = listOf(1))))
    }

    @Test fun swappingGivesAnotherExerciseInTheSameSlot() {
        val a = Answers(Goal.MUSCLE, Place.GYM, 2, weekdays = listOf(0, 1, 3, 4), minutes = 60)
        val first = PlanMaker.make(catalog.picked, a).days[0].items.first { it.options > 1 }
        val swapped = PlanMaker.make(catalog.picked, a, mapOf(first.slot to 1)).days[0].items.first { it.slot == first.slot }
        assertTrue(first.item.exercise != swapped.item.exercise)
    }

    // MARK: Running

    @Test fun aTapEndsTheSetAndStartsTheRest() {
        val s = session(2).setDone(1_040_000L)
        assertEquals(Phase.REST, s.phase)
        assertEquals(90_000L, s.restLeftMs(1_040_000L))
        assertEquals(LiveSet(0, 40.0, 10, 1_000_000L, 1_040_000L, assumed = true), s.done.single())
        assertFalse(s.acceptsTap(1_042_000L))
        assertTrue(s.acceptsTap(1_046_000L))
        val next = s.startSet(s.restEnd)
        assertEquals(Phase.SET, next.phase)
        assertEquals(1_130_000L, next.phaseStart)
        assertEquals(Phase.COMPLETE, next.setDone(1_170_000L).phase)
    }

    @Test fun aSetDoneDuringTheRestCounts() {
        val s = session(3).setDone(1_040_000L).setDone(1_100_000L)
        assertEquals(2, s.setsDone)
        assertEquals(1_100_000L, s.done[1].start)
    }

    @Test fun theNextExerciseComesAfterTheLastSet() {
        val s = session(1, 2).setDone(1_040_000L)
        assertEquals(1, s.current)
        // One that was skipped comes back at the end.
        val skipped = session(1, 1).goTo(1, 1_001_000L).setDone(1_040_000L)
        assertEquals(0, skipped.current)
    }

    @Test fun undoGoesBackToTheSameSet() {
        val s = session(1, 1)
        val back = s.setDone(1_040_000L).undo(1_050_000L)
        assertEquals(s, back)
    }

    @Test fun theStrapsCountGivesWayToThePerson() {
        val s = session(3).setDone(1_040_000L)
        assertEquals(12, s.counted(0, 12).done[0].reps)
        assertFalse(s.correctLast(reps = 9).done[0].assumed)
        assertEquals(42.5, s.correctLast(weight = 42.5).item!!.weight, 0.0)
        assertTrue(s.correctLast(weight = 42.5).done[0].assumed)
    }

    @Test fun setsCanBeAddedAndRemoved() {
        val s = session(1).setDone(1_040_000L)
        assertEquals(Phase.SET, s.changeSets(0, 1, 1_050_000L).phase)
        assertEquals(1, s.changeSets(0, -1, 1_050_000L).items[0].sets)
        val more = session(2).setDone(1_040_000L).changeSets(0, -1, 1_041_000L)
        assertEquals(Phase.COMPLETE, more.phase)
    }

    @Test fun aRunningWorkoutSurvivesBeingSaved() {
        val s = session(3, 2).setDone(1_040_000L).counted(0, 11).startSet(1_100_000L).setWeight(52.5)
        assertEquals(s, Session.fromJson(s.toJson()))
        assertNull(Session.fromJson("{broken"))
    }

    @Test fun shorteningTheRestPastItsEndStartsTheSet() {
        val s = session(2).setDone(1_040_000L)
        assertEquals(Phase.SET, s.addRest(-15, 1_120_000L).phase)
        assertEquals(105, s.addRest(15, 1_041_000L).restTotal)
    }

    @Test fun whatIsSavedKeepsOrderAndRest() {
        val s = session(2).setDone(1_040_000L).startSet(1_130_000L).setDone(1_160_000L)
        val w = TrainHub.finishedWorkout(s, 1_170_000L)
        assertEquals(listOf(1, 2), w.sets.map { it.index })
        assertEquals(listOf<Int?>(90, null), w.sets.map { it.rest })
        assertEquals("Strength", TrainHub.sportOf(w, catalog))
    }

    // MARK: Days and sums

    private fun done(day: LocalDate, vararg reps: Int, weight: Double = 40.0, plan: String? = null): DoneWorkout {
        val at = day.atTime(18, 0).atZone(ZoneId.systemDefault()).toEpochSecond()
        return DoneWorkout("$day", plan, "Push", at, at + 3_000, reps.mapIndexed { i, r -> DoneSet(bench, i + 1, weight, r, at + i * 100, at + i * 100 + 40, 60) })
    }

    @Test fun oneMarkedDayWinsOverTheWeek() {
        val monday = LocalDate.of(2026, 12, 21)
        val s = TrainSettings(week = List(7) { if (it == 0) DayMark.Workout("p") else DayMark.Rest }, dates = mapOf(monday to DayMark.Rest), ladders = mapOf("push" to 2))
        assertEquals(DayMark.Rest, s.mark(monday))
        assertEquals(DayMark.Workout("p"), s.mark(monday.plusDays(7)))
        assertEquals(s, TrainSettings.fromJson(s.toJson()))
        assertEquals(TrainSettings(), TrainSettings.fromJson("nonsense"))
        // The workout was deleted: the day is still for training.
        assertEquals(DayMark.Train, TrainData(settings = s).mark(monday.plusDays(7)))
    }

    @Test fun theWorkoutDoneLongestAgoComesNext() {
        val today = LocalDate.of(2026, 12, 23)
        val plans = listOf("a", "b", "c").map { Plan(it, it, emptyList()) }
        assertEquals("c", TrainData(plans, listOf(done(today, 8, plan = "a"), done(today.minusDays(2), 8, plan = "b"))).nextPlan()?.id)
        assertEquals("b", TrainData(plans, listOf(done(today, 8, plan = "c"), done(today.minusDays(1), 8, plan = "a"), done(today.minusDays(2), 8, plan = "b"))).nextPlan()?.id)
    }

    @Test fun secondaryMusclesCountHalf() {
        val e = catalog[bench]!!
        val sets = TrainMath.credit(listOf(e to 4))
        assertEquals(4.0, sets.getValue(MuscleGroup.CHEST).total, 0.0)
        assertEquals(2.0, sets.getValue(MuscleGroup.TRICEPS).total, 0.0)
    }

    @Test fun theWeightGoesUpOnlyWhenEverySetIsFull() {
        val e = catalog[bench]!!
        val item = PlanItem(bench, 3, 8, 12, 90)
        val day = LocalDate.of(2026, 12, 21)
        assertEquals(42.5, TrainMath.suggest(listOf(done(day, 12, 12, 12)), e, item, 2.5).weight, 0.0)
        assertEquals(40.0, TrainMath.suggest(listOf(done(day, 12, 12, 11)), e, item, 2.5).weight, 0.0)
        assertEquals(40.0, TrainMath.suggest(listOf(done(day, 12, 12)), e, item, 2.5).weight, 0.0)
        assertNull(TrainMath.suggest(emptyList(), e, item, 2.5).last)
    }

    @Test fun recordsNeedSomethingToBeat() {
        val day = LocalDate.of(2026, 12, 21)
        val heavier = done(day.plusDays(1), 5, weight = 50.0)
        assertTrue(TrainMath.records(emptyList(), heavier.sets, catalog).isEmpty())
        assertEquals(listOf(NewRecord(bench, RecordKind.WEIGHT, 50.0)), TrainMath.records(listOf(done(day, 10)), heavier.sets, catalog))
        assertTrue(TrainMath.records(listOf(done(day, 10)), done(day.plusDays(1), 12).sets, catalog).isEmpty())
    }

    @Test fun aWeekStartsOnMonday() {
        val sunday = LocalDate.of(2026, 12, 20)
        val all = listOf(done(sunday.plusDays(1), 8), done(sunday, 8))
        assertEquals(1, TrainMath.inWeek(all, sunday.plusDays(3)).size)
        assertEquals(sunday, TrainMath.inWeek(all, sunday).single().day())
    }

    // MARK: Movement

    /** [reps] arm movements of [each] seconds with stillness and a walk around them. */
    private fun arm(reps: Int, each: Double, seed: Int = 1): FloatArray {
        val r = Random(seed)
        val fs = MotionReader.RATE
        val before = 4 * fs; val moving = (reps * each * fs).toInt(); val after = 2 * fs
        val out = FloatArray((before + moving + after) * MotionReader.CHANNELS)
        for (i in 0 until before + moving + after) {
            val t = (i - before) / fs.toDouble()
            val on = i in before until before + moving
            val angle = if (on) 0.9 * (1 - kotlin.math.cos(2 * PI * t / each)) / 2 else 0.0
            val turn = if (on) 0.9 * PI / each * sin(2 * PI * t / each) * 57.3 else 0.0
            val v = doubleArrayOf(sin(angle), 0.1, kotlin.math.cos(angle), turn, 0.0, turn * 0.2)
            for (c in v.indices) out[i * 6 + c] = (v[c] + r.nextDouble(-1.0, 1.0) * if (c < 3) 0.03 else 4.0).toFloat()
        }
        return out
    }

    @Test fun repetitionsAreCounted() {
        for (reps in listOf(5, 8, 10, 12, 15)) for (each in listOf(1.8, 2.5, 4.0)) {
            val got = RepCounter.count(arm(reps, each))
            assertNotNull("$reps x $each", got)
            assertTrue("$reps x $each: ${got!!.reps}", got.reps in reps - 1..reps + 1)
        }
    }

    @Test fun stillnessIsNotCounted() = assertNull(RepCounter.count(arm(0, 2.0)))

    @Test fun movementPacketsAreRead() {
        val frame = ByteArray(1928)
        val b = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
        frame[0] = 0xAA.toByte(); b.putShort(1, 1924); frame[4] = 43; b.putInt(15, 1_766_000_000)
        for (i in 0 until 100) { b.putShort(489 + i * 2, 4096); b.putShort(692 + i * 2, (-16384).toShort()) }
        val s = MotionReader.read(frame)!!
        assertEquals(1_766_000_000L, s.second)
        assertEquals(25, s.size)
        assertEquals(1f, s.values[2], 1e-4f)
        assertEquals(-1000f, s.values[3], 1e-2f)
        b.putShort(1, 1928)
        assertNull(MotionReader.read(frame))
    }

    @Test fun lostSecondsStayInTheirPlace() {
        val buffer = MotionBuffer()
        listOf(10L, 11L, 12L, 14L, 15L).forEach { buffer.add(MotionSecond(it, FloatArray(150)), it * 1000) }
        assertEquals(6 * 150, buffer.since(0)!!.size)
        assertNull(buffer.since(13_000))
        val holes = MotionBuffer()
        listOf(10L, 14L, 18L, 22L).forEach { holes.add(MotionSecond(it, FloatArray(150)), it * 1000) }
        assertNull(holes.since(0))
    }
}
