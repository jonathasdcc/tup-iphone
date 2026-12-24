package com.noop.train

import com.noop.NoopApplication
import org.junit.After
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

/** The catalogue's score and the exercises people make themselves. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NoopApplication::class)
class ScoreTest {
    private val catalog = Exercises.load(RuntimeEnvironment.getApplication())
    private val shoulders = Aim(MuscleGroup.SHOULDERS)
    private val side = Aim(MuscleGroup.SHOULDERS, Aim.Part.SIDE_DELT)
    private val trained = Muscle.entries.associateWith { 10.0 }
    private fun e(id: String) = catalog[id]!!

    @After fun clear() { Exercises.own = emptyList() }

    @Test fun theRulesMakeTen() = assertEquals(10.0, Rule.entries.sumOf { it.most }, 0.0)

    @Test fun everyScoreStaysBetweenZeroAndTen() {
        val aims = MuscleGroup.entries.map { Aim(it) } + Aim.Part.entries.map { Aim(it.group, it) }
        for (aim in aims) for (level in 1..3) for (week in listOf(emptyMap(), trained)) catalog.all.forEach { x ->
            Scoring.score(x, aim, level, week)?.let { s ->
                assertTrue(x.id, s.total in 0.0..10.0)
                s.points.forEach { (r, p) -> assertTrue(x.id, p in 0.0..r.most) }
            }
        }
    }

    @Test fun anExerciseForTheMuscleBeatsOneThatOnlyHelpsIt() {
        val press = Scoring.score(e("ohp"), shoulders, 2, emptyMap())!!
        val bench = Scoring.score(e("bench-press"), shoulders, 2, emptyMap())!!
        assertEquals(10.0, press.total, 0.0)
        assertTrue(bench.total < 8)
        assertNull(Scoring.score(e("leg-extension"), shoulders, 2, emptyMap()))
    }

    @Test fun aPartOfTheShoulderHasItsOwnBest() {
        val list = Scoring.rank(catalog.all, side, Place.GYM, 2, emptyMap()).map { it.first }
        assertEquals(Muscle.SIDE_DELT, list.first().primary.first())
        assertTrue(list.indexOf(e("lateral-raise")) < list.indexOf(e("ohp")))
    }

    @Test fun whatIsMissingThisWeekGoesUp() {
        val fresh = Scoring.score(e("lateral-raise"), side, 1, emptyMap())!!
        val done = Scoring.score(e("lateral-raise"), side, 1, mapOf(Muscle.SIDE_DELT to 6.0))!!
        assertEquals(1.0, fresh.total - done.total, 0.0)
        assertTrue(done.missing.isEmpty())
        // The front of the shoulder does not make up for the side.
        assertEquals(fresh, Scoring.score(e("lateral-raise"), side, 1, mapOf(Muscle.FRONT_DELT to 20.0)))
    }

    @Test fun setsCountFullForTheMainMuscleAndHalfForTheHelpers() {
        val sets = Scoring.setsByMuscle(listOf(e("bench-press") to 4))
        assertEquals(4.0, sets.getValue(Muscle.PECS), 0.0)
        e("bench-press").secondary.forEach { assertEquals(2.0, sets.getValue(it), 0.0) }
    }

    @Test fun theListFitsThePlaceAndTheLevel() {
        for (place in Place.entries) for (level in 1..3) {
            Scoring.rank(catalog.all, shoulders, place, level, emptyMap()).forEach { (x, _) -> assertTrue(x.id, x.doableAt(place) && x.level <= level) }
        }
    }

    @Test fun painSendsExercisesToTheEndWithAWarning() {
        val list = Scoring.rank(catalog.all, shoulders, Place.GYM, 2, emptyMap(), setOf(Pain.SHOULDER))
        val order = list.map { it.second.comfort }
        assertEquals(order.sorted(), order)
        assertEquals(Comfort.BOTHERS, list.first { it.first.id == "ohp" }.second.comfort)
        assertEquals(Comfort.FINE, list.first().second.comfort)
    }

    @Test fun shoulderPainKeepsOverheadPressesOutOfPlans() {
        catalog.picked.filter { it.pattern == "OMBROV" }.forEach { assertFalse(it.id, Pain.SHOULDER.code in it.safeFor) }
    }

    @Test fun anAimSurvivesAsText() {
        (MuscleGroup.entries.map { Aim(it) } + Aim.Part.entries.map { Aim(it.group, it) }).forEach { assertEquals(it, Aim.of(it.text())) }
        assertNull(Aim.of("")); assertNull(Aim.of(null)); assertNull(Aim.of("NOSE"))
    }

    // MARK: The person's own

    private val towel = OwnExercise("own-1", "Toalha | \"lado\"", Muscle.SIDE_DELT, listOf(Muscle.TRAPEZIUS), weighted = false, timed = true)

    @Test fun ownExercisesAndChoicesSurviveBeingStored() {
        val s = TrainSettings(place = Place.BAR, level = 3, pain = setOf(Pain.KNEE), favorites = listOf("ohp"), own = listOf(towel, towel.copy(id = "own-2", gone = true)))
        assertEquals(s, TrainSettings.fromJson(s.toJson()))
        // Choices saved by the version before have none of this.
        assertEquals(TrainSettings(rest = 60), TrainSettings.fromJson("""{"rest":60}"""))
    }

    @Test fun anOwnExerciseIsInTheListAndGetsAScore() {
        Exercises.own = listOf(towel)
        val now = Exercises.catalog!!
        assertTrue(now.all.any { it.id == "own-1" })
        assertEquals(towel.name, Exercises.name("own-1"))
        val ranked = Scoring.rank(now.all, side, Place.FLOOR, 1, emptyMap()).first { it.first.own }
        assertEquals(5.0 + 0.5 + 1 + 1, ranked.second.total, 0.0)
    }

    @Test fun aDeletedOneLeavesTheListButKeepsItsHistory() {
        Exercises.own = listOf(towel.copy(gone = true))
        val now = Exercises.catalog!!
        assertFalse(now.all.any { it.own })
        assertNotNull(now["own-1"])
        Exercises.own = emptyList()
        assertNull(Exercises.catalog!!["own-1"])
        assertEquals(708, Exercises.catalog!!.all.size)
    }
}
