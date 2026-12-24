package com.noop.ui

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.analytics.ManualWorkoutRescore
import com.noop.data.SleepSession
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import com.noop.data.WorkoutRow
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Editing, removing and undoing what a day holds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class DayEditTest {
    private val id = "my-whoop"
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, WhoopDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val repo = WhoopRepository(db.whoopDao())
    private val day = LocalDate.of(2026, 6, 1).atStartOfDay(ZoneOffset.UTC).toEpochSecond()
    private fun at(h: Int, m: Int = 0) = day + h * 3_600L + m * 60L

    @After fun close() = db.close()

    private val run = WorkoutRow(
        deviceId = id, startTs = at(9), endTs = at(9, 45), sport = "Running", source = "manual", durationS = 2_700.0,
        energyKcal = 412.0, avgHr = 148, maxHr = 171, strain = 52.0, distanceM = 6_200.0, zonesJSON = "[1,2,3,4,5]",
    )
    private val imported = run.copy(deviceId = "health-connect", source = "health-connect", startTs = at(9, 1))

    private suspend fun stored() = listOf(id, "health-connect").flatMap { repo.workouts(it, day, at(24)) }

    @Test fun newTimesBringTheNumbersOfTheNewStretch() {
        val e = WorkoutEditing.changed(run, id, at(9, 10), at(9, 50), "Running", 6_200.0, ManualWorkoutRescore.Scored(150, 170, 48.0, 380.0))
        assertEquals(listOf<Any?>(2_400.0, 150, 170, 48.0, 380.0, null), listOf(e.durationS, e.avgHr, e.maxHr, e.strain, e.energyKcal, e.zonesJSON))
    }

    @Test fun anotherSportKeepsTheNumbers() {
        val e = WorkoutEditing.changed(run, id, run.startTs, run.endTs, "Walking", null, null)
        assertEquals(run.copy(sport = "Walking", distanceM = null), e)
    }

    @Test fun withoutHeartRateTheOldNumbersStay() {
        assertEquals(148, WorkoutEditing.changed(run, id, at(9, 10), at(9, 50), "Running", null, null).avgHr)
    }

    @Test fun aRemovedImportStaysRemovedAndCanComeBack() = runBlocking {
        repo.upsertWorkouts(listOf(run, imported))
        repo.removeActivity(listOf(run, imported), id)
        repo.upsertWorkouts(listOf(imported))
        assertTrue("importing again must not bring it back", stored().isEmpty())
        repo.restoreActivity(listOf(run, imported), id)
        assertEquals(setOf(run, imported), stored().toSet())
        repo.upsertWorkouts(listOf(imported))
        assertEquals(2, stored().size)
    }

    @Test fun anEditReplacesEveryCopy() = runBlocking {
        repo.upsertWorkouts(listOf(imported))
        val e = WorkoutEditing.changed(imported, id, at(9, 5), at(9, 40), "Running", 6_200.0, null)
        repo.replaceActivity(e, listOf(imported))
        repo.upsertWorkouts(listOf(imported))
        assertEquals(listOf(e), stored())
        assertEquals("manual" to id, e.source to e.deviceId)
    }

    @Test fun aNapIsMovedRemovedAndBroughtBack() = runBlocking {
        repo.addManualNap(id, at(13), at(13, 34), asleep = true)
        val nap = repo.computedSleepSessionsUnion(id, day, at(24)).single()
        assertEquals(34.0, decodedAsleepMinutes(nap.stagesJSON, nap.startTs), 0.1)
        val moved = repo.moveNap(nap, id, at(13), at(14))!!
        assertEquals(listOf(moved), repo.computedSleepSessionsUnion(id, day, at(24)))
        repo.removeNap(moved)
        assertTrue(repo.computedSleepSessionsUnion(id, day, at(24)).isEmpty())
        repo.undoDeleteSleepSession(moved)
        assertEquals(at(14), repo.computedSleepSessionsUnion(id, day, at(24)).single().endTs)
    }

    // MARK: - Night or nap

    private fun slept(a: Long, b: Long, device: String = "my-whoop-noop") = SleepSession(device, a, b, userEdited = device != id)

    @Test fun theNightAndTheNapAreToldApart() {
        val night = slept(at(0), at(7))
        val nap = slept(at(13), at(13, 34))
        val (main, naps) = splitNaps(emptyList(), listOf(night, nap), null, 0)
        assertEquals(at(0) to at(7), main!!.startTs to main.endTs)
        assertEquals(listOf(nap), naps)
    }

    @Test fun aNapFoundOnADayWithAnImportedNightStillShows() {
        val (main, naps) = splitNaps(listOf(slept(at(0), at(7), id)), listOf(slept(at(0, 5), at(7, 5)), slept(at(13), at(13, 34))), null, 0)
        assertEquals(at(7), main!!.endTs)
        assertEquals(listOf(at(13)), naps.map { it.startTs })
    }

    @Test fun aNapAloneIsNotTheNight() {
        val (main, naps) = splitNaps(emptyList(), listOf(slept(at(13), at(13, 34))), null, 0)
        assertNull(main)
        assertEquals(1, naps.size)
    }

    @Test fun aQuietHourTheSleepDetectorGuessedIsNotShown() {
        val (_, naps) = splitNaps(emptyList(), listOf(slept(at(0), at(7)), slept(at(15), at(16)).copy(userEdited = false)), null, 0)
        assertTrue(naps.isEmpty())
    }

    // MARK: - The two ends

    @Test fun theEndsNeverCrossNorPassNow() {
        val s = EditSpan(at(9), at(9, 45), now = at(10))
        assertEquals(at(8, 30) to at(10), s.from to s.to)
        s.pull(true, at(11)); assertEquals(at(9, 44), s.start)
        s.pull(false, at(12)); assertEquals(at(10), s.end)
        assertFalse(s.set(at(9), at(10, 5)))
        s.pick(true, 8, 0, ZoneOffset.UTC); assertEquals(at(8), s.start)
        assertEquals("the chart makes room", at(7, 30), s.from)
    }

    @Test fun aClockTimeFallsOnTheDayThatFits() {
        val s = EditSpan(at(23, 30), at(24, 20), now = at(40))
        s.pick(true, 23, 0, ZoneOffset.UTC); assertEquals(at(23), s.start)
        s.pick(false, 0, 40, ZoneOffset.UTC); assertEquals(at(24, 40), s.end)
    }
}
